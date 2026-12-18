#include "lockstep/session.h"

#include <algorithm>

namespace lockstep {

void LockstepSession::readDelayVote(int seat, uint8_t sent, uint8_t wanted, uint8_t proposal,
                                    uint8_t flags, uint32_t at) {
  auto& d = roomDelay_;
  auto valid = [&](int frames) { return frames >= d.floor && frames <= d.limit; };
  if (!valid(sent) || !valid(wanted) || (at && !valid(proposal)) || flags > 3) return;
  remoteExtra_[seat - 1] = sent;
  d.votes[seat - 1] = {sent, wanted, bool(flags & 2)};
  if (cfg_.isHost) {
    if (at && at == d.at && d.proposal == proposal && frame_ < at) {
      d.ack |= uint8_t(1u << (seat - 1));
      if (d.ack == active_) d.committed = true;
    }
  } else if (seat == hostSeat_ && at > d.applied && at <= frame_ + 64) {
    if (at < d.at) return;
    if (at != d.at) d.committed = false;
    d.at = at;
    d.proposal = proposal;
    if (flags & 1) d.committed = true;
    updateWindowSize();
  } else if (seat == hostSeat_ && !at && d.at && !d.committed && newestIn_[seat - 1] >= d.at) {
    d.applied = d.at;
    d.at = d.proposal = 0;
    updateWindowSize();
  }
}

void LockstepSession::measureInputMargin(uint64_t waitMs) {
  auto& d = roomDelay_;
  bool empty = false;
  int rtt = 0;
  for (int i = 0; i < kMaxSeats; ++i) {
    if (i + 1 == cfg_.mySeat || !(active_ & (1u << i))) continue;
    if (newestIn_[i] <= frame_) empty = true;
    rtt = std::max(rtt, stats_.rttMs[i]);
  }
  d.empty += empty;
  d.late += waitMs >= 5;
  d.wait += waitMs;
  d.peak = std::max(d.peak, waitMs);
  ++d.frames;
  const uint64_t elapsed = now() - d.windowStart;
  auto& me = d.votes[cfg_.mySeat - 1];
  if (elapsed >= 250) me.busy = elapsed > d.wait + 1.07 * d.frames * cfg_.frameMs;
  const bool spike = d.peak > 120 && d.wait < 2 * d.peak;
  const bool sustained = !spike && elapsed >= 350 && d.late >= 3 && d.wait >= elapsed / 5;
  if (!sustained && elapsed < 1000) return;
  me.wanted = d.current;
  const bool stable = !d.empty && !d.wait;
  d.goodWindows = stable ? d.goodWindows + 1 : 0;
  const uint64_t pressure = d.current > 4 ? 60 : 18;
  const unsigned goodRequired = d.current > 4 ? 2 : d.current > 3 ? 3 : 15;
  if (!spike && d.late >= 2 && d.wait >= pressure) {
    const int needed = sustained && d.empty * 3 > d.frames ?
        int((rtt / 2.0 + 8.0) / cfg_.frameMs) + 1 : d.current + 1;
    me.wanted = uint8_t(std::clamp(needed, std::min<int>(d.current + 1, d.limit), int(d.limit)));
  } else if (d.goodWindows >= goodRequired && d.current > d.floor) {
    me.wanted = d.current - 1;
  }
  d.frames = d.empty = d.late = 0;
  d.wait = d.peak = 0;
  d.windowStart = now();
}

void LockstepSession::proposeDelay() {
  auto& d = roomDelay_;
  if (now() - d.changed < 500) return;
  int target = d.floor;
  bool busy = false;
  for (int i = 0; i < kMaxSeats; ++i) {
    if (!(active_ & (1u << i))) continue;
    const auto& vote = d.votes[i];
    if (vote.current != d.current) return;
    target = std::max<int>(target, vote.wanted);
    busy |= vote.busy;
  }
  if (busy) d.busyUntil = now() + 1750;
  if (target == d.current || (target <= d.current + 1 && (now() < d.busyUntil || now() - d.changed < 1250)))
    return;
  d.proposal = uint8_t(target);
  d.ack = uint8_t(1u << (cfg_.mySeat - 1));
  d.at = frame_ + 2 * d.proposal + 6;
  updateWindowSize();
}

bool LockstepSession::delayReady() {
  auto& d = roomDelay_;
  if (d.at && d.at <= frame_) {
    if (!d.committed) {
      if (!cfg_.isHost) return false;
      d.at = d.proposal = 0;
    } else if (d.applied != d.at) {
      d.current = d.proposal;
      d.applied = d.at;
      d.frames = d.empty = d.late = d.goodWindows = 0;
      d.wait = d.peak = 0;
      d.windowStart = d.changed = now();
      d.votes[cfg_.mySeat - 1] = {d.current, d.current, false};
      if (!cfg_.isHost) {
        d.at = d.proposal = 0;
        d.committed = false;
      }
    } else {
      for (int i = 0; i < kMaxSeats; ++i) {
        if ((active_ & (1u << i)) && d.votes[i].current != d.current) return true;
      }
      d.at = d.proposal = 0;
      d.committed = false;
    }
    updateWindowSize();
  }
  if (cfg_.isHost && !d.at) proposeDelay();
  return true;
}

}  // namespace lockstep
