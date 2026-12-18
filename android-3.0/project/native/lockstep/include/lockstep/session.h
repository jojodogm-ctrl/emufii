#pragma once

#include <array>
#include <cstdint>
#include <functional>
#include <map>
#include <string>
#include <vector>

#include "lockstep/core.h"
#include "lockstep/room_progress.h"
#include "lockstep/transport.h"

namespace lockstep {

constexpr int kMaxSeats = 4;
constexpr int kMaxInputSize = 64;
constexpr uint8_t kProtocolVersion = 1;
constexpr uint8_t kInputProtocolVersion = 2;
constexpr uint64_t kInputTimeoutMs = 10000;

/** What every peer must share for frame 0 to be identical everywhere. */
struct Identity {
  std::string coreId;       // libretro library_name
  std::string coreVersion;  // libretro library_version
  uint32_t romCrc = 0;      // header-less where the system has a header (iNES)
  uint64_t optionsHash = 0; // effective core options plus controller devices
  uint64_t state0Hash = 0;  // core hash right after load, before any save RAM; 0 skips the check
};

struct SessionConfig {
  uint32_t sessionId = 0;
  int mySeat = 1;                  // 1..4
  bool isHost = false;
  bool hostIsHub = true;           // peers reach each other through the host, not a relay
  uint8_t expectedSeats = 0;       // host: bit (seat-1) for every seat to wait for before GO
  uint8_t inputSize[kMaxSeats] = {0, 0, 0, 0};  // 0 = core->inputSize()
  int fixedDelay = 0;              // 0 = from RTT
  int minDelay = 2;
  int maxDelay = 12;
  int maxJitterDelay = 12;
  bool adaptiveDelay = false;     // allows bounded post-GO increases when fixedDelay is unset
  bool inputsOnly = false;
  RoomProgress* roomProgress = nullptr;
  std::function<int()> freshStartVote;
  double frameMs = 1000.0 / 60.0988;  // NES NTSC
  int window = 24;                 // frames per 'W', raised to 2*delay+4 when the delay needs it
  int sendIntervalMs = 8;
  int minSendIntervalMs = 1;
  uint32_t uploadBytesPerSec = 1000000;
  int chunkPayload = 1200;         // whole datagram stays under a 1280 IPv6 / WireGuard MTU
  int crcInterval = 600;
  int lobbyRttMs = 500;
  int seatTimeoutMs = 0;           // host: 0 waits for a silent seat forever, else plays it neutral
  int tailWaitMs = 1000;
  uint32_t stopFrame = 0xFFFFFFFFu;
  std::function<uint64_t()> clockMs;  // default steady clock
  std::function<void(const std::string&)> log;
};

struct SessionStats {
  uint64_t framesRun = 0;
  uint64_t stalls = 0;           // frames that had to wait for an input
  uint64_t stallMs = 0;          // wall time spent waiting, summed
  uint64_t resyncs = 0;          // host: scheduled; peer: loaded
  uint64_t crcChecks = 0;
  uint64_t crcAcks = 0;
  uint64_t crcMismatches = 0;
  uint64_t chunksSent = 0;
  uint64_t chunksResent = 0;
  uint64_t nacksSent = 0;
  uint64_t packetsIn = 0;
  uint64_t packetsOut = 0;
  uint64_t foreignDropped = 0;
  uint64_t staleEpochDropped = 0;
  int rttMs[kMaxSeats] = {0, 0, 0, 0};
};

enum class StepResult { Lobby, Syncing, Ran, Stalled, Paused, Finished, Failed };

class LockstepSession {
 public:
  using InputSource = std::function<void(uint32_t frame, uint8_t* out)>;

  LockstepSession(Core& core, Transport& net, const SessionConfig& cfg, const Identity& id,
                  SaveRam* sram = nullptr);

  /** Called once per produced frame, `delay` frames ahead of the frame being run. */
  void setInputSource(InputSource src) { source_ = std::move(src); }
  /** Pumps the network for up to waitMs when nothing can run, runs at most one frame. */
  StepResult step(int waitMs = 0);
  /** Network and timers without running a frame: what a paced frontend calls while it waits for vsync. */
  void service(int waitMs);
  void pump(int timeoutMs);

  uint32_t frame() const { return frame_; }
  int delay() const { return delay_; }
  int productionDelay() const { return roomDelay_.current ? roomDelay_.current : delay_ + adaptiveExtra_; }
  uint8_t activeSeats() const { return active_; }
  uint16_t epoch() const { return epoch_; }
  bool running() const { return state_ == State::Running; }
  bool waitingForFreshStart() const { return state_ == State::Lobby && fresh_ && vote_ == 0; }
  bool canKeepProgress() const {
    return cfg_.inputsOnly && frame_ && !fresh_ && pendingChecks_.empty() && (running() || departed_);
  }
  void leave();
  const std::string& error() const { return error_; }
  const SessionStats& stats() const { return stats_; }
  /** Seats the current frame waits on, as a mask. */
  uint8_t waitingOn() const { return waitingOn_; }
  /**
   * Frames this peer runs ahead of the furthest-behind peer, from the input slack both sides
   * report: positive means a paced frontend should stretch its frames until it is back near 0.
   * Without it the host stays one network trip ahead of every guest for the whole session (it
   * starts at GO, they start when GO arrives), so its margin is the delay minus a full RTT and
   * every jitter spike becomes a stall.
   */
  double lead() const { return lead_; }

  /** After stopFrame: announces the final hash and reports whether every active seat did too. */
  bool allDone() const;
  const std::map<int, uint64_t>& doneHashes() const { return doneHash_; }

 private:
  enum class State { Lobby, Running, Failed };
  struct Ring {
    std::vector<uint32_t> frame;
    std::vector<uint8_t> data;
    uint8_t size = 1;
  };
  struct Xfer {
    uint32_t id = 0;
    uint8_t kind = 0;
    uint32_t total = 0;
    uint32_t blobSize = 0;
    uint16_t stride = 0;
    std::vector<uint8_t> blob;
    std::vector<uint8_t> have;
    uint32_t haveCount = 0;
    uint64_t lastChunkMs = 0;
    uint64_t lastNackMs = 0;
    bool loaded = false;
  };
  struct Peer {
    bool seen = false;
    bool rejected = false;
    uint32_t nonce = 0;
    uint64_t nonceSeenMs = 0;
    uint32_t challenger = 0;
    uint64_t challengerSinceMs = 0;
    uint64_t challengerLastMs = 0;
    uint64_t lastHeardMs = 0;
    uint16_t epoch = 0;
    bool running = false;
    uint8_t maxAdaptiveDelay = 0;
    RoomProgress::Choices saves{};
    bool fresh = false;
  };

  uint64_t now() const;
  void logf(const char* fmt, ...) const;
  void fail(const std::string& why);

  void handle(const uint8_t* p, size_t n);
  void onHello(int seat, const uint8_t* body, size_t n, uint16_t epoch, uint32_t frame);
  void onWindow(int seat, uint16_t epoch, uint32_t newest, const uint8_t* body, size_t n);
  void onPause(int seat, uint16_t epoch, uint32_t pauseFrame, const uint8_t* body, size_t n);
  void onChunk(uint32_t xferId, const uint8_t* body, size_t n);
  void onNack(uint32_t xferId, const uint8_t* body, size_t n);
  void onGo(int seat, uint16_t delay, const uint8_t* body, size_t n);

  void sendHeader(uint8_t tag, uint16_t aux, uint32_t frame, const uint8_t* body = nullptr,
                  size_t n = 0);
  void sendHello();
  void sendWindow();
  void sendPause();
  void sendGo();
  void endRound(const std::string& reason);
  bool selectProgress();
  void timers(bool stepping);
  void pacerRun();
  void nackRun();

  void hostLobby();
  void hostCheckSeats();
  int negotiateDelay() const;
  void recordLobbyRtt(int seat, uint32_t sentMs, int rttMs);
  void requestRejoin(int seat, const char* why);
  void scheduleResync(const char* why, uint8_t addSeats, uint8_t dropSeats);
  bool resyncBusy() const;
  bool tailComplete();
  void hostBuildSnapshot();
  void startXfer(uint8_t kind, uint32_t frame, uint32_t id, std::vector<uint8_t> blob);
  void prepareIn(uint32_t id, uint8_t kind, uint32_t total, uint32_t blobSize, uint16_t stride);
  bool applyBlob(const std::vector<uint8_t>& raw, bool hostSide);
  void onGoReady();
  void beginRunning(int delay, uint8_t active);
  void resetRings();

  bool inputFor(int seat, uint32_t f, uint8_t* out);
  void put(int seatIdx, uint32_t f, const uint8_t* in);
  void produce();
  void crcCheckpoint();
  void retryChecks(uint64_t time);
  void hostCompare(uint32_t f);
  void resetSlack();
  void measureSlack();
  int adaptiveDelayLimit() const;
  uint8_t roomAdaptiveExtraLimit() const;
  void updateAdaptiveDelay();
  void recordStall(uint64_t elapsedMs);
  void requestExtraDelay(uint8_t extra, uint64_t time);
  void readAdaptiveWindow(int seat, bool newestWindow, uint8_t target, uint8_t extraLimit,
                          uint8_t request, uint8_t publishedExtra);
  void updateWindowSize();
  void updatePublishedExtra();
  void measureInputMargin(uint64_t waitMs);
  void proposeDelay();
  bool delayReady();
  void readDelayVote(int seat, uint8_t sent, uint8_t wanted, uint8_t proposal, uint8_t flags, uint32_t at);

  struct DelayVote {
    uint8_t current = 0, wanted = 0;
    bool busy = false;
  };
  struct RoomDelay {
    uint8_t current = 0, limit = 0, floor = 0;
    DelayVote votes[kMaxSeats];
    uint8_t proposal = 0, ack = 0;
    uint32_t at = 0, applied = 0;
    bool committed = false;
    uint64_t changed = 0, windowStart = 0, wait = 0, peak = 0, busyUntil = 0;
    unsigned frames = 0, empty = 0, late = 0, goodWindows = 0;
  } roomDelay_;

  Core& core_;
  Transport& net_;
  SessionConfig cfg_;
  Identity id_;
  SaveRam* sram_;
  InputSource source_;

  State state_ = State::Lobby;
  std::string error_;
  SessionStats stats_;
  uint32_t nonce_;
  uint64_t startMs_;
  uint64_t agreedProgress_ = 0;
  bool fresh_ = false, departed_ = false;
  int vote_ = 0;

  uint32_t frame_ = 0;
  uint32_t prodNext_ = 0;
  int delay_ = 0;
  int window_ = 24;
  uint8_t active_ = 0;
  uint16_t epoch_ = 0;
  Ring ring_[kMaxSeats];
  uint8_t waitingOn_ = 0;
  uint32_t stallFrame_ = 0xFFFFFFFFu;
  uint64_t stallStartMs_ = 0;
  uint64_t lastWindowRxMs_[kMaxSeats]{};
  uint64_t stalledWindowGapMs_ = 0;
  int stalledWindowSeat_ = 0;
  uint8_t adaptiveExtraLimit_ = 0;
  uint8_t adaptiveExtra_ = 0, requestedExtra_ = 0, publishedExtra_ = 0;
  uint8_t remoteExtra_[kMaxSeats] = {};
  uint64_t adaptiveChangedMs_ = 0;
  uint64_t requestUntilMs_ = 0;
  struct Stall {
    uint64_t time = 0, duration = 0;
  };
  std::array<Stall, 3> recentStalls_{};
  Stall lastLargeStall_{};
  uint64_t lastLargeWindowGapMs_ = 0;
  int lastLargeWindowSeat_ = 0;
  bool jumpedAdaptiveDelay_ = false;

  int hostSeat_ = 0;                 // 0 until the host's hello arrives
  bool hostIdentityOk_ = false;
  Peer peers_[kMaxSeats];
  int minRtt_[kMaxSeats] = {0, 0, 0, 0};
  uint64_t allPresentMs_ = 0;
  bool lobbyProbeExtended_ = false;
  struct LobbyProbe {
    uint32_t sentMs;
    uint8_t replies = 0;
  };
  struct LobbyRttBucket {
    int peakMs = 0;
    uint32_t peakOffsetMs = 0;
    unsigned samples = 0;
  };
  std::vector<LobbyProbe> lobbyProbes_;
  LobbyRttBucket lobbyRtt_[kMaxSeats][2]{};

  uint32_t pauseAt_ = 0xFFFFFFFFu;
  uint8_t fillMask_ = 0;
  uint32_t pauseXfer_ = 0;
  uint64_t reachedPauseMs_ = 0;
  bool snapshotPending_ = false;
  uint8_t pendingActive_ = 0;
  uint32_t nextXferId_ = 1;
  uint8_t ackMask_ = 0;
  uint64_t xferStartMs_ = 0;
  Xfer out_;
  Xfer in_;
  std::vector<uint32_t> pacerQueue_;
  std::vector<uint8_t> queued_;
  double tokens_ = 0;
  uint64_t tokensMs_ = 0;
  uint32_t sramXfer_ = 0;
  bool sramReady_ = true;
  bool goPending_ = false;
  uint8_t goActive_ = 0;
  int goDelay_ = 0;
  uint32_t goSram_ = 0;
  uint64_t lastJoinMs_ = 0;
  uint64_t joinCooldown_[kMaxSeats] = {0, 0, 0, 0};
  uint32_t tailEnd_ = 0;
  uint32_t outFrame_ = 0;
  uint32_t lastPauseSeen_ = 0;
  bool queuedResync_ = false;
  uint8_t queuedAdd_ = 0, queuedDrop_ = 0;

  // Input slack per remote seat: how many frames before it is needed its input is here, smoothed.
  bool slackKnown_[kMaxSeats] = {};
  uint32_t newestIn_[kMaxSeats] = {};
  double slack_[kMaxSeats] = {};
  int8_t peerSlack_[kMaxSeats] = {};  // their slack for my input, quarter frames; kNoSlack if unknown
  double lead_ = 0;

  std::map<uint32_t, uint64_t> myCrc_;
  struct PendingCheck {
    uint64_t since;
    uint8_t seats;
  };
  std::map<uint32_t, PendingCheck> pendingChecks_;
  uint64_t lastCheckRetryMs_ = 0;
  std::map<uint32_t, uint64_t> peerCrc_[kMaxSeats];

  uint64_t lastHelloMs_ = 0, lastPingMs_ = 0, lastWindowMs_ = 0, lastPauseMs_ = 0,
           lastGoMs_ = 0, goStartMs_ = 0, lastDoneMs_ = 0;
  bool newInput_ = false;
  std::vector<uint8_t> scratch_;
  std::map<int, uint64_t> doneHash_;
};

std::string describe(StepResult r);

}  // namespace lockstep
