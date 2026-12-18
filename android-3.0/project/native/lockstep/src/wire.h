#pragma once

#include <cstddef>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

namespace lockstep {

// Explicit little-endian on the wire: x86 and arm64 peers must read the same bytes, padding included.
enum Tag : uint8_t {
  kHello = 'H',
  kReject = 'X',
  kPing = 'Q',
  kPong = 'q',
  kGo = 'G',
  kWindow = 'W',
  kCrc = 'C',
  kChecked = 'K',
  kPause = 'P',
  kChunk = 'S',
  kNack = 'N',
  kLoaded = 'L',
  kJoin = 'J',
  kDone = 'D',
  kLeave = 'B',
};

inline bool commandTag(uint8_t tag) {
  return tag == kHello || tag == kReject || tag == kPing || tag == kPong || tag == kGo ||
         tag == kWindow || tag == kCrc || tag == kChecked || tag == kDone || tag == kLeave;
}

constexpr size_t kHeaderSize = 12;  // session u32, tag u8, seat u8, aux u16, frame u32
constexpr uint8_t kSlackMarker = 'T';
constexpr uint8_t kDelayVote = 'V';

enum XferKind : uint8_t { kXferSaveRam = 1, kXferState = 2 };

struct Writer {
  std::vector<uint8_t> b;
  void u8(uint8_t v) { b.push_back(v); }
  void u16(uint16_t v) {
    for (int i = 0; i < 2; i++) b.push_back(uint8_t(v >> (8 * i)));
  }
  void u32(uint32_t v) {
    for (int i = 0; i < 4; i++) b.push_back(uint8_t(v >> (8 * i)));
  }
  void u64(uint64_t v) {
    for (int i = 0; i < 8; i++) b.push_back(uint8_t(v >> (8 * i)));
  }
  void bytes(const uint8_t* p, size_t n) { b.insert(b.end(), p, p + n); }
  void str(const std::string& s) {
    size_t n = s.size() > 255 ? 255 : s.size();
    u8(uint8_t(n));
    bytes(reinterpret_cast<const uint8_t*>(s.data()), n);
  }
};

struct Reader {
  const uint8_t* p;
  size_t n;
  size_t i = 0;
  bool ok = true;
  Reader(const uint8_t* data, size_t len) : p(data), n(len) {}
  bool need(size_t k) {
    if (i + k > n) ok = false;
    return ok;
  }
  uint8_t u8() { return need(1) ? p[i++] : 0; }
  uint16_t u16() {
    if (!need(2)) return 0;
    uint16_t v = uint16_t(p[i] | p[i + 1] << 8);
    i += 2;
    return v;
  }
  uint32_t u32() {
    if (!need(4)) return 0;
    uint32_t v = uint32_t(p[i]) | uint32_t(p[i + 1]) << 8 | uint32_t(p[i + 2]) << 16 |
                 uint32_t(p[i + 3]) << 24;
    i += 4;
    return v;
  }
  uint64_t u64() {
    uint64_t lo = u32();
    uint64_t hi = u32();
    return lo | hi << 32;
  }
  const uint8_t* bytes(size_t k) {
    if (!need(k)) return nullptr;
    const uint8_t* r = p + i;
    i += k;
    return r;
  }
  std::string str() {
    uint8_t k = u8();
    const uint8_t* s = bytes(k);
    return s ? std::string(reinterpret_cast<const char*>(s), k) : std::string();
  }
  size_t left() const { return ok ? n - i : 0; }
};

}  // namespace lockstep
