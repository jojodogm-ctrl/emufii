#include "retro_frame_generation.h"

#include <algorithm>
#include <cstdlib>

namespace {
using namespace std::chrono_literals;
using Frame = RetroVideo::Frame;

constexpr int kTile = 8;
constexpr int kPairsToLock = 3;

bool supported(const Frame& frame) {
  return frame.captured != RetroVideo::Clock::time_point{} && frame.format == 1 && frame.width > 0 && frame.width <= 640 && frame.height > 0 &&
         frame.height <= 480 && frame.pitch == frame.width * 4 &&
         frame.pixels.size() == size_t(frame.pitch) * frame.height;
}

int luminance(const uint8_t* pixel) {
  return pixel[0] + 2 * pixel[1] + pixel[2];
}

void reduce(const Frame& frame, int width, int height, int scale, std::vector<uint8_t>& luma) {
  luma.resize(size_t(width) * height);
  for (int y = 0; y < height; ++y) {
    const int first = scale * y;
    const int last = std::min(first + scale / 2, frame.height - 1);
    const auto* top = frame.pixels.data() + size_t(first) * frame.pitch;
    const auto* bottom = frame.pixels.data() + size_t(last) * frame.pitch;
    for (int x = 0; x < width; ++x) {
      const int left = 4 * scale * x;
      const int right = std::min(left + 2 * scale, 4 * (frame.width - 1));
      luma[y * width + x] = (luminance(top + left) + luminance(top + right) +
                             luminance(bottom + left) + luminance(bottom + right)) >> 4;
    }
  }
}

uint32_t averagePixel(const uint8_t* older, const uint8_t* newer) {
  uint32_t a, b;
  std::memcpy(&a, older, sizeof(a));
  std::memcpy(&b, newer, sizeof(b));
  return 0xff000000u | ((a & b) + (((a ^ b) & 0x00fefefeu) >> 1));
}
}  // namespace

void RetroFrameGeneration::present(Frame& frame) {
  const auto gap = frame.captured - lastCapture_;
  const bool continuous = frame.tick == lastTick_ + 1 && gap >= 5ms && gap <= 30ms &&
                          frame.surface == source_.surface && frame.width == source_.width &&
                          frame.height == source_.height && frame.pitch == source_.pitch;
  lastTick_ = frame.tick;
  lastCapture_ = frame.captured;
  const bool eligible = supported(frame);
  if (!eligible || !continuous || source_.pixels.empty()) {
    matchedPairs_ = 0;
    pending_ = false;
    display_(frame);
    if (eligible) std::swap(source_, frame);
    else source_.pixels.clear();
    return;
  }

  if (std::memcmp(frame.pixels.data(), source_.pixels.data(), frame.pixels.size()) == 0) {
    display_(pending_ && Clock::now() < frame.captured + 12ms ? intermediate_ : frame);
    pending_ = false;
    if (frame.tick - source_.tick > 1) matchedPairs_ = 0;
    return;
  }

  const auto interval = frame.captured - source_.captured;
  if (frame.tick - source_.tick == 2 && interval >= 23ms && interval <= 45ms)
    matchedPairs_ = std::min(matchedPairs_ + 1, kPairsToLock);
  else matchedPairs_ = 0;

  pending_ = false;
  const auto deadline = frame.captured + 12ms;
  if (matchedPairs_ == kPairsToLock && Clock::now() < deadline) {
    // The following repeated tick is where the midpoint belongs, one source frame behind.
    display_(source_);
    pending_ = interpolate(frame, deadline);
    if (!pending_) matchedPairs_ = 0;
  } else {
    display_(frame);
  }
  std::swap(source_, frame);
}

bool RetroFrameGeneration::interpolate(const Frame& newer, Clock::time_point deadline) {
  const int scale = newer.width > 480 || newer.height > 360 ? 4 : 2;
  const int width = (newer.width + scale - 1) / scale;
  const int height = (newer.height + scale - 1) / scale;
  const int columns = (width + kTile - 1) / kTile;
  const int rows = (height + kTile - 1) / kTile;
  reduce(source_, width, height, scale, olderLuma_);
  reduce(newer, width, height, scale, newerLuma_);
  motion_.resize(size_t(columns) * rows);
  int unreliable = 0, moving = 0;

  for (int row = 0; row < rows; ++row) {
    if (Clock::now() >= deadline) return false;
    for (int col = 0; col < columns; ++col) {
      const int left = col * kTile, top = row * kTile;
      const int right = std::min(left + kTile, width), bottom = std::min(top + kTile, height);
      const int samples = ((right - left + 1) / 2) * ((bottom - top + 1) / 2);
      const int maxX = std::min(left, width - right);
      const int maxY = std::min(top, height - bottom);
      const auto cost = [&](int dx, int dy) {
        int error = 0;
        for (int y = top; y < bottom; y += 2) {
          const auto* a = olderLuma_.data() + (y - dy) * width + left - dx;
          const auto* b = newerLuma_.data() + (y + dy) * width + left + dx;
          for (int x = 0; x < right - left; x += 2) error += std::abs(int(a[x]) - int(b[x]));
        }
        return error;
      };

      Motion best;
      int residual = cost(0, 0), bestScore = residual;
      if (residual > 2 * samples) {
        for (int step : {4, 2, 1}) {
          const int centerX = best.x, centerY = best.y;
          for (int dy = centerY - step; dy <= centerY + step; dy += step) {
            for (int dx = centerX - step; dx <= centerX + step; dx += step) {
              if ((dx == centerX && dy == centerY) || std::abs(dx) > maxX || std::abs(dy) > maxY) continue;
              const int error = cost(dx, dy);
              const int score = error + 2 * (std::abs(dx) + std::abs(dy));
              if (score >= bestScore) continue;
              bestScore = score;
              residual = error;
              best.x = dx;
              best.y = dy;
            }
          }
        }
      }
      best.reliable = residual <= 15 * samples;
      unreliable += !best.reliable;
      moving += best.reliable && (best.x != 0 || best.y != 0);
      motion_[row * columns + col] = best;
    }
  }
  if (moving == 0 || unreliable * 3 > rows * columns) return false;

  const int tileSize = kTile * scale;
  intermediate_.width = newer.width;
  intermediate_.height = newer.height;
  intermediate_.pitch = newer.pitch;
  intermediate_.format = newer.format;
  intermediate_.surface = newer.surface;
  intermediate_.pixels.resize(newer.pixels.size());
  for (int row = 0; row < rows; ++row) {
    if (Clock::now() >= deadline) return false;
    const int top = row * tileSize;
    const int bottom = std::min(top + tileSize, newer.height);
    for (int col = 0; col < columns; ++col) {
      const int left = col * tileSize;
      const int right = std::min(left + tileSize, newer.width);
      const Motion& shift = motion_[row * columns + col];
      for (int y = top; y < bottom; ++y) {
        const int offset = y * newer.pitch + left * 4;
        auto* out = intermediate_.pixels.data() + offset;
        const auto* b = newer.pixels.data() + offset;
        if (!shift.reliable) {
          std::memcpy(out, b, (right - left) * 4);
          continue;
        }
        const int delta = scale * (shift.y * newer.pitch + 4 * shift.x);
        const auto* a = source_.pixels.data() + offset - delta;
        b += delta;
        for (int x = left; x < right; ++x) {
          const uint32_t pixel = averagePixel(a, b);
          std::memcpy(out, &pixel, sizeof(pixel));
          a += 4;
          b += 4;
          out += 4;
        }
      }
    }
  }
  return Clock::now() < deadline;
}
