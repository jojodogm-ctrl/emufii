#include "at3.h"

#include <algorithm>
#include <cmath>
#include <cstdarg>
#include <cstdlib>
#include <cstring>
#include <mutex>

#include "at3_decoders.h"

// The standalone decoder's platform hooks, without the PSP emulator around it.
void av_log(int, const char*, ...) {}
void* av_malloc(size_t size) {
  void* ptr = nullptr;
#ifdef _WIN32
  ptr = _aligned_malloc(size == 0 ? 1 : size, 32);
#else
  if (posix_memalign(&ptr, 32, size == 0 ? 1 : size) != 0) ptr = nullptr;
#endif
  return ptr;
}
void* av_mallocz(size_t size) {
  void* ptr = av_malloc(size);
  if (ptr) std::memset(ptr, 0, size);
  return ptr;
}
void av_free(void* ptr) {
#ifdef _WIN32
  _aligned_free(ptr);
#else
  std::free(ptr);
#endif
}
void av_freep(void* address) {
  void* ptr;
  std::memcpy(&ptr, address, sizeof ptr);
  av_free(ptr);
  ptr = nullptr;
  std::memcpy(address, &ptr, sizeof ptr);
}

namespace gamemusic {

namespace {

// The decoder builds process-wide FFT and VLC tables lazily.
std::mutex codecMutex;

} // namespace

bool at3Info(Source& file, At3Info& out) {
  uint8_t head[12];
  if (file.size() < 64 || !file.read(0, head, 12) || std::memcmp(head, "RIFF", 4) || std::memcmp(head + 8, "WAVE", 4)) return false;
  const int64_t end = std::min<int64_t>(file.size(), 8 + int64_t(le32(head + 4)));
  bool format = false;
  for (int64_t pos = 12; pos + 8 <= end;) {
    uint8_t chunk[8];
    if (!file.read(pos, chunk, 8)) return false;
    const int64_t length = le32(chunk + 4);
    pos += 8;
    if (length < 0 || pos + length > end) return false;
    if (!std::memcmp(chunk, "fmt ", 4) && length >= 32 && length <= 64) {
      uint8_t fmt[64];
      if (!file.read(pos, fmt, size_t(length))) return false;
      const uint16_t tag = le16(fmt);
      static const uint8_t plusGuid[16] = {0xbf, 0xaa, 0x23, 0xe9, 0x58, 0xcb, 0x71, 0x44,
                                           0xa1, 0x19, 0xff, 0xfa, 0x01, 0xe4, 0xce, 0x62};
      out.plus = tag == 0xFFFE && length >= 40 && !std::memcmp(fmt + 24, plusGuid, 16);
      if (!out.plus && !(tag == 0x0270 && le16(fmt + 16) == 14)) return false;
      out.channels = le16(fmt + 2);
      out.rate = int(le32(fmt + 4));
      out.block = le16(fmt + 12);
      std::memcpy(out.extra, fmt + 18, 14);
      format = out.channels >= 1 && out.channels <= 2 && out.block > 0 && out.block <= 8192 && out.rate > 0;
    } else if (!std::memcmp(chunk, "fact", 4) && length >= 4) {
      uint8_t fact[8] = {};
      file.read(pos, fact, size_t(std::min<int64_t>(length, 8)));
      out.samples = le32(fact);
      if (length >= 8) out.delay = int(le32(fact + 4));
    } else if (!std::memcmp(chunk, "smpl", 4) && length >= 60) {
      uint8_t smpl[60];
      if (file.read(pos, smpl, 60) && le32(smpl + 28) > 0) {
        out.loopStart = le32(smpl + 44);
        out.loopEnd = le32(smpl + 48);
      }
    } else if (!std::memcmp(chunk, "data", 4)) {
      out.data = pos;
      out.dataSize = length;
    }
    pos += length + (length & 1);
  }
  if (!format || out.dataSize < out.block) return false;
  const int64_t frames = out.dataSize / out.block * (out.plus ? 2048 : 1024) - out.skip();
  if (out.samples <= 0 || out.samples > frames) out.samples = frames;
  if (out.loopEnd >= out.samples || out.loopEnd <= out.loopStart) out.loopStart = out.loopEnd = -1;
  return out.samples > 0;
}

struct At3Player::State {
  std::shared_ptr<Source> file;
  At3Info info;
  ATRAC3Context* at3 = nullptr;
  ATRAC3PContext* plus = nullptr;
  std::vector<uint8_t> packet;
  float decoded[2][2048] = {};
  int available = 0, read = 0;
  int64_t block = 0, songPosition = 0, produced = 0;
  int discard = 0;
  int64_t stopAt = -1, fadeFrom = -1, fadeSamples = 0;
  bool ok = false;

  int perBlock() const { return info.plus ? 2048 : 1024; }

  // Positions the decoder so the next sample out is song sample `sample`: one block earlier primes the overlap.
  void seek(int64_t sample) {
    const int64_t target = sample + info.skip();
    const int64_t wanted = target / perBlock();
    block = std::max<int64_t>(0, wanted - 1);
    discard = int(target - block * perBlock());
    available = read = 0;
    songPosition = sample;
    std::lock_guard<std::mutex> lock(codecMutex);
    if (at3) atrac3_flush_buffers(at3);
    if (plus) atrac3p_flush_buffers(plus);
  }

  bool decodeBlock() {
    if ((block + 1) * info.block > info.dataSize) return false;
    if (!file->read(info.data + block * info.block, packet.data(), size_t(info.block))) return false;
    ++block;
    float* planes[2] = {decoded[0], decoded[1]};
    int count = 0;
    std::lock_guard<std::mutex> lock(codecMutex);
    const int used = plus ? atrac3p_decode_frame(plus, planes, &count, packet.data(), info.block)
                          : atrac3_decode_frame(at3, planes, &count, packet.data(), info.block);
    if (used < 0) count = perBlock(), std::memset(decoded, 0, sizeof decoded);
    available = count;
    read = 0;
    return true;
  }
};

At3Player::At3Player(std::shared_ptr<Source> file, const At3Info& info, int loops, double fadeSeconds)
    : state_(std::make_unique<State>()) {
  State& s = *state_;
  s.file = std::move(file);
  s.info = info;
  s.packet.assign(size_t(info.block) + 32, 0);
  int block = info.block;
  {
    std::lock_guard<std::mutex> lock(codecMutex);
    if (info.plus) s.plus = atrac3p_alloc(info.channels, &block);
    else s.at3 = atrac3_alloc(info.channels, &block, info.extra, 14);
  }
  s.ok = (s.plus || s.at3) && block == info.block;
  if (!s.ok) return;
  s.seek(0);
  if (info.loopEnd > info.loopStart && info.loopStart >= 0 && loops > 0) {
    s.fadeSamples = int64_t(fadeSeconds * info.rate);
    s.fadeFrom = info.loopEnd + (info.loopEnd - info.loopStart) * (loops - 1);
    s.stopAt = s.fadeFrom + s.fadeSamples;
  } else {
    s.stopAt = info.samples;
  }
}

At3Player::~At3Player() {
  std::lock_guard<std::mutex> lock(codecMutex);
  if (state_->at3) atrac3_free(state_->at3);
  if (state_->plus) atrac3p_free(state_->plus);
}

bool At3Player::ok() const { return state_->ok; }

int64_t At3Player::position() const { return state_->produced; }

void At3Player::seek(int64_t sample) {
  State& s = *state_;
  s.produced = std::clamp<int64_t>(sample, 0, s.stopAt);
  int64_t at = s.produced;
  if (s.info.loopStart >= 0 && s.info.loopEnd > s.info.loopStart && at >= s.info.loopEnd) {
    at = s.info.loopStart + (at - s.info.loopEnd) % (s.info.loopEnd - s.info.loopStart);
  }
  s.seek(at);
}

int At3Player::render(int16_t* stereo, int frames) {
  State& s = *state_;
  if (!s.ok) return 0;
  const bool loops = s.info.loopEnd > s.info.loopStart && s.info.loopStart >= 0;
  int written = 0;
  while (written < frames && (s.stopAt < 0 || s.produced < s.stopAt)) {
    if (loops && s.songPosition >= s.info.loopEnd) s.seek(s.info.loopStart);
    if (!loops && s.songPosition >= s.info.samples) break;
    if (s.read >= s.available) {
      if (!s.decodeBlock()) break;
      const int drop = std::min(s.discard, s.available);
      s.read = drop;
      s.discard -= drop;
      continue;
    }
    double gain = 1.0;
    if (s.fadeFrom >= 0 && s.produced > s.fadeFrom && s.fadeSamples > 0) {
      gain = std::max(0.0, 1.0 - double(s.produced - s.fadeFrom) / double(s.fadeSamples));
    }
    for (int ch = 0; ch < 2; ++ch) {
      const float sample = s.decoded[s.info.channels > 1 ? ch : 0][s.read];
      const float scaled = std::isfinite(sample) ? std::clamp(sample, -1.f, 1.f) * 32767.f * float(gain) : 0.f;
      stereo[written * 2 + ch] = int16_t(std::lrint(scaled));
    }
    ++s.read;
    ++s.songPosition;
    ++s.produced;
    ++written;
  }
  return written;
}

} // namespace gamemusic
