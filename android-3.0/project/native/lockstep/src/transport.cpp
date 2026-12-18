#include "lockstep/transport.h"

#ifdef _WIN32
#include <winsock2.h>
#include <ws2tcpip.h>
#include <limits>
#else
#include <arpa/inet.h>
#include <fcntl.h>
#include <netdb.h>
#include <netinet/in.h>
#include <poll.h>
#include <sys/socket.h>
#include <unistd.h>
#endif

#include <algorithm>
#include <chrono>
#include <cstring>
#include <deque>

#include "lockstep/session.h"
#include "wire.h"

namespace lockstep {

#ifdef _WIN32
namespace {

using AddressLength = int;

class Winsock {
 public:
  Winsock() {
    WSADATA data{};
    error_ = WSAStartup(MAKEWORD(2, 2), &data);
  }
  ~Winsock() { if (error_ == 0) WSACleanup(); }
  Winsock(const Winsock&) = delete;
  Winsock& operator=(const Winsock&) = delete;
  int error() const { return error_; }
  void release() { error_ = -1; }

 private:
  int error_;
};

std::string socketError() { return "Winsock error " + std::to_string(WSAGetLastError()); }

}  // namespace
#else
using AddressLength = socklen_t;
static std::string socketError() { return strerror(errno); }
#endif

static uint64_t steadyMs() {
  using namespace std::chrono;
  return uint64_t(duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count());
}

static uint32_t sessionOf(const uint8_t* d, size_t n) {
  if (n < 4) return 0;
  return uint32_t(d[0]) | uint32_t(d[1]) << 8 | uint32_t(d[2]) << 16 | uint32_t(d[3]) << 24;
}

bool NetAddr::operator==(const NetAddr& o) const {
  return len == o.len && memcmp(storage, o.storage, len) == 0;
}

std::string NetAddr::str() const {
  char host[64] = "?";
  uint16_t port = 0;
  auto* sa = reinterpret_cast<const sockaddr*>(storage);
  if (sa->sa_family == AF_INET) {
    auto* in = reinterpret_cast<const sockaddr_in*>(storage);
    inet_ntop(AF_INET, &in->sin_addr, host, sizeof host);
    port = ntohs(in->sin_port);
  } else if (sa->sa_family == AF_INET6) {
    auto* in = reinterpret_cast<const sockaddr_in6*>(storage);
    inet_ntop(AF_INET6, &in->sin6_addr, host, sizeof host);
    port = ntohs(in->sin6_port);
  }
  return std::string(host) + ":" + std::to_string(port);
}

UdpSocket::~UdpSocket() { close(); }

bool UdpSocket::open(uint16_t bindPort, std::string* err, const std::string& bindIp) {
  close();
#ifdef _WIN32
  Winsock winsock;
  if (winsock.error()) {
    if (err) *err = "WSAStartup: " + std::to_string(winsock.error());
    return false;
  }
#endif
  fd_ = ::socket(AF_INET, SOCK_DGRAM, 0);
  if (fd_ == invalidSocket) {
    if (err) *err = "socket: " + socketError();
    return false;
  }
#ifdef _WIN32
  winsock.release();
#endif
  // A snapshot blast arrives faster than one pump drains it; the default buffer drops the tail.
  int big = 4 << 20;
  setsockopt(fd_, SOL_SOCKET, SO_RCVBUF, reinterpret_cast<const char*>(&big), sizeof big);
  setsockopt(fd_, SOL_SOCKET, SO_SNDBUF, reinterpret_cast<const char*>(&big), sizeof big);
  sockaddr_in a{};
  a.sin_family = AF_INET;
  a.sin_addr.s_addr = htonl(INADDR_ANY);
  if (!bindIp.empty() && inet_pton(AF_INET, bindIp.c_str(), &a.sin_addr) != 1) {
    if (err) *err = "invalid IPv4 bind address: " + bindIp;
    close();
    return false;
  }
  a.sin_port = htons(bindPort);
  if (::bind(fd_, reinterpret_cast<sockaddr*>(&a), sizeof a) != 0) {
    if (err) *err = "bind " + std::to_string(bindPort) + ": " + socketError();
    close();
    return false;
  }
#ifdef _WIN32
  u_long nonBlocking = 1;
  if (ioctlsocket(fd_, FIONBIO, &nonBlocking) != 0) {
    if (err) *err = "ioctlsocket: " + socketError();
    close();
    return false;
  }
#else
  fcntl(fd_, F_SETFL, fcntl(fd_, F_GETFL, 0) | O_NONBLOCK);
#endif
  return true;
}

void UdpSocket::close() {
  if (fd_ == invalidSocket) return;
#ifdef _WIN32
  closesocket(fd_);
  WSACleanup();
#else
  ::close(fd_);
#endif
  fd_ = invalidSocket;
}

uint16_t UdpSocket::localPort() const {
  sockaddr_in a{};
  AddressLength l = sizeof a;
  if (fd_ == invalidSocket || getsockname(fd_, reinterpret_cast<sockaddr*>(&a), &l) != 0)
    return 0;
  return ntohs(a.sin_port);
}

bool UdpSocket::sendTo(const NetAddr& to, const uint8_t* data, size_t len) {
  if (fd_ == invalidSocket) return false;
#ifdef _WIN32
  if (len > static_cast<size_t>(std::numeric_limits<int>::max())) return false;
  return ::sendto(fd_, reinterpret_cast<const char*>(data), static_cast<int>(len), 0,
                  reinterpret_cast<const sockaddr*>(to.storage), static_cast<int>(to.len)) == static_cast<int>(len);
#else
  return ::sendto(fd_, data, len, 0, reinterpret_cast<const sockaddr*>(to.storage),
                  socklen_t(to.len)) == ssize_t(len);
#endif
}

int UdpSocket::recvFrom(uint8_t* buf, size_t cap, NetAddr* from, int timeoutMs) {
  if (fd_ == invalidSocket) return -1;
  for (;;) {
    sockaddr_storage ss{};
    AddressLength l = sizeof ss;
#ifdef _WIN32
    const int size = static_cast<int>(std::min(cap, static_cast<size_t>(std::numeric_limits<int>::max())));
    const int n = ::recvfrom(fd_, reinterpret_cast<char*>(buf), size, 0, reinterpret_cast<sockaddr*>(&ss), &l);
#else
    ssize_t n = ::recvfrom(fd_, buf, cap, 0, reinterpret_cast<sockaddr*>(&ss), &l);
#endif
    if (n >= 0) {
      if (from) {
        from->len = std::min<uint32_t>(l, sizeof from->storage);
        memcpy(from->storage, &ss, from->len);
      }
      return int(n);
    }
    // An ICMP port-unreachable from a peer that is not up yet is not fatal.
#ifdef _WIN32
    const int error = WSAGetLastError();
    if (error == WSAECONNRESET || error == WSAECONNREFUSED || error == WSAEINTR || error == WSAEMSGSIZE) continue;
    if (error != WSAEWOULDBLOCK) return -1;
    if (timeoutMs <= 0) return 0;
    WSAPOLLFD p{fd_, POLLRDNORM, 0};
    int r = WSAPoll(&p, 1, timeoutMs);
#else
    if (errno == ECONNREFUSED || errno == EINTR) continue;
    if (errno != EAGAIN && errno != EWOULDBLOCK) return -1;
    if (timeoutMs <= 0) return 0;
    pollfd p{fd_, POLLIN, 0};
    int r = ::poll(&p, 1, timeoutMs);
#endif
    if (r <= 0) return 0;
    timeoutMs = 0;
  }
}

bool UdpSocket::resolve(const std::string& hostPort, NetAddr* out, std::string* err) {
  auto colon = hostPort.rfind(':');
  if (colon == std::string::npos) {
    if (err) *err = "expected host:port, got " + hostPort;
    return false;
  }
  std::string host = hostPort.substr(0, colon), port = hostPort.substr(colon + 1);
#ifdef _WIN32
  Winsock winsock;
  if (winsock.error()) {
    if (err) *err = "WSAStartup: " + std::to_string(winsock.error());
    return false;
  }
#endif
  addrinfo hints{};
  hints.ai_family = AF_INET;
  hints.ai_socktype = SOCK_DGRAM;
  addrinfo* res = nullptr;
  int rc = getaddrinfo(host.c_str(), port.c_str(), &hints, &res);
  if (rc != 0 || !res) {
#ifdef _WIN32
    if (err) *err = "resolve " + hostPort + ": Winsock error " + std::to_string(rc);
#else
    if (err) *err = "resolve " + hostPort + ": " + gai_strerror(rc);
#endif
    return false;
  }
  out->len = std::min<uint32_t>(uint32_t(res->ai_addrlen), sizeof out->storage);
  memcpy(out->storage, res->ai_addr, out->len);
  freeaddrinfo(res);
  return true;
}

void ClientTransport::send(const uint8_t* data, size_t len) { sock_.sendTo(hub_, data, len); }

int ClientTransport::recv(uint8_t* buf, size_t cap, int timeoutMs) {
  NetAddr from;
  for (;;) {
    int n = sock_.recvFrom(buf, cap, &from, timeoutMs);
    if (n <= 0) return n;
    if (from == hub_) return n;
    timeoutMs = 0;  // anything not from the hub is ignored: one address in, one address out
  }
}

HubTransport::HubTransport(UdpSocket& sock, uint32_t sessionId, int evictMs, bool inputsOnly)
    : sock_(sock), session_(sessionId), evictMs_(evictMs), inputsOnly_(inputsOnly) {}

int HubTransport::fanout() const { return std::max<int>(1, int(peers_.size())); }

static bool guestCommand(const uint8_t* packet, size_t size) {
  if (size < kHeaderSize || size > 1200 || packet[5] < 2 || packet[5] > kMaxSeats) return false;
  const auto* body = packet + kHeaderSize;
  const size_t n = size - kHeaderSize;
  switch (packet[4]) {
    case kHello: return true;  // inspected locally, including from older builds
    case kCrc:
    case kDone: return n == 8;
    case kPing:
    case kPong:
    case kLeave: return n == 0;
    case kWindow: {
      if (n < 2 || !body[0] || !body[1] || body[1] > kMaxInputSize) return false;
      const size_t end = 2 + size_t(body[0]) * body[1];
      if (n < end + 1 + kMaxSeats || body[end] != kSlackMarker) return false;
      const size_t extra = end + 1 + kMaxSeats;
      return n == extra || (n == extra + 9 && body[extra] == kDelayVote);
    }
    default: return false;
  }
}

void HubTransport::send(const uint8_t* data, size_t len) {
  if (inputsOnly_ && (len < kHeaderSize || !commandTag(data[4]))) return;
  for (auto& p : peers_)
    if (p.session == session_) sock_.sendTo(p.addr, data, len);
}

int HubTransport::recv(uint8_t* buf, size_t cap, int timeoutMs) {
  for (;;) {
    NetAddr from;
    int n = sock_.recvFrom(buf, cap, &from, timeoutMs);
    if (n <= 0) return n;
    timeoutMs = 0;
    uint32_t sid = sessionOf(buf, size_t(n));
    if (n < 12 || sid == 0 || (session_ != 0 && sid != session_)) continue;
    if (inputsOnly_ && !guestCommand(buf, size_t(n))) continue;
    uint64_t t = steadyMs();
    // A restarted peer comes back from a new ephemeral port; the old entry must not keep its slot.
    peers_.erase(std::remove_if(peers_.begin(), peers_.end(),
                                [&](const Peer& p) { return t - p.lastMs > uint64_t(evictMs_); }),
                 peers_.end());
    auto it = std::find_if(peers_.begin(), peers_.end(), [&](const Peer& p) { return p.addr == from; });
    if (it == peers_.end()) {
      peers_.push_back({from, sid, t});
    } else {
      it->lastMs = t;
      it->session = sid;
    }
    if (inputsOnly_ && (buf[4] == kHello || buf[4] == kCrc)) return n;
    for (auto& p : peers_) {
      if (p.addr == from || p.session != sid) continue;
      sock_.sendTo(p.addr, buf, size_t(n));
      forwarded_++;
    }
    if (session_ != 0) return n;
  }
}

bool LossyTransport::drop() {
  if (dropPct_ <= 0) return false;
  std::uniform_real_distribution<double> u(0, 100);
  if (u(rng_) < dropPct_) {
    dropped_++;
    return true;
  }
  return false;
}

void LossyTransport::send(const uint8_t* data, size_t len) {
  if (!drop()) inner_.send(data, len);
}

int LossyTransport::recv(uint8_t* buf, size_t cap, int timeoutMs) {
  for (;;) {
    int n = inner_.recv(buf, cap, timeoutMs);
    if (n <= 0) return n;
    if (!drop()) return n;
    timeoutMs = 0;
  }
}

struct MemoryNetwork::Queue {
  std::deque<std::vector<uint8_t>> q;
  bool detached = false;
  Transport* owner = nullptr;
};

class MemoryEndpoint : public Transport {
 public:
  MemoryEndpoint(MemoryNetwork& net, std::shared_ptr<MemoryNetwork::Queue> q) : net_(net), q_(q) {
    q_->owner = this;
  }
  void send(const uint8_t* data, size_t len) override {
    if (q_->detached) return;
    for (auto& other : net_.queues_) {
      if (other == q_ || other->detached) continue;
      std::uniform_real_distribution<double> u(0, 100);
      if (net_.dropPct_ > 0 && u(net_.rng_) < net_.dropPct_) continue;
      other->q.emplace_back(data, data + len);
    }
  }
  int recv(uint8_t* buf, size_t cap, int) override {
    if (q_->detached || q_->q.empty()) return 0;
    auto d = std::move(q_->q.front());
    q_->q.pop_front();
    size_t n = std::min(cap, d.size());
    memcpy(buf, d.data(), n);
    return int(n);
  }
  int fanout() const override { return int(net_.queues_.size()) - 1; }

 private:
  MemoryNetwork& net_;
  std::shared_ptr<MemoryNetwork::Queue> q_;
};

std::unique_ptr<Transport> MemoryNetwork::endpoint() {
  auto q = std::make_shared<Queue>();
  queues_.push_back(q);
  return std::make_unique<MemoryEndpoint>(*this, q);
}

void MemoryNetwork::detach(Transport* t) {
  for (auto& q : queues_)
    if (q->owner == t) {
      q->detached = true;
      q->q.clear();
    }
}

}  // namespace lockstep
