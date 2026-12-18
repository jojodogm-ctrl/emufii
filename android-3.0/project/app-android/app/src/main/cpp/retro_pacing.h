#pragma once

#include <algorithm>
#include <chrono>

class RetroPacing {
  using Time = std::chrono::steady_clock::time_point;
  using Duration = std::chrono::steady_clock::duration;

 public:
  Time deadline(Time began, Time now, Duration period, Duration stretch, bool paired) {
    if (previous_ == Time{} || now - next_ > std::chrono::milliseconds(750)) {
      next_ = began;
      previous_ = {};
    }
    next_ += period + stretch;
    next_ = std::max(next_, now - 7 * period);
    // N64 alternates expensive and light retraces. Count both before imposing a wait.
    const auto earliest = paired && previous_ != Time{} ? previous_ + 7 * period / 4
                                                       : began + 7 * period / 8;
    previous_ = began;
    return std::max(next_, earliest);
  }

 private:
  Time previous_{}, next_{};
};
