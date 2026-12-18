#pragma once

#include <cmath>
#include <cstdint>
#include <vector>

namespace gamemusic {

// BS.1770 integrated loudness of stereo PCM, the measure the app's jingles are levelled with.
class LoudnessMeter {
public:
  explicit LoudnessMeter(int rate) : sliceFrames_(rate / 10) {
    const double pi = 3.14159265358979323846;
    {
      const double k = std::tan(pi * 1681.97445 / rate), damping = k / 0.70717524, k2 = k * k;
      const double scale = 1.0 + damping + k2, high = std::pow(10.0, 3.99984385 / 20.0), middle = std::pow(high, 0.49966677);
      shelf_ = {(high + middle * damping + k2) / scale, 2 * (k2 - high) / scale, (high - middle * damping + k2) / scale,
                2 * (k2 - 1) / scale, (1 - damping + k2) / scale};
    }
    {
      const double k = std::tan(pi * 38.13547 / rate), damping = k / 0.50032704, k2 = k * k;
      const double scale = 1.0 + damping + k2;
      pass_ = {1.0, -2.0, 1.0, 2 * (k2 - 1) / scale, (1 - damping + k2) / scale};
    }
  }

  void add(const int16_t* stereo, int frames) {
    for (int i = 0; i < frames; ++i) {
      for (int ch = 0; ch < 2; ++ch) {
        const double x = stereo[i * 2 + ch] / 32768.0;
        peak_ = std::max(peak_, std::fabs(x));
        const double y = filter(pass_, state_[ch][1], filter(shelf_, state_[ch][0], x));
        slice_ += y * y;
      }
      if (++inSlice_ < sliceFrames_) continue;
      recent_[slices_ % 4] = slice_;
      ++slices_;
      if (slices_ >= 4) blocks_.push_back((recent_[0] + recent_[1] + recent_[2] + recent_[3]) / (4.0 * sliceFrames_));
      slice_ = 0;
      inSlice_ = 0;
    }
  }

  double peak() const { return peak_; }

  // Gated loudness in LUFS, or NAN when nothing rose above the -70 LUFS gate.
  double lufs() const {
    const double gate = std::pow(10.0, (-70.0 + 0.691) / 10.0);
    double sum = 0;
    int count = 0;
    for (double e : blocks_) {
      if (e >= gate) sum += e, ++count;
    }
    if (count == 0) return NAN;
    const double relative = sum / count * 0.1;
    sum = 0;
    count = 0;
    for (double e : blocks_) {
      if (e >= gate && e >= relative) sum += e, ++count;
    }
    return count ? -0.691 + 10.0 * std::log10(sum / count) : NAN;
  }

private:
  struct Coefficients {
    double b0, b1, b2, a1, a2;
  };
  static double filter(const Coefficients& c, double* z, double x) {
    const double y = c.b0 * x + z[0];
    z[0] = c.b1 * x - c.a1 * y + z[1];
    z[1] = c.b2 * x - c.a2 * y;
    return y;
  }

  Coefficients shelf_{}, pass_{};
  double state_[2][2][2] = {};
  int sliceFrames_;
  int inSlice_ = 0;
  int64_t slices_ = 0;
  double slice_ = 0, recent_[4] = {};
  double peak_ = 0;
  std::vector<double> blocks_;
};

} // namespace gamemusic
