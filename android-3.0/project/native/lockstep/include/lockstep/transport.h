#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <random>
#include <string>
#include <vector>

namespace lockstep {

/** Every peer sends to one address; send() reaches every other member of the session. */
struct Transport {
  virtual ~Transport() = default;
  virtual void send(const uint8_t* data, size_t len) = 0;
  /** Bytes received, 0 when nothing arrived within timeoutMs, -1 on a dead socket. */
  virtual int recv(uint8_t* buf, size_t cap, int timeoutMs) = 0;
  /** Datagrams one send() puts on this machine's uplink: the pacer charges for all of them. */
  virtual int fanout() const { return 1; }
};

struct NetAddr {
  uint8_t storage[28] = {};  // sockaddr_in or sockaddr_in6, opaque outside udp.cpp
  uint32_t len = 0;
  bool operator==(const NetAddr& o) const;
  std::string str() const;
};

class UdpSocket {
 public:
  UdpSocket() = default;
  ~UdpSocket();
  UdpSocket(const UdpSocket&) = delete;
  UdpSocket& operator=(const UdpSocket&) = delete;

  bool open(uint16_t bindPort, std::string* err = nullptr, const std::string& bindIp = {});
  void close();
  bool sendTo(const NetAddr& to, const uint8_t* data, size_t len);
  int recvFrom(uint8_t* buf, size_t cap, NetAddr* from, int timeoutMs);
  uint16_t localPort() const;

  static bool resolve(const std::string& hostPort, NetAddr* out, std::string* err = nullptr);

 private:
#ifdef _WIN32
  using SocketHandle = std::uintptr_t;
#else
  using SocketHandle = int;
#endif
  static constexpr auto invalidSocket = static_cast<SocketHandle>(-1);
  SocketHandle fd_ = invalidSocket;
};

/** Peer side, and host behind a relay: everything goes to one address, everything comes from it. */
class ClientTransport : public Transport {
 public:
  ClientTransport(UdpSocket& sock, const NetAddr& hub) : sock_(sock), hub_(hub) {}
  void send(const uint8_t* data, size_t len) override;
  int recv(uint8_t* buf, size_t cap, int timeoutMs) override;

 private:
  UdpSocket& sock_;
  NetAddr hub_;
};

/**
 * Fan-out hub: the host process itself, or a standalone relay. Learns peers from their
 * datagrams, forwards each one to every other peer of the same session id.
 */
class HubTransport : public Transport {
 public:
  /** sessionId 0: pure relay, forwards for any session and delivers nothing upward. */
  HubTransport(UdpSocket& sock, uint32_t sessionId, int evictMs = 5000, bool inputsOnly = false);
  void send(const uint8_t* data, size_t len) override;
  int recv(uint8_t* buf, size_t cap, int timeoutMs) override;
  int fanout() const override;
  size_t peerCount() const { return peers_.size(); }
  uint64_t forwarded() const { return forwarded_; }

 private:
  struct Peer {
    NetAddr addr;
    uint32_t session;
    uint64_t lastMs;
  };
  UdpSocket& sock_;
  uint32_t session_;
  int evictMs_;
  bool inputsOnly_;
  std::vector<Peer> peers_;
  uint64_t forwarded_ = 0;
};

/** Test wrapper: drops a share of datagrams in both directions. */
class LossyTransport : public Transport {
 public:
  LossyTransport(Transport& inner, double dropPct, uint32_t seed)
      : inner_(inner), dropPct_(dropPct), rng_(seed) {}
  void send(const uint8_t* data, size_t len) override;
  int recv(uint8_t* buf, size_t cap, int timeoutMs) override;
  int fanout() const override { return inner_.fanout(); }
  uint64_t dropped() const { return dropped_; }

 private:
  bool drop();
  Transport& inner_;
  double dropPct_;
  std::mt19937 rng_;
  uint64_t dropped_ = 0;
};

/** In-process star network for unit tests: every endpoint's send() lands in every other queue. */
class MemoryNetwork {
 public:
  explicit MemoryNetwork(double dropPct = 0, uint32_t seed = 1) : dropPct_(dropPct), rng_(seed) {}
  std::unique_ptr<Transport> endpoint();
  void setDrop(double pct) { dropPct_ = pct; }
  /** A detached endpoint neither sends nor receives: a killed process. */
  void detach(Transport* t);

 private:
  friend class MemoryEndpoint;
  struct Queue;
  double dropPct_;
  std::mt19937 rng_;
  std::vector<std::shared_ptr<Queue>> queues_;
};

}  // namespace lockstep
