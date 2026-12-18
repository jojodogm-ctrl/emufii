#pragma once

#include <condition_variable>
#include <deque>
#include <future>
#include <mutex>
#include <utility>

namespace emufii_dolphin {

// One runtime worker executes queued calls in submission order. A busy caller
// cannot repeatedly reacquire a call mutex ahead of an already waiting mixer.
class SerialJobs {
 public:
  template <class F> std::future<void> submit(F&& work) {
    std::packaged_task<void()> job(std::forward<F>(work));
    auto complete = job.get_future();
    {
      std::lock_guard lock(mutex_);
      if (stopping_) return {};
      jobs_.push_back(std::move(job));
    }
    changed_.notify_one();
    return complete;
  }

  bool dispatch() {
    std::packaged_task<void()> job;
    {
      std::unique_lock lock(mutex_);
      changed_.wait(lock, [this] { return stopping_ || !jobs_.empty(); });
      if (jobs_.empty()) return false;
      job = std::move(jobs_.front());
      jobs_.pop_front();
    }
    job();
    return true;
  }

  void stop() {
    {
      std::lock_guard lock(mutex_);
      stopping_ = true;
    }
    changed_.notify_all();
  }

 private:
  std::mutex mutex_;
  std::condition_variable changed_;
  std::deque<std::packaged_task<void()>> jobs_;
  bool stopping_ = false;
};

}  // namespace emufii_dolphin
