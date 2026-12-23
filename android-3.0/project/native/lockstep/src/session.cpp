#include "lockstep/session.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <random>

#include "lockstep/util.h"
#include "wire.h"

namespace lockstep {

namespace {
constexpr uint32_t kNone = 0xFFFFFFFFu;
constexpr uint32_t kRing = 1024;
constexpr size_t kMaxNack = 290;  // 290 * 4 + header stays under one MTU
constexpr uint32_t kBlobMagic = 0x3142534C;  // "LSB1"
// Optional tail of a 'W' body: this marker, then one int8 per seat, the sender's smoothed slack
// for that seat's input in quarter frames. Older peers stop reading after the records.
constexpr int8_t kNoSlack = -128;
constexpr double kSlackSmoothing = 0.05;
constexpr int kLobbyProbeBucketMs = 500;
constexpr int kLobbyProbeIntervalMs = 30;
constexpr int kLobbyProbeDrainMs = 100;
constexpr int kLobbyJitterThresholdMs = 20;
constexpr uint32_t kLobbyJitterPeakSeparationMs = 250;
constexpr int kLobbyJitterHeadroomMs = 16;
constexpr uint8_t kAdaptiveFlag = 4;
// After slack: host target plus one, room's extra limit, request, producer's extra.
constexpr uint8_t kAdaptiveMarker = 'D';
constexpr int kMaxAdaptiveDelay = 8;
constexpr uint64_t kAdaptInitialCooldownMs = 2000;
constexpr uint64_t kAdaptCooldownMs = 1000;
constexpr uint64_t kStallWindowMs = 2200;
constexpr uint64_t kLargeStallMinMs = 12;
constexpr uint64_t kLargeStallRecoveryMs = 125;
constexpr uint64_t kLargeStallWindowMs = 1200;
constexpr int kMaxInitialExtra = 3;
constexpr char kUpdateRequired[] = "update every player to the input-only version of Emufii";
constexpr uint8_t kFreshStart = 8;
constexpr uint8_t kAcceptFresh = 16;
constexpr uint8_t kDeclineFresh = 32;

uint8_t bit(int seat) { return uint8_t(1u << (seat - 1)); }
}  // namespace

std::string describe(StepResult r) {
  switch (r) {
    case StepResult::Lobby: return "lobby";
    case StepResult::Syncing: return "syncing";
    case StepResult::Ran: return "ran";
    case StepResult::Stalled: return "stalled";
    case StepResult::Paused: return "paused";
    case StepResult::Finished: return "finished";
    case StepResult::Failed: return "failed";
  }
  return "?";
}

LockstepSession::LockstepSession(Core& core, Transport& net, const SessionConfig& cfg,
                                 const Identity& id, SaveRam* sram)
    : core_(core), net_(net), cfg_(cfg), id_(id), sram_(sram) {
  std::random_device rd;
  nonce_ = (uint32_t(rd()) << 1) | 1u;
  startMs_ = now();
  resetSlack();
  if (core_.inputSize() == 0 || core_.inputSize() > kMaxInputSize) {
    fail("core input size is outside 1.." + std::to_string(kMaxInputSize));
    return;
  }
  for (int s = 0; s < kMaxSeats; s++) {
    if (cfg_.inputSize[s] == 0) cfg_.inputSize[s] = uint8_t(core_.inputSize());
    if (cfg_.inputSize[s] > kMaxInputSize) {
      fail("input size for seat " + std::to_string(s + 1) + " exceeds " + std::to_string(kMaxInputSize));
      return;
    }
    ring_[s].size = cfg_.inputSize[s];
    ring_[s].frame.assign(kRing, kNone);
    ring_[s].data.assign(size_t(kRing) * ring_[s].size, 0);
  }
  if (cfg_.mySeat < 1 || cfg_.mySeat > kMaxSeats || cfg_.mySeat > core_.seats()) {
    fail("seat " + std::to_string(cfg_.mySeat) + " is outside 1.." + std::to_string(core_.seats()));
    return;
  }
  if (cfg_.inputsOnly && (cfg_.isHost != (cfg_.mySeat == 1) || !(cfg_.expectedSeats & bit(cfg_.mySeat)) ||
                          !(cfg_.expectedSeats & 1) || cfg_.expectedSeats >= 1u << kMaxSeats)) {
    fail("invalid player list for input-only play");
    return;
  }
  if (cfg_.isHost) {
    hostSeat_ = cfg_.mySeat;
    hostIdentityOk_ = true;
    cfg_.expectedSeats |= bit(cfg_.mySeat);
    for (int s = 1; s <= kMaxSeats; s++)
      if ((cfg_.expectedSeats & bit(s)) && s > core_.seats())
        fail("seat " + std::to_string(s) + " expected, the core has " + std::to_string(core_.seats()));
  }
  queued_.clear();
}

uint64_t LockstepSession::now() const {
  if (cfg_.clockMs) return cfg_.clockMs();
  using namespace std::chrono;
  return uint64_t(duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count());
}

void LockstepSession::logf(const char* fmt, ...) const {
  if (!cfg_.log) return;
  char buf[512];
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(buf, sizeof buf, fmt, ap);
  va_end(ap);
  cfg_.log(buf);
}

void LockstepSession::fail(const std::string& why) {
  if (state_ == State::Failed) return;
  state_ = State::Failed;
  error_ = why;
  logf("[seat %d] refused: %s", cfg_.mySeat, why.c_str());
}

void LockstepSession::endRound(const std::string& reason) {
  if (state_ == State::Failed) return;
  if (cfg_.isHost) {
    for (int s = 1; s <= kMaxSeats; s++) {
      if (s == cfg_.mySeat || !peers_[s - 1].seen) continue;
      Writer w;
      w.u32(peers_[s - 1].nonce);
      w.u8(departed_ ? 4 : 3);
      w.str(reason);
      for (int i = 0; i < 3; i++) sendHeader(kReject, s, 0, w.b.data(), w.b.size());
    }
  }
  fail(reason);
}

void LockstepSession::leave() {
  if (!cfg_.inputsOnly || !running()) return;
  for (int i = 0; i < 3; i++) sendHeader(kLeave, epoch_, frame_);
}

void LockstepSession::sendHeader(uint8_t tag, uint16_t aux, uint32_t frame, const uint8_t* body,
                                 size_t n) {
  if (cfg_.inputsOnly && !commandTag(tag)) {
    fail("unexpected transfer in an input-only room");
    return;
  }
  Writer w;
  w.b.reserve(kHeaderSize + n);
  w.u32(cfg_.sessionId);
  w.u8(tag);
  w.u8(uint8_t(cfg_.mySeat));
  w.u16(aux);
  w.u32(frame);
  if (n) w.bytes(body, n);
  net_.send(w.b.data(), w.b.size());
  stats_.packetsOut++;
}

void LockstepSession::sendHello() {
  Writer w;
  const int adaptiveLimit = adaptiveDelayLimit();
  w.u8(cfg_.inputsOnly ? kInputProtocolVersion : kProtocolVersion);
  const uint8_t freshFlags = !fresh_ ? 0 : kFreshStart |
      (vote_ > 0 ? kAcceptFresh : vote_ < 0 ? kDeclineFresh : 0);
  w.u8(uint8_t((cfg_.isHost ? 1 : 0) | (state_ == State::Running ? 2 : 0) |
               (adaptiveLimit ? kAdaptiveFlag : 0) | freshFlags));
  w.u32(nonce_);
  w.u32(id_.romCrc);
  w.u64(id_.optionsHash);
  w.u64(id_.state0Hash);
  w.u8(cfg_.inputSize[cfg_.mySeat - 1]);
  w.str(id_.coreId);
  w.str(id_.coreVersion);
  if (adaptiveLimit) w.u8(uint8_t(adaptiveLimit));
  if (cfg_.inputsOnly) {
    w.u8(cfg_.expectedSeats);
    w.u32(fresh_ && !cfg_.isHost ? peers_[0].nonce : 0);
    const auto choices = state_ == State::Lobby && cfg_.roomProgress
        ? cfg_.roomProgress->choices() : RoomProgress::Choices{};
    for (auto id : choices) w.u64(id);
  }
  sendHeader(kHello, epoch_, frame_, w.b.data(), w.b.size());
  lastHelloMs_ = now();
}

void LockstepSession::sendWindow() {
  if (state_ != State::Running || !(active_ & bit(cfg_.mySeat)) || prodNext_ == 0) return;
  uint32_t newest = prodNext_ - 1;
  uint32_t count = std::min<uint32_t>(uint32_t(window_), prodNext_);
  Ring& r = ring_[cfg_.mySeat - 1];
  const bool adaptive = !cfg_.inputsOnly && adaptiveDelayLimit() != 0;
  const bool voting = roomDelay_.current != 0;
  const uint32_t perPacket = (1200 - kHeaderSize - 2 - 1 - kMaxSeats -
                              (voting ? 9 : adaptive ? 5 : 0)) / r.size;
  for (uint32_t first = 0; first < count;) {
    const uint32_t part = std::min(count - first, perPacket);
    Writer w;
    w.u8(uint8_t(part));
    w.u8(r.size);
    for (uint32_t i = first; i < first + part; i++) {
      uint32_t f = newest - (count - 1) + i;
      uint32_t slot = f % kRing;
      if (r.frame[slot] == f) {
        w.bytes(&r.data[size_t(slot) * r.size], r.size);
      } else {
        std::vector<uint8_t> z(r.size, 0);
        w.bytes(z.data(), z.size());
      }
    }
    w.u8(kSlackMarker);
    for (int s = 1; s <= kMaxSeats; s++) {
      int8_t v = kNoSlack;
      if (s != cfg_.mySeat && slackKnown_[s - 1])
        v = int8_t(std::clamp<long>(std::lround(slack_[s - 1] * 4.0), -127, 127));
      w.u8(uint8_t(v));
    }
    if (voting && first + part == count) {
      const auto& d = roomDelay_;
      const auto& me = d.votes[cfg_.mySeat - 1];
      w.u8(kDelayVote);
      w.u8(publishedExtra_);
      w.u8(me.wanted);
      w.u8(d.proposal);
      w.u8(uint8_t(d.committed) | (uint8_t(me.busy) << 1));
      w.u32(d.at);
    } else if (adaptive && first + part == count) {
      w.u8(kAdaptiveMarker);
      w.u8(cfg_.isHost && adaptiveExtraLimit_ ? adaptiveExtra_ + 1 : 0);
      w.u8(cfg_.isHost ? adaptiveExtraLimit_ : 0);
      w.u8(now() < requestUntilMs_ ? requestedExtra_ : 0);
      w.u8(publishedExtra_);
    }
    sendHeader(kWindow, epoch_, newest - count + first + part, w.b.data(), w.b.size());
    first += part;
  }
  lastWindowMs_ = now();
  newInput_ = false;
  if (!pendingChecks_.empty()) retryChecks(lastWindowMs_);
}

void LockstepSession::sendPause() {
  Writer w;
  w.u32(snapshotPending_ ? pauseXfer_ : out_.id);
  w.u8(snapshotPending_ ? uint8_t(kXferState) : out_.kind);
  w.u8(fillMask_);
  w.u8(pendingActive_);
  w.u32(snapshotPending_ ? 0 : out_.total);
  w.u32(snapshotPending_ ? 0 : out_.blobSize);
  w.u16(snapshotPending_ ? 0 : out_.stride);
  uint32_t n = snapshotPending_ ? pauseAt_ : outFrame_;
  sendHeader(kPause, 0, n, w.b.data(), w.b.size());
  lastPauseMs_ = now();
}

void LockstepSession::sendGo() {
  Writer w;
  w.u8(active_);
  w.u32(sramXfer_);
  if (cfg_.inputsOnly) {
    for (int s = 1; s <= kMaxSeats; ++s) w.u32(s == cfg_.mySeat ? nonce_ : peers_[s - 1].nonce);
    w.u8(roomDelay_.limit);
    w.u8(roomDelay_.floor);
    w.u64(agreedProgress_);
    w.u8(fresh_);
  }
  sendHeader(kGo, uint16_t(delay_), 0, w.b.data(), w.b.size());
  lastGoMs_ = now();
}

void LockstepSession::pump(int timeoutMs) {
  if (scratch_.size() < 65536) scratch_.resize(65536);
  int wait = timeoutMs;
  for (int i = 0; i < 4096; i++) {
    int n = net_.recv(scratch_.data(), scratch_.size(), wait);
    if (n <= 0) break;
    wait = 0;
    handle(scratch_.data(), size_t(n));
    if (state_ == State::Failed) return;
  }
}

void LockstepSession::handle(const uint8_t* p, size_t n) {
  if (n < kHeaderSize) return;
  Reader r(p, n);
  uint32_t sid = r.u32();
  uint8_t tag = r.u8();
  int seat = r.u8();
  uint16_t aux = r.u16();
  uint32_t frame = r.u32();
  if (sid != cfg_.sessionId) {
    stats_.foreignDropped++;
    return;
  }
  if (seat < 1 || seat > kMaxSeats || seat == cfg_.mySeat) return;
  if (cfg_.inputsOnly && !(cfg_.expectedSeats & bit(seat))) return;
  if (cfg_.inputsOnly && !commandTag(tag)) return;
  stats_.packetsIn++;
  Peer& peer = peers_[seat - 1];
  peer.lastHeardMs = now();
  const uint8_t* body = p + kHeaderSize;
  size_t len = n - kHeaderSize;
  bool fromHost = hostSeat_ != 0 && seat == hostSeat_ && hostIdentityOk_;

  switch (tag) {
    case kHello:
      onHello(seat, body, len, aux, frame);
      break;
    case kReject: {
      Reader b(body, len);
      uint32_t target = b.u32();
      uint8_t reason = b.u8();
      std::string text = b.str();
      if (b.ok && (seat == hostSeat_ || (cfg_.inputsOnly && seat == 1)) && aux == cfg_.mySeat && target == nonce_) {
        if (cfg_.inputsOnly && text.rfind("protocol ", 0) == 0) text = kUpdateRequired;
        if (cfg_.inputsOnly && running() && reason == 4) departed_ = true;
        fail("host refused: " + text);
      }
      break;
    }
    case kPing:
      sendHeader(kPong, uint16_t(seat), frame);
      break;
    case kPong:
      if (aux == cfg_.mySeat) {
        uint32_t rtt = uint32_t(now()) - frame;
        if (rtt < 10000) {
          int& m = minRtt_[seat - 1];
          // Boot spikes inflate the max; the min is the path, the formula adds its own margin.
          if (m == 0 || int(rtt) < m) m = std::max(1, int(rtt));
          stats_.rttMs[seat - 1] = int(rtt);
          if (state_ == State::Lobby && !lobbyProbes_.empty())
            recordLobbyRtt(seat, frame, static_cast<int>(rtt));
        }
      }
      break;
    case kGo:
      if (fromHost) onGo(seat, aux, body, len);
      break;
    case kWindow:
      onWindow(seat, aux, frame, body, len);
      break;
    case kLeave:
      if (cfg_.inputsOnly && running() && aux == epoch_ && len == 0) {
        departed_ = true;
        fail("a player left the game. Return to the room for a rematch");
      }
      break;
    case kCrc:
      if (cfg_.isHost && state_ == State::Running && aux == epoch_ && len >= 8) {
        Reader b(body, len);
        peerCrc_[seat - 1][frame] = b.u64();
        hostCompare(frame);
      }
      break;
    case kChecked:
      if (cfg_.inputsOnly && fromHost && running() && aux == epoch_ && len == 1 &&
          body[0] == cfg_.mySeat && pendingChecks_.erase(frame)) stats_.crcAcks++;
      break;
    case kPause:
      if (fromHost) onPause(seat, aux, frame, body, len);
      break;
    case kChunk:
      if (fromHost) onChunk(frame, body, len);
      break;
    case kNack:
      if (cfg_.isHost) onNack(frame, body, len);
      break;
    case kLoaded:
      if (cfg_.isHost && out_.id != 0 && frame == out_.id) ackMask_ |= bit(seat);
      break;
    case kJoin:
      if (cfg_.isHost && state_ == State::Running && len >= 4 && Reader(body, len).u32() == peer.nonce) {
        if (resyncBusy() && (pendingActive_ & bit(seat))) break;
        if (!(active_ & bit(seat)) || now() - joinCooldown_[seat - 1] > 3000)
          requestRejoin(seat, "join request");
      }
      break;
    case kDone:
      if (len >= 8 && (!cfg_.inputsOnly || (running() && aux == epoch_ && frame == cfg_.stopFrame))) {
        Reader b(body, len);
        doneHash_[seat] = b.u64();
      }
      break;
    default:
      break;
  }
}

void LockstepSession::onHello(int seat, const uint8_t* body, size_t n, uint16_t epoch, uint32_t frame) {
  Reader b(body, n);
  uint8_t proto = b.u8();
  uint8_t flags = b.u8();
  uint32_t nonce = b.u32();
  Identity other;
  other.romCrc = b.u32();
  other.optionsHash = b.u64();
  other.state0Hash = b.u64();
  uint8_t inSize = b.u8();
  other.coreId = b.str();
  other.coreVersion = b.str();
  if (!b.ok) return;
  const uint8_t adaptiveLimit = (flags & kAdaptiveFlag) && b.left() ? b.u8() : 0;
  bool senderIsHost = flags & 1;
  bool senderRunning = flags & 2;
  uint8_t seats = 0;
  uint32_t voteFor = 0;
  RoomProgress::Choices choices{};
  if (cfg_.inputsOnly && proto == kInputProtocolVersion) {
    seats = b.u8();
    voteFor = b.u32();
    for (auto& id : choices) id = b.u64();
    if (!b.ok || b.left() || senderIsHost != (seat == 1)) return;
  }

  std::string why;
  if (cfg_.inputsOnly && proto != kInputProtocolVersion)
    why = kUpdateRequired;
  else if (!cfg_.inputsOnly && proto != kProtocolVersion)
    why = "protocol " + std::to_string(proto) + " vs " + std::to_string(kProtocolVersion);
  else if (cfg_.inputsOnly && cfg_.expectedSeats != seats)
    why = "the player lists differ";
  else if (other.coreId != id_.coreId || other.coreVersion != id_.coreVersion)
    why = "core " + other.coreId + " " + other.coreVersion + " vs " + id_.coreId + " " + id_.coreVersion;
  else if (other.romCrc != id_.romCrc) {
    char t[64];
    snprintf(t, sizeof t, "ROM CRC %08x vs %08x", other.romCrc, id_.romCrc);
    why = t;
  } else if (other.optionsHash != id_.optionsHash)
    why = "core options or controller devices differ";
  else if (other.state0Hash && id_.state0Hash && other.state0Hash != id_.state0Hash)
    why = "frame-0 state differs (core build or system files)";
  else if (inSize != cfg_.inputSize[seat - 1])
    why = "seat " + std::to_string(seat) + " input size " + std::to_string(inSize) + " vs " +
          std::to_string(cfg_.inputSize[seat - 1]);

  Peer& peer = peers_[seat - 1];
  if (senderIsHost && !cfg_.isHost) {
    if (!why.empty()) {
      if (cfg_.inputsOnly) sendHello();
      fail("host mismatch: " + why);
      return;
    }
    if (cfg_.inputsOnly) {
      if ((running() || fresh_) && peer.nonce != nonce) {
        if (senderRunning) return;
        fail("the host restarted the game. Return to the room for a rematch");
        return;
      }
      peer.nonce = nonce;
      peer.seen = true;
      if (state_ == State::Lobby && !senderRunning && (flags & kFreshStart)) fresh_ = true;
    }
    hostSeat_ = seat;
    hostIdentityOk_ = true;
    if (!cfg_.inputsOnly && state_ == State::Lobby && senderRunning && now() - lastJoinMs_ > 250) {
      // Host already playing and no GO for us: a restart, or a late join; the snapshot brings us in.
      Writer w;
      w.u32(nonce_);
      sendHeader(kJoin, 0, 0, w.b.data(), w.b.size());
      lastJoinMs_ = now();
    }
    if (goPending_) onGoReady();
    return;
  }
  if (!cfg_.isHost) return;

  if (!why.empty()) {
    if (!peer.rejected) logf("[host] seat %d refused: %s", seat, why.c_str());
    peer.rejected = true;
    if (cfg_.inputsOnly && state_ == State::Lobby) sendHello();
    Writer w;
    w.u32(nonce);
    w.u8(1);
    w.str(why);
    for (int i = 0; i < (cfg_.inputsOnly ? 3 : 1); ++i)
      sendHeader(kReject, uint16_t(seat), 0, w.b.data(), w.b.size());
    if (cfg_.inputsOnly && state_ == State::Lobby) endRound(why);
    return;
  }
  peer.rejected = false;
  uint64_t t = now();
  bool newNonce = peer.nonce != 0 && peer.nonce != nonce;
  if (cfg_.inputsOnly && senderRunning && (!running() || newNonce)) return;
  if (cfg_.inputsOnly && running() && newNonce) {
    Writer w;
    w.u32(nonce);
    w.u8(2);
    w.str("this seat is already playing. Return to the room for a rematch");
    sendHeader(kReject, uint16_t(seat), 0, w.b.data(), w.b.size());
    return;
  }
  if (newNonce && t - peer.nonceSeenMs < 1500) {
    // Two live processes on one seat: the first keeps it, the second is told so after 5 s.
    if (peer.challenger != nonce || t - peer.challengerLastMs > 3000) {
      peer.challenger = nonce;
      peer.challengerSinceMs = t;
    }
    peer.challengerLastMs = t;
    if (t - peer.challengerSinceMs > 5000) {
      Writer w;
      w.u32(nonce);
      w.u8(2);
      w.str("seat " + std::to_string(seat) + " is already taken");
      sendHeader(kReject, uint16_t(seat), 0, w.b.data(), w.b.size());
    }
    return;
  }
  peer.nonce = nonce;
  peer.nonceSeenMs = t;
  if (peer.challenger == nonce) peer.challenger = 0;
  peer.seen = true;
  peer.running = senderRunning;
  peer.saves = choices;
  peer.fresh = voteFor == nonce_ && (flags & kAcceptFresh);
  if (cfg_.inputsOnly && fresh_ && voteFor == nonce_ && (flags & kDeclineFresh)) {
    endRound("a player declined to start without progress");
    return;
  }
  peer.maxAdaptiveDelay = std::min<uint8_t>(adaptiveLimit, cfg_.inputsOnly ? 12 : kMaxAdaptiveDelay);
  peer.epoch = epoch;
  (void)frame;
  if (state_ != State::Running) return;
  if (!(active_ & bit(seat)) || newNonce) {
    if (t - joinCooldown_[seat - 1] > 3000) requestRejoin(seat, newNonce ? "restart" : "late join");
    return;
  }
  if (!senderRunning && frame_ <= uint32_t(delay_) + 1) {
    if (now() - lastGoMs_ > 40) sendGo();  // its GO was lost; the world cannot have moved without it
    return;
  }
  if (senderRunning && epoch != epoch_ && !resyncBusy() && now() - xferStartMs_ > 3000 &&
      now() - joinCooldown_[seat - 1] > 3000) {
    requestRejoin(seat, "stale epoch");
  }
}

void LockstepSession::requestRejoin(int seat, const char* why) {
  joinCooldown_[seat - 1] = now();
  scheduleResync(why, bit(seat), 0);
}

void LockstepSession::onGo(int seat, uint16_t delay, const uint8_t* body, size_t n) {
  if (state_ != State::Lobby) return;
  Reader b(body, n);
  goActive_ = b.u8();
  goSram_ = b.u32();
  goDelay_ = delay;
  if (cfg_.inputsOnly) {
    if (goSram_ || goActive_ != cfg_.expectedSeats || !delay || delay > cfg_.maxDelay) return;
    for (int s = 1; s <= kMaxSeats; ++s) {
      const auto nonce = b.u32();
      if ((s == cfg_.mySeat && nonce != nonce_) || (s == seat && nonce != peers_[seat - 1].nonce)) return;
    }
    const uint8_t limit = b.u8(), floor = b.u8();
    const uint64_t progress = b.u64();
    const bool fresh = b.u8();
    if (b.left() || !b.ok || limit > adaptiveDelayLimit() ||
        (limit && (limit < delay || floor > delay || !floor))) return;
    if (fresh != fresh_ || (fresh && (vote_ <= 0 || progress)) ||
        (!fresh && !progress && cfg_.roomProgress && cfg_.roomProgress->choices()[0]) ||
        (progress && (!cfg_.roomProgress || !cfg_.roomProgress->restore(progress)))) {
      fail("the room could not agree on a local save");
      return;
    }
    roomDelay_.limit = limit;
    roomDelay_.floor = floor;
  }
  if (!b.ok) return;
  goPending_ = true;
  onGoReady();
}

void LockstepSession::onGoReady() {
  if (state_ != State::Lobby || !goPending_ || !hostIdentityOk_) return;
  if (goSram_ != 0 && !(in_.id == goSram_ && in_.loaded)) return;
  if (!(goActive_ & bit(cfg_.mySeat))) {
    fail("the host started without seat " + std::to_string(cfg_.mySeat));
    return;
  }
  goPending_ = false;
  beginRunning(goDelay_, goActive_);
  logf("[seat %d] GO delay=%d seats=0x%x", cfg_.mySeat, delay_, active_);
}

void LockstepSession::resetRings() {
  for (auto& r : ring_) std::fill(r.frame.begin(), r.frame.end(), kNone);
}

void LockstepSession::beginRunning(int delay, uint8_t active) {
  delay_ = delay;
  active_ = active;
  adaptiveExtraLimit_ = cfg_.isHost && !cfg_.inputsOnly ? roomAdaptiveExtraLimit() : 0;
  if (cfg_.inputsOnly) {
    auto& d = roomDelay_;
    if (cfg_.isHost) {
      d.limit = uint8_t(adaptiveDelayLimit());
      for (int s = 1; s <= kMaxSeats; s++) {
        if (s != cfg_.mySeat && (active & bit(s))) d.limit = std::min(d.limit, peers_[s - 1].maxAdaptiveDelay);
      }
      if (d.limit < delay_) d.limit = 0;
      d.floor = uint8_t(std::clamp(cfg_.minDelay, 1, delay_));
    }
    if (d.limit) {
      d.current = publishedExtra_ = uint8_t(delay_);
      d.changed = d.windowStart = now();
      d.votes[cfg_.mySeat - 1] = {d.current, d.current, false};
    }
  }
  adaptiveChangedMs_ = now();
  updateWindowSize();
  frame_ = 0;
  epoch_ = 0;
  if (cfg_.inputsOnly) {
    const uint32_t host = cfg_.isHost ? nonce_ : peers_[hostSeat_ - 1].nonce;
    epoch_ = uint16_t(host ^ (host >> 16));
    if (!epoch_) epoch_ = 1;
  }
  tailEnd_ = 0;
  resetRings();
  std::vector<uint8_t> zero(kMaxInputSize, 0);
  // Frames 0..delay-1 are neutral by rule on every peer: nobody could have produced them in time.
  for (int s = 1; s <= kMaxSeats; s++)
    if (active_ & bit(s))
      for (int f = 0; f < delay_; f++) put(s - 1, uint32_t(f), zero.data());
  prodNext_ = uint32_t(delay_);
  resetSlack();
  state_ = State::Running;
  goStartMs_ = now();
}

void LockstepSession::put(int seatIdx, uint32_t f, const uint8_t* in) {
  Ring& r = ring_[seatIdx];
  uint32_t slot = f % kRing;
  if (r.frame[slot] == f) return;  // first write wins: a later copy of the same frame is identical or stale
  r.frame[slot] = f;
  memcpy(&r.data[size_t(slot) * r.size], in, r.size);
}

bool LockstepSession::inputFor(int seat, uint32_t f, uint8_t* out) {
  Ring& r = ring_[seat - 1];
  if (!(active_ & bit(seat))) {
    memset(out, 0, r.size);
    return true;
  }
  uint32_t slot = f % kRing;
  if (r.frame[slot] == f) {
    memcpy(out, &r.data[size_t(slot) * r.size], r.size);
    return true;
  }
  // The only neutral substitution: a seat the host named while a resync overwrites everything at N.
  if ((fillMask_ & bit(seat)) && f < pauseAt_) {
    memset(out, 0, r.size);
    return true;
  }
  return false;
}

void LockstepSession::onWindow(int seat, uint16_t epoch, uint32_t newest, const uint8_t* body, size_t n) {
  if (state_ != State::Running) return;
  if (epoch != epoch_) {
    stats_.staleEpochDropped++;
    return;
  }
  if (!(active_ & bit(seat))) return;
  Reader b(body, n);
  uint32_t count = b.u8();
  uint8_t size = b.u8();
  if (!b.ok || size != ring_[seat - 1].size || count == 0 || count > newest + 1) return;
  if (cfg_.inputsOnly && (newest < frame_ || newest - frame_ > uint32_t(2 * cfg_.maxDelay + 4))) return;
  const uint8_t* recs = b.bytes(size_t(count) * size);
  if (!recs) return;
  for (uint32_t i = 0; i < count; i++) {
    uint32_t f = newest - (count - 1) + i;
    if (f < tailEnd_) continue;  // the snapshot tail is authoritative for these
    put(seat - 1, f, recs + size_t(i) * size);
  }
  if (cfg_.isHost && adaptiveExtraLimit_) {
    const auto now = peers_[seat - 1].lastHeardMs;
    auto& previous = lastWindowRxMs_[seat - 1];
    if (previous && stallFrame_ == frame_ && (waitingOn_ & bit(seat))) {
      const auto gap = now - previous;
      if (gap > stalledWindowGapMs_) {
        stalledWindowGapMs_ = gap;
        stalledWindowSeat_ = seat;
      }
    }
    previous = now;
  }
  const bool newestWindow = newest >= newestIn_[seat - 1];
  newestIn_[seat - 1] = std::max(newestIn_[seat - 1], newest);
  if (b.left() >= 1 + kMaxSeats && b.u8() == kSlackMarker) {
    const uint8_t* v = b.bytes(kMaxSeats);
    if (v && ((!adaptiveExtraLimit_ && !roomDelay_.current) || newestWindow))
      peerSlack_[seat - 1] = int8_t(v[cfg_.mySeat - 1]);
    if (roomDelay_.current && newestWindow && b.left() == 9 && b.u8() == kDelayVote) {
      uint8_t sent = b.u8(), wanted = b.u8(), proposal = b.u8(), flags = b.u8();
      readDelayVote(seat, sent, wanted, proposal, flags, b.u32());
    } else if (!cfg_.inputsOnly && adaptiveDelayLimit() && b.left() >= 5 && b.u8() == kAdaptiveMarker) {
      uint8_t target = b.u8();
      uint8_t extraLimit = b.u8();
      uint8_t request = b.u8();
      uint8_t publishedExtra = b.u8();
      readAdaptiveWindow(seat, newestWindow, target, extraLimit, request, publishedExtra);
    }
  }
}

void LockstepSession::resetSlack() {
  for (int s = 0; s < kMaxSeats; s++) {
    slackKnown_[s] = false;
    newestIn_[s] = 0;
    slack_[s] = 0;
    peerSlack_[s] = kNoSlack;
    remoteExtra_[s] = 0;
    lastWindowRxMs_[s] = 0;
  }
  stalledWindowGapMs_ = 0;
  stalledWindowSeat_ = 0;
  lead_ = 0;
}

// Called with every input of frame_ in hand. My slack for seat s is delay - oneWay - lead, its
// slack for me is delay - oneWay + lead: half the difference is the lead, whatever the path.
void LockstepSession::measureSlack() {
  double lead = 0;
  bool any = false;
  for (int s = 1; s <= kMaxSeats; s++) {
    if (s == cfg_.mySeat || !(active_ & bit(s)) || (fillMask_ & bit(s))) continue;
    if (newestIn_[s - 1] == 0) continue;  // no window from it since GO or the last snapshot
    double now = double(int64_t(newestIn_[s - 1]) - int64_t(frame_)) - remoteExtra_[s - 1];
    now = std::clamp(now, -60.0, 60.0);
    if (!slackKnown_[s - 1]) {
      slack_[s - 1] = now;
      slackKnown_[s - 1] = true;
    } else {
      slack_[s - 1] += kSlackSmoothing * (now - slack_[s - 1]);
    }
    if (peerSlack_[s - 1] == kNoSlack) continue;
    double l = (peerSlack_[s - 1] / 4.0 - slack_[s - 1]) / 2.0;
    lead = any ? std::max(lead, l) : l;
    any = true;
  }
  lead_ = any ? lead : 0;
}

int LockstepSession::adaptiveDelayLimit() const {
  if (!cfg_.adaptiveDelay || cfg_.fixedDelay != 0) return 0;
  if (cfg_.inputsOnly) return std::clamp(cfg_.maxDelay, 0, 12);
  return std::clamp(std::min(cfg_.maxDelay, cfg_.maxJitterDelay), 0, kMaxAdaptiveDelay);
}

uint8_t LockstepSession::roomAdaptiveExtraLimit() const {
  int limit = adaptiveDelayLimit();
  for (int s = 1; s <= kMaxSeats; s++) {
    if (s != cfg_.mySeat && (active_ & bit(s))) limit = std::min<int>(limit, peers_[s - 1].maxAdaptiveDelay);
  }
  return uint8_t(std::max(0, limit - delay_));
}

void LockstepSession::updateWindowSize() {
  const int maximum = roomDelay_.current ? std::max(roomDelay_.current, roomDelay_.proposal)
                                         : delay_ + std::max(adaptiveExtraLimit_, publishedExtra_);
  window_ = std::max(cfg_.window, 2 * maximum + 4);
}

void LockstepSession::updatePublishedExtra() {
  if (roomDelay_.current) {
    publishedExtra_ = roomDelay_.current;
    return;
  }
  const int64_t extra = int64_t(prodNext_) - 1 - frame_ - delay_;
  publishedExtra_ = uint8_t(std::clamp<int64_t>(extra, 0, std::max(0, kMaxAdaptiveDelay - delay_)));
}

void LockstepSession::readAdaptiveWindow(int seat, bool newestWindow, uint8_t target, uint8_t extraLimit,
                                         uint8_t request, uint8_t publishedExtra) {
  if (newestWindow && publishedExtra <= std::max(0, kMaxAdaptiveDelay - delay_))
    remoteExtra_[seat - 1] = publishedExtra;
  if (!cfg_.isHost && seat == hostSeat_ && hostIdentityOk_ && extraLimit > 0 &&
      extraLimit <= adaptiveDelayLimit() - delay_ && target > 0 && target <= extraLimit + 1) {
    adaptiveExtraLimit_ = extraLimit;
    if (target - 1 > adaptiveExtra_) {
      adaptiveExtra_ = target - 1;
      requestedExtra_ = 0;
      recentStalls_ = {};
      lastLargeStall_ = {};
    }
    updateWindowSize();
  }
  if (cfg_.isHost && request == adaptiveExtra_ + 1 && request <= adaptiveExtraLimit_) {
    requestExtraDelay(request, now());
  }
}

void LockstepSession::recordStall(uint64_t elapsedMs) {
  if (pauseAt_ != kNone || elapsedMs < 7 || elapsedMs > 120 || adaptiveExtra_ >= adaptiveExtraLimit_) return;
  const uint64_t time = now();
  auto& [first, second, last] = recentStalls_;
  first = second;
  second = last;
  last = {time, elapsedMs};
  const bool repeated = first.duration && time - first.time < kStallWindowMs &&
                        first.duration + second.duration + last.duration >= 24;
  bool repeatedLarge = false;
  int increase = 1;
  if (elapsedMs >= kLargeStallMinMs) {
    const uint64_t sinceLastLarge = time - lastLargeStall_.time;
    repeatedLarge = lastLargeStall_.duration && sinceLastLarge < kLargeStallWindowMs &&
                    sinceLastLarge >= elapsedMs + kLargeStallRecoveryMs;
    const int initialRoom = kMaxInitialExtra - adaptiveExtra_;
    if (repeatedLarge && cfg_.isHost && !jumpedAdaptiveDelay_ && initialRoom > 1 && cfg_.frameMs > 0) {
      // The shorter of two independent waits gives a conservative estimate of missing frames.
      const double periods = double(std::min(lastLargeStall_.duration, elapsedMs)) / cfg_.frameMs;
      increase = static_cast<int>(std::clamp(periods + 0.5, 1.0, double(initialRoom)));
      if (stalledWindowSeat_ && stalledWindowSeat_ == lastLargeWindowSeat_) {
        // Regular retransmissions expose the reception gap separately from frame pacing.
        const auto gap = std::min(stalledWindowGapMs_, lastLargeWindowGapMs_);
        const auto delay = std::clamp(gap / cfg_.frameMs - 0.125, 0.0, double(kMaxAdaptiveDelay));
        increase = std::max(increase, std::min(initialRoom, int(delay) - productionDelay()));
      }
    }
    lastLargeStall_ = {time, elapsedMs};
    lastLargeWindowGapMs_ = stalledWindowGapMs_;
    lastLargeWindowSeat_ = stalledWindowSeat_;
  }
  if (repeated || repeatedLarge)
    requestExtraDelay(uint8_t(std::min<int>(adaptiveExtraLimit_, adaptiveExtra_ + increase)), time);
}

void LockstepSession::requestExtraDelay(uint8_t extra, uint64_t time) {
  if (time < requestUntilMs_ && extra < requestedExtra_) return;
  requestedExtra_ = extra;
  requestUntilMs_ = time + kStallWindowMs;
}

void LockstepSession::updateAdaptiveDelay() {
  const uint64_t cooldown = adaptiveExtra_ == 0 ? kAdaptInitialCooldownMs : kAdaptCooldownMs;
  if (!cfg_.isHost || requestedExtra_ == 0 || requestedExtra_ > adaptiveExtraLimit_ ||
      pauseAt_ != kNone || resyncBusy() ||
      now() >= requestUntilMs_ ||
      now() - adaptiveChangedMs_ < cooldown) return;
  if (requestedExtra_ > adaptiveExtra_ + 1) jumpedAdaptiveDelay_ = true;
  adaptiveExtra_ = requestedExtra_;
  requestedExtra_ = 0;
  adaptiveChangedMs_ = now();
  recentStalls_ = {};
  lastLargeStall_ = {};
  logf("[host] input production delay is now %d frames", productionDelay());
}

void LockstepSession::produce() {
  if (!(active_ & bit(cfg_.mySeat))) return;
  uint8_t buf[kMaxInputSize];
  uint64_t limit = std::min<uint64_t>(uint64_t(frame_) + productionDelay(), kNone - 1);
  // Production stops at N-1+delay: the host freezes [N, N+delay) into the snapshot tail.
  if (pauseAt_ != kNone) limit = std::min(limit, uint64_t(pauseAt_) + delay_ - 1);
  const uint32_t first = prodNext_;
  while (prodNext_ <= limit) {
    memset(buf, 0, sizeof buf);
    if (source_) source_(prodNext_, buf);
    put(cfg_.mySeat - 1, prodNext_, buf);
    prodNext_++;
    newInput_ = true;
  }
  if (prodNext_ != first) updatePublishedExtra();
}

void LockstepSession::service(int waitMs) {
  if (state_ == State::Failed) return;
  pump(0);
  timers(false);
  if (waitMs > 0) pump(waitMs);
}

StepResult LockstepSession::step(int waitMs) {
  if (state_ == State::Failed) return StepResult::Failed;
  pump(0);
  timers(true);
  if (state_ == State::Failed) return StepResult::Failed;
  if (state_ == State::Lobby) {
    pump(waitMs);
    return (in_.id != 0 && !in_.loaded) ? StepResult::Syncing : StepResult::Lobby;
  }
  if (frame_ >= cfg_.stopFrame) {
    if (!pendingChecks_.empty()) {
      pump(waitMs);
      return StepResult::Paused;
    }
    if (!doneHash_.count(cfg_.mySeat)) doneHash_[cfg_.mySeat] = core_.hash();
    if (now() - lastDoneMs_ >= 100) {
      Writer w;
      w.u64(doneHash_[cfg_.mySeat]);
      sendHeader(kDone, epoch_, frame_, w.b.data(), w.b.size());
      lastDoneMs_ = now();
    }
    produce();
    if (newInput_) sendWindow();
    pump(waitMs);
    return StepResult::Finished;
  }
  if (frame_ >= pauseAt_) {
    produce();
    if (newInput_) sendWindow();
    if (cfg_.isHost && snapshotPending_) {
      if (reachedPauseMs_ == 0) reachedPauseMs_ = now();
      if (tailComplete() || now() - reachedPauseMs_ > uint64_t(cfg_.tailWaitMs)) hostBuildSnapshot();
      if (frame_ < pauseAt_) return StepResult::Paused;
    }
    pump(waitMs);
    return StepResult::Paused;
  }
  const bool waitForHost = roomDelay_.current && !delayReady();
  if (!waitForHost) produce();
  const int interval = newInput_ ? cfg_.minSendIntervalMs : cfg_.sendIntervalMs;
  if (now() - lastWindowMs_ >= uint64_t(interval)) sendWindow();

  uint8_t in[kMaxSeats][kMaxInputSize];
  uint8_t missing = waitForHost ? bit(hostSeat_) : 0;
  int seats = std::min(core_.seats(), kMaxSeats);
  for (int s = 1; s <= seats; s++)
    if (!inputFor(s, frame_, in[s - 1])) missing |= bit(s);
  waitingOn_ = missing;
  if (missing) {
    if (stallFrame_ != frame_) {
      stats_.stalls++;
      stallStartMs_ = now();
      stalledWindowGapMs_ = 0;
      stalledWindowSeat_ = 0;
    }
    stallFrame_ = frame_;
    if (cfg_.inputsOnly && now() - stallStartMs_ >= kInputTimeoutMs) {
      departed_ = true;
      endRound("input timed out. Return to the room for a rematch");
      return StepResult::Failed;
    }
    pump(waitMs);
    return StepResult::Stalled;
  }
  if (stallFrame_ == frame_) {
    const uint64_t elapsed = now() - stallStartMs_;
    stats_.stallMs += elapsed;
    recordStall(elapsed);
  }
  if (roomDelay_.current) measureInputMargin(stallFrame_ == frame_ ? now() - stallStartMs_ : 0);
  measureSlack();
  for (int s = 1; s <= seats; s++) core_.setInput(s, in[s - 1]);
  const uint32_t nextFrame = frame_ + 1;
  core_.runFrame(nextFrame == cfg_.stopFrame ||
                 (cfg_.crcInterval > 0 && nextFrame % uint32_t(cfg_.crcInterval) == 0));
  if (!core_.healthy()) {
    endRound("the emulator stopped");
    return StepResult::Failed;
  }
  frame_++;
  stats_.framesRun++;
  if (cfg_.roomProgress && canKeepProgress() && frame_ % 120 == 0) cfg_.roomProgress->capture();
  crcCheckpoint();
  return StepResult::Ran;
}

void LockstepSession::crcCheckpoint() {
  if (cfg_.crcInterval <= 0 || frame_ % uint32_t(cfg_.crcInterval) != 0) return;
  uint64_t h = core_.hash();
  if (!core_.healthy()) {
    endRound("the emulator could not verify the session");
    return;
  }
  myCrc_[frame_] = h;
  if (myCrc_.size() > 16) {
    if (pendingChecks_.count(myCrc_.begin()->first)) {
      endRound("a state hash could not be verified in time");
      return;
    }
    myCrc_.erase(myCrc_.begin());
  }
  if (cfg_.inputsOnly) {
    const uint8_t mask = cfg_.isHost ? uint8_t(active_ & ~bit(cfg_.mySeat)) : bit(cfg_.mySeat);
    if (mask) pendingChecks_[frame_] = {now(), mask};
  }
  if (cfg_.isHost) {
    hostCompare(frame_);
  } else if (active_ & bit(cfg_.mySeat)) {
    Writer w;
    w.u64(h);
    sendHeader(kCrc, epoch_, frame_, w.b.data(), w.b.size());
  }
}

void LockstepSession::retryChecks(uint64_t time) {
  if (cfg_.isHost || time - lastCheckRetryMs_ < 250) return;
  for (const auto& entry : pendingChecks_) {
    if (time - entry.second.since < 250) break;
    Writer w;
    w.u64(myCrc_.at(entry.first));
    sendHeader(kCrc, epoch_, entry.first, w.b.data(), w.b.size());
    lastCheckRetryMs_ = time;
  }
}

void LockstepSession::hostCompare(uint32_t f) {
  if (pauseAt_ != kNone || resyncBusy()) return;
  for (auto& m : peerCrc_)
    while (m.size() > 32) m.erase(m.begin());
  auto mine = myCrc_.find(f);
  if (mine == myCrc_.end()) return;
  for (int s = 1; s <= kMaxSeats; s++) {
    auto& m = peerCrc_[s - 1];
    auto it = m.find(f);
    if (it == m.end()) continue;
    auto pending = pendingChecks_.find(f);
    const bool waiting = pending != pendingChecks_.end() && (pending->second.seats & bit(s));
    if (!cfg_.inputsOnly || waiting) stats_.crcChecks++;
    if (it->second != mine->second) {
      stats_.crcMismatches++;
      logf("[host] frame %u: seat %d hash %016llx, host %016llx", f, s,
           (unsigned long long)it->second, (unsigned long long)mine->second);
      scheduleResync("divergence", 0, 0);
      m.erase(it);
      return;
    }
    if (cfg_.inputsOnly) {
      if (pending == pendingChecks_.end()) {
        const auto target = uint8_t(s);
        sendHeader(kChecked, epoch_, f, &target, 1);
      } else {
        pending->second.seats &= ~bit(s);
        if (!pending->second.seats) {
          pendingChecks_.erase(pending);
          for (uint8_t target = 1; target <= kMaxSeats; ++target)
            if (target != cfg_.mySeat && (active_ & bit(target))) sendHeader(kChecked, epoch_, f, &target, 1);
        }
      }
    }
    m.erase(it);
  }
}

bool LockstepSession::resyncBusy() const {
  const uint8_t want = uint8_t(pendingActive_ & ~bit(cfg_.mySeat));
  return snapshotPending_ || (out_.id != 0 && out_.kind == kXferState && (ackMask_ & want) != want);
}

void LockstepSession::scheduleResync(const char* why, uint8_t addSeats, uint8_t dropSeats) {
  if (!cfg_.isHost || state_ != State::Running) return;
  if (cfg_.inputsOnly) {
    endRound(std::string("round ended (") + why + "). Return to the room for a rematch");
    return;
  }
  if (resyncBusy()) {
    queuedAdd_ |= addSeats;
    queuedDrop_ |= dropSeats;
    queuedResync_ = true;
    return;
  }
  int maxRtt = 0;
  for (int s = 0; s < kMaxSeats; s++) maxRtt = std::max(maxRtt, minRtt_[s]);
  // A peer runs at most delay+1 frames ahead of the host; the rest covers the 'P' crossing the path.
  const int productionMax = delay_ + adaptiveExtraLimit_;
  uint32_t margin = uint32_t(productionMax) + 4 + uint32_t(std::ceil(2.0 * maxRtt / cfg_.frameMs));
  uint32_t n = frame_ + margin;
  if (n >= cfg_.stopFrame) {
    logf("[host] %s: no resync, frame %u is past the stop frame", why, n);
    return;
  }
  pauseAt_ = n;
  pauseXfer_ = nextXferId_++;
  pendingActive_ = uint8_t((active_ | addSeats) & ~dropSeats);
  uint8_t silent = 0;
  for (int s = 1; s <= kMaxSeats; s++)
    if (s != cfg_.mySeat && (active_ & bit(s)) && now() - peers_[s - 1].lastHeardMs > 1000) silent |= bit(s);
  fillMask_ = uint8_t((addSeats | dropSeats | silent) & active_);
  snapshotPending_ = true;
  reachedPauseMs_ = 0;
  stats_.resyncs++;
  logf("[host] resync (%s) at frame %u, xfer %u, seats 0x%x, fill 0x%x", why, n, pauseXfer_,
       pendingActive_, fillMask_);
  sendPause();
}

bool LockstepSession::tailComplete() {
  for (int s = 1; s <= kMaxSeats; s++) {
    if (!(active_ & bit(s)) || (fillMask_ & bit(s)) || !(pendingActive_ & bit(s))) continue;
    Ring& r = ring_[s - 1];
    for (int i = 0; i < delay_; i++) {
      uint32_t f = pauseAt_ + uint32_t(i);
      if (r.frame[f % kRing] != f) return false;
    }
  }
  return true;
}

void LockstepSession::hostBuildSnapshot() {
  size_t sz = core_.stateSize();
  std::vector<uint8_t> state(sz);
  if (!core_.save(state.data())) {
    logf("[host] save failed at frame %u, retrying next step", frame_);
    return;
  }
  Writer w;
  w.u32(kBlobMagic);
  w.u8(kXferState);
  w.u32(pauseAt_);
  w.u16(uint16_t(pauseXfer_));
  w.u8(uint8_t(delay_));
  w.u8(pendingActive_);
  w.u32(uint32_t(sz));
  w.bytes(state.data(), sz);
  uint8_t buf[kMaxInputSize];
  for (int s = 1; s <= kMaxSeats; s++) {
    if (!(pendingActive_ & bit(s))) continue;
    w.u8(ring_[s - 1].size);
    for (int i = 0; i < delay_; i++) {
      uint32_t f = pauseAt_ + uint32_t(i);
      Ring& r = ring_[s - 1];
      if ((active_ & bit(s)) && !(fillMask_ & bit(s)) && r.frame[f % kRing] == f)
        memcpy(buf, &r.data[size_t(f % kRing) * r.size], r.size);
      else
        memset(buf, 0, r.size);
      w.bytes(buf, r.size);
    }
  }
  std::vector<uint8_t> blob = compress(w.b.data(), w.b.size());
  logf("[host] snapshot frame %u: state %zu B, blob %zu B", pauseAt_, sz, blob.size());
  uint32_t n = pauseAt_;
  snapshotPending_ = false;
  startXfer(kXferState, n, pauseXfer_, std::move(blob));
  // The host runs from load(x) like everyone else, not from the live state x came from.
  if (!applyBlob(w.b, true)) fail("host could not load its own snapshot");
}

void LockstepSession::startXfer(uint8_t kind, uint32_t frame, uint32_t id, std::vector<uint8_t> blob) {
  out_ = Xfer{};
  out_.id = id;
  out_.kind = kind;
  out_.stride = uint16_t(cfg_.chunkPayload);
  out_.blobSize = uint32_t(blob.size());
  out_.total = uint32_t((blob.size() + out_.stride - 1) / out_.stride);
  out_.blob = std::move(blob);
  outFrame_ = frame;
  ackMask_ = 0;
  xferStartMs_ = now();
  pacerQueue_.clear();
  queued_.assign(out_.total, 0);
  for (uint32_t i = 0; i < out_.total; i++) {
    pacerQueue_.push_back(i);
    queued_[i] = 1;
  }
  sendPause();
}

void LockstepSession::pacerRun() {
  if (out_.id == 0 || pacerQueue_.empty()) {
    tokensMs_ = now();
    return;
  }
  uint64_t t = now();
  double burst = std::max(65536.0, cfg_.uploadBytesPerSec / 20.0);
  tokens_ = std::min(burst, tokens_ + double(t - tokensMs_) * cfg_.uploadBytesPerSec / 1000.0);
  tokensMs_ = t;
  size_t head = 0;
  while (head < pacerQueue_.size()) {
    uint32_t idx = pacerQueue_[head];
    uint32_t off = idx * out_.stride;
    uint32_t len = std::min<uint32_t>(out_.stride, out_.blobSize - off);
    double cost = double(len + kHeaderSize + 18) * net_.fanout();
    if (tokens_ < cost) break;
    tokens_ -= cost;
    Writer w;
    w.u8(out_.kind);
    w.u32(out_.total);
    w.u32(idx);
    w.u32(out_.blobSize);
    w.u16(out_.stride);
    w.u16(uint16_t(len));
    w.bytes(out_.blob.data() + off, len);
    sendHeader(kChunk, 0, out_.id, w.b.data(), w.b.size());
    stats_.chunksSent++;
    queued_[idx] = 0;
    head++;
  }
  pacerQueue_.erase(pacerQueue_.begin(), pacerQueue_.begin() + long(head));
}

void LockstepSession::onNack(uint32_t xferId, const uint8_t* body, size_t n) {
  if (xferId != out_.id || out_.id == 0) return;
  Reader b(body, n);
  uint16_t count = b.u16();
  for (uint16_t i = 0; i < count && b.ok; i++) {
    uint32_t idx = b.u32();
    if (!b.ok || idx >= out_.total || queued_[idx]) continue;
    queued_[idx] = 1;
    pacerQueue_.push_back(idx);
    stats_.chunksResent++;
  }
}

void LockstepSession::prepareIn(uint32_t id, uint8_t kind, uint32_t total, uint32_t blobSize, uint16_t stride) {
  if (in_.id != id) {
    in_ = Xfer{};
    in_.id = id;
    in_.kind = kind;
    in_.lastChunkMs = now();
  }
  if (in_.total == 0 && total > 0 && stride > 0 && blobSize <= uint32_t(total) * stride) {
    in_.total = total;
    in_.blobSize = blobSize;
    in_.stride = stride;
    in_.blob.assign(blobSize, 0);
    in_.have.assign(total, 0);
    in_.haveCount = 0;
  }
}

void LockstepSession::onPause(int seat, uint16_t, uint32_t pauseFrame, const uint8_t* body, size_t n) {
  (void)seat;
  Reader b(body, n);
  uint32_t id = b.u32();
  uint8_t kind = b.u8();
  uint8_t fill = b.u8();
  uint8_t after = b.u8();
  uint32_t total = b.u32();
  uint32_t blobSize = b.u32();
  uint16_t stride = b.u16();
  if (!b.ok || id < in_.id) return;
  (void)after;
  if (id == in_.id && in_.loaded) {
    sendHeader(kLoaded, 0, id);  // our ack was lost
    return;
  }
  if (kind == kXferState && state_ == State::Running && id > lastPauseSeen_) {
    lastPauseSeen_ = id;
    pauseAt_ = pauseFrame;
    fillMask_ = fill;
  }
  prepareIn(id, kind, total, blobSize, stride);
}

void LockstepSession::onChunk(uint32_t xferId, const uint8_t* body, size_t n) {
  Reader b(body, n);
  uint8_t kind = b.u8();
  uint32_t total = b.u32();
  uint32_t idx = b.u32();
  uint32_t blobSize = b.u32();
  uint16_t stride = b.u16();
  uint16_t len = b.u16();
  const uint8_t* data = b.bytes(len);
  if (!data || xferId < in_.id) return;
  if (xferId == in_.id && in_.loaded) return;
  prepareIn(xferId, kind, total, blobSize, stride);
  if (in_.total == 0 || idx >= in_.total || stride != in_.stride) return;
  uint64_t off = uint64_t(idx) * stride;
  if (off + len > in_.blobSize) return;
  in_.lastChunkMs = now();
  if (in_.have[idx]) return;
  memcpy(&in_.blob[off], data, len);
  in_.have[idx] = 1;
  in_.haveCount++;
  if (in_.haveCount < in_.total) return;
  std::vector<uint8_t> raw;
  if (!decompress(in_.blob.data(), in_.blob.size(), &raw)) {
    fail("snapshot " + std::to_string(in_.id) + " does not decompress");
    return;
  }
  if (!applyBlob(raw, false)) return;
  in_.loaded = true;
  in_.blob.clear();
  for (int i = 0; i < 3; i++) sendHeader(kLoaded, 0, in_.id);
  if (kind == kXferSaveRam) onGoReady();
}

void LockstepSession::nackRun() {
  if (in_.id == 0 || in_.loaded || in_.total == 0) return;
  uint64_t t = now();
  // A 30 ms lull means the blast paused; asking sooner re-requests chunks still in flight.
  if (t - in_.lastChunkMs < 30 || t - in_.lastNackMs < 40) return;
  Writer w;
  w.u16(0);
  uint16_t count = 0;
  for (uint32_t i = 0; i < in_.total && count < kMaxNack; i++) {
    if (in_.have[i]) continue;
    w.u32(i);
    count++;
  }
  if (count == 0) return;
  w.b[0] = uint8_t(count);
  w.b[1] = uint8_t(count >> 8);
  sendHeader(kNack, 0, in_.id, w.b.data(), w.b.size());
  in_.lastNackMs = t;
  stats_.nacksSent++;
}

bool LockstepSession::applyBlob(const std::vector<uint8_t>& raw, bool hostSide) {
  Reader b(raw.data(), raw.size());
  if (b.u32() != kBlobMagic) {
    fail("snapshot has no lockstep header");
    return false;
  }
  uint8_t kind = b.u8();
  if (kind == kXferSaveRam) {
    uint32_t len = b.u32();
    const uint8_t* d = b.bytes(len);
    if (!d || !sram_ || sram_->saveRamSize() != len || !sram_->writeSaveRam(d, len)) {
      fail("host save RAM (" + std::to_string(len) + " B) cannot be loaded here");
      return false;
    }
    logf("[seat %d] save RAM loaded, %u B", cfg_.mySeat, len);
    return true;
  }
  uint32_t n = b.u32();
  uint16_t epoch = b.u16();
  uint8_t delay = b.u8();
  uint8_t active = b.u8();
  uint32_t sz = b.u32();
  const uint8_t* st = b.bytes(sz);
  if (!st) {
    fail("snapshot state is truncated");
    return false;
  }
  if (uint64_t(n) + delay > kNone) {
    fail("snapshot input tail exceeds the frame range");
    return false;
  }
  const uint32_t newTailEnd = n + uint32_t(delay);
  if (!core_.loadSized(st, sz)) {
    fail("core refused the host snapshot");
    return false;
  }
  std::vector<uint8_t> preservedLocal;
  Ring& local = ring_[cfg_.mySeat - 1];
  // The legacy snapshot tail can end before this seat's already published inputs.
  if ((adaptiveExtraLimit_ || publishedExtra_) && (active_ & active & bit(cfg_.mySeat))) {
    for (uint32_t f = newTailEnd; f < prodNext_; f++) {
      const uint32_t slot = f % kRing;
      if (local.frame[slot] != f) {
        fail("snapshot would rewind beyond locally committed inputs");
        return false;
      }
      const uint8_t* record = &local.data[size_t(slot) * local.size];
      preservedLocal.insert(preservedLocal.end(), record, record + local.size);
    }
  }
  delay_ = delay;
  active_ = active;
  adaptiveExtraLimit_ = cfg_.isHost ? roomAdaptiveExtraLimit() : 0;
  adaptiveExtra_ = std::min(adaptiveExtra_, adaptiveExtraLimit_);
  adaptiveChangedMs_ = now();
  recentStalls_ = {};
  lastLargeStall_ = {};
  requestedExtra_ = 0;
  frame_ = n;
  epoch_ = epoch;
  resetRings();
  for (int s = 1; s <= kMaxSeats; s++) {
    if (!(active & bit(s))) continue;
    uint8_t size = b.u8();
    if (size != ring_[s - 1].size) {
      fail("snapshot input size for seat " + std::to_string(s) + " differs");
      return false;
    }
    for (int i = 0; i < delay_; i++) {
      const uint8_t* rec = b.bytes(size);
      if (!rec) {
        fail("snapshot tail truncated");
        return false;
      }
      put(s - 1, n + uint32_t(i), rec);
    }
  }
  tailEnd_ = newTailEnd;
  prodNext_ = tailEnd_;
  for (size_t offset = 0; offset < preservedLocal.size(); offset += local.size) {
    put(cfg_.mySeat - 1, prodNext_, &preservedLocal[offset]);
    prodNext_++;
  }
  updatePublishedExtra();
  updateWindowSize();
  resetSlack();
  pauseAt_ = kNone;
  fillMask_ = 0;
  myCrc_.clear();
  for (auto& m : peerCrc_) m.clear();
  doneHash_.clear();
  if (state_ != State::Running) {
    state_ = State::Running;
    logf("[seat %d] joined at frame %u from snapshot %u", cfg_.mySeat, n, uint32_t(epoch));
  }
  if (!hostSide) stats_.resyncs++;
  if (!(active_ & bit(cfg_.mySeat))) logf("[seat %d] watching: not in seats 0x%x", cfg_.mySeat, active_);
  lastWindowMs_ = 0;
  newInput_ = true;
  return true;
}

void LockstepSession::recordLobbyRtt(int seat, uint32_t sentMs, int rttMs) {
  const auto seatBit = bit(seat);
  if (!(cfg_.expectedSeats & seatBit)) return;

  // A probe timestamp can wrap on the wire. Match the echo to a sent probe
  // and accept only one reply for each expected seat.
  const auto probe = std::find_if(lobbyProbes_.begin(), lobbyProbes_.end(),
                                  [sentMs](const LobbyProbe& p) { return p.sentMs == sentMs; });
  if (probe == lobbyProbes_.end() || (probe->replies & seatBit)) return;
  probe->replies |= seatBit;
  const auto offset = sentMs - static_cast<uint32_t>(allPresentMs_);
  auto& bucket = lobbyRtt_[seat - 1][offset / kLobbyProbeBucketMs];
  ++bucket.samples;
  if (rttMs > bucket.peakMs) {
    bucket.peakMs = rttMs;
    bucket.peakOffsetMs = offset;
  }
}

int LockstepSession::negotiateDelay() const {
  if (cfg_.fixedDelay > 0) return cfg_.fixedDelay;
  std::vector<double> base, withJitter;
  for (int s = 1; s <= kMaxSeats; s++) {
    if (s == cfg_.mySeat || !(cfg_.expectedSeats & bit(s))) continue;
    const auto i = s - 1;
    const auto rtt = minRtt_[i];
    const auto& first = lobbyRtt_[i][0];
    const auto& second = lobbyRtt_[i][1];
    // Require two sufficiently separated peaks. One burst can straddle the
    // boundary between buckets and delay several probes.
    const auto repeated = first.samples >= 5 && second.samples >= 5 &&
        second.peakOffsetMs >= first.peakOffsetMs + kLobbyJitterPeakSeparationMs;
    const auto tail = repeated ? std::clamp(std::min(first.peakMs, second.peakMs) - rtt, 0, 200) : 0;
    logf("[host] peer %d RTT min=%d, lobby peaks=%d/%d (%u/%u samples), corroborated tail=%d",
         s, rtt, first.peakMs, second.peakMs, first.samples, second.samples, tail);
    base.push_back(rtt / 2.0);
    withJitter.push_back(rtt / 2.0 + tail);
  }
  auto longestPath = [this](std::vector<double>& legs) {
    std::sort(legs.rbegin(), legs.rend());
    if (legs.empty()) return 0.0;
    return legs[0] + (cfg_.hostIsHub && legs.size() >= 2 ? legs[1] : 0.0);
  };
  const int nominal = int((longestPath(base) + 20.0) / cfg_.frameMs) + 1;
  const int buffered = int((longestPath(withJitter) + kLobbyJitterHeadroomMs) / cfg_.frameMs) + 1;
  const int d = std::max(nominal, std::min(buffered, cfg_.maxJitterDelay));
  return std::clamp(d, cfg_.minDelay, cfg_.maxDelay);
}

bool LockstepSession::selectProgress() {
  auto* progress = cfg_.roomProgress;
  if (!fresh_) {
    const auto choices = progress ? progress->choices() : RoomProgress::Choices{};
    bool any = choices[0] != 0;
    auto shared = choices;
    for (int i = 1; i < kMaxSeats; ++i) {
      if (!(cfg_.expectedSeats & (1u << i))) continue;
      const auto& other = peers_[i].saves;
      any |= other[0] != 0;
      for (auto& id : shared)
        if (std::find(other.begin(), other.end(), id) == other.end()) id = 0;
    }
    if (!any) return true;
    for (auto id : shared) {
      if (!id) continue;
      agreedProgress_ = id;
      if (progress->restore(id)) return true;
      endRound("could not restore the room's local save");
      return false;
    }
    fresh_ = true;
  }
  if (vote_ <= 0) return false;
  for (int i = 1; i < kMaxSeats; ++i)
    if ((cfg_.expectedSeats & (1u << i)) && !peers_[i].fresh) return false;
  return true;
}

void LockstepSession::hostLobby() {
  uint8_t present = bit(cfg_.mySeat);
  for (int s = 1; s <= kMaxSeats; s++)
    if (peers_[s - 1].seen && !peers_[s - 1].rejected && now() - peers_[s - 1].lastHeardMs < 3000)
      present |= bit(s);
  if ((present & cfg_.expectedSeats) != cfg_.expectedSeats) {
    allPresentMs_ = 0;
    lobbyProbeExtended_ = false;
    lobbyProbes_.clear();
    for (auto& pair : lobbyRtt_) {
      pair[0] = {};
      pair[1] = {};
    }
    return;
  }
  if (allPresentMs_ == 0) allPresentMs_ = now();
  if (cfg_.fixedDelay == 0) {
    const auto elapsed = now() - allPresentMs_;
    if (elapsed < uint64_t(cfg_.lobbyRttMs)) return;
    if (cfg_.lobbyRttMs >= kLobbyProbeBucketMs) {
      if (!lobbyProbeExtended_) {
        for (int i = 0; i < kMaxSeats; i++) {
          const auto mask = bit(i + 1);
          if (mask == bit(cfg_.mySeat) || !(cfg_.expectedSeats & mask)) continue;
          const auto& first = lobbyRtt_[i][0];
          if (first.samples < 5 || first.peakMs - minRtt_[i] > kLobbyJitterThresholdMs)
            lobbyProbeExtended_ = true;
        }
      }
      if (lobbyProbeExtended_ && elapsed < 2 * kLobbyProbeBucketMs + kLobbyProbeDrainMs) return;
    }
  }

  if (cfg_.inputsOnly && !selectProgress()) return;
  size_t sramLen = !cfg_.inputsOnly && sram_ ? sram_->saveRamSize() : 0;
  if (sramLen > 0 && sramXfer_ == 0) {
    std::vector<uint8_t> data(sramLen);
    if (!sram_->readSaveRam(data.data())) {
      fail("cannot read the host's save RAM");
      return;
    }
    Writer w;
    w.u32(kBlobMagic);
    w.u8(kXferSaveRam);
    w.u32(uint32_t(sramLen));
    w.bytes(data.data(), sramLen);
    sramXfer_ = nextXferId_++;
    pendingActive_ = cfg_.expectedSeats;
    startXfer(kXferSaveRam, 0, sramXfer_, compress(w.b.data(), w.b.size()));
    logf("[host] pushing %zu B of save RAM", sramLen);
    return;
  }
  uint8_t peersMask = uint8_t(cfg_.expectedSeats & ~bit(cfg_.mySeat));
  if (sramXfer_ != 0 && (ackMask_ & peersMask) != peersMask) return;
  beginRunning(negotiateDelay(), cfg_.expectedSeats);
  logf("[host] GO delay=%d (%.0f ms) seats=0x%x", delay_, delay_ * cfg_.frameMs, active_);
  sendGo();
}

void LockstepSession::timers(bool stepping) {
  uint64_t t = now();
  if (state_ == State::Lobby) {
    if (cfg_.inputsOnly) {
      for (const auto& peer : peers_) {
        if (peer.seen && t - peer.lastHeardMs >= kInputTimeoutMs) {
          endRound("a player disconnected before the start. Return to the room for a rematch");
          return;
        }
      }
    }
    if (fresh_ && !vote_) {
      vote_ = cfg_.freshStartVote ? cfg_.freshStartVote() : -1;
      if (vote_ < 0) {
        if (!cfg_.isHost) for (int i = 0; i < 3; ++i) sendHello();
        endRound("declined to start without progress");
        return;
      }
    }
    if (t - lastHelloMs_ >= 100) sendHello();
    const bool sampleJitter = cfg_.isHost && cfg_.fixedDelay == 0 &&
        cfg_.lobbyRttMs >= kLobbyProbeBucketMs && allPresentMs_ &&
        t - allPresentMs_ < 2 * kLobbyProbeBucketMs;
    const auto probeInterval = sampleJitter ? kLobbyProbeIntervalMs : 50;
    if (t - lastPingMs_ >= static_cast<uint64_t>(probeInterval)) {
      if (sampleJitter) lobbyProbes_.push_back({uint32_t(t)});
      sendHeader(kPing, 0, uint32_t(t));
      lastPingMs_ = t;
    }
    if (cfg_.isHost) hostLobby();
  } else if (state_ == State::Running) {
    if (!pendingChecks_.empty() && t - pendingChecks_.begin()->second.since >= kInputTimeoutMs) {
      endRound("a state hash could not be verified in time");
      return;
    }
    updateAdaptiveDelay();
    if (t - lastHelloMs_ >= 500) sendHello();
    if (t - lastPingMs_ >= (roomDelay_.current ? 250 : 1000)) {
      sendHeader(kPing, 0, uint32_t(t));
      lastPingMs_ = t;
    }
    // Let step send the new input before a retry consumes its send interval.
    if ((!stepping || frame_ >= cfg_.stopFrame || frame_ >= pauseAt_) &&
        t - lastWindowMs_ >= uint64_t(cfg_.sendIntervalMs)) sendWindow();
    if (cfg_.isHost) {
      if (t - goStartMs_ < 1000 && t - lastGoMs_ >= 50 && (cfg_.inputsOnly || epoch_ == 0)) sendGo();
      hostCheckSeats();
    }
  }
  if (cfg_.isHost && state_ != State::Failed) {
    uint8_t want = uint8_t(pendingActive_ & ~bit(cfg_.mySeat));
    bool acksMissing = out_.id != 0 && (ackMask_ & want) != want;
    if ((snapshotPending_ && t - lastPauseMs_ >= 50) || (acksMissing && t - lastPauseMs_ >= 100)) sendPause();
    pacerRun();
    if (queuedResync_ && !resyncBusy() && state_ == State::Running) {
      queuedResync_ = false;
      uint8_t a = queuedAdd_, d = queuedDrop_;
      queuedAdd_ = queuedDrop_ = 0;
      scheduleResync("queued", a, d);
    }
  }
  nackRun();
}

void LockstepSession::hostCheckSeats() {
  if (cfg_.seatTimeoutMs <= 0 || resyncBusy()) return;
  for (int s = 1; s <= kMaxSeats; s++) {
    if (s == cfg_.mySeat || !(active_ & bit(s))) continue;
    if (now() - peers_[s - 1].lastHeardMs > uint64_t(cfg_.seatTimeoutMs)) {
      logf("[host] seat %d silent for %d ms: playing it neutral", s, cfg_.seatTimeoutMs);
      scheduleResync("seat timeout", 0, bit(s));
      return;
    }
  }
}

bool LockstepSession::allDone() const {
  if (cfg_.inputsOnly && (!running() || frame_ < cfg_.stopFrame || !pendingChecks_.empty())) return false;
  for (int s = 1; s <= kMaxSeats; s++)
    if ((active_ & bit(s)) && !doneHash_.count(s)) return false;
  return true;
}

}  // namespace lockstep
