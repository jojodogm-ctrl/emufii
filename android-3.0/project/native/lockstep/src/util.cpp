#include "lockstep/util.h"

#include <array>
#include <cstring>

#if LOCKSTEP_HAVE_ZSTD
#include <zstd.h>
#endif

namespace lockstep {

uint64_t fnv1a64(const uint8_t* data, size_t len, uint64_t h) {
  for (size_t i = 0; i < len; i++) {
    h ^= data[i];
    h *= 0x100000001b3ull;
  }
  return h;
}

uint32_t crc32(const uint8_t* data, size_t len, uint32_t crc) {
  static const std::array<uint32_t, 256> table = [] {
    std::array<uint32_t, 256> t{};
    for (uint32_t i = 0; i < 256; i++) {
      uint32_t c = i;
      for (int k = 0; k < 8; k++) c = (c & 1) ? 0xEDB88320u ^ (c >> 1) : c >> 1;
      t[i] = c;
    }
    return t;
  }();
  crc = ~crc;
  for (size_t i = 0; i < len; i++) crc = table[(crc ^ data[i]) & 0xFF] ^ (crc >> 8);
  return ~crc;
}

uint32_t romIdentityCrc(const std::string& system, const std::vector<uint8_t>& rom) {
  size_t skip = 0;
  if (system == "nes" && rom.size() >= 16 && memcmp(rom.data(), "NES\x1A", 4) == 0) {
    skip = 16;
    if (rom[6] & 0x04) skip += 512;
  }
  if (skip > rom.size()) skip = rom.size();
  return crc32(rom.data() + skip, rom.size() - skip);
}

static void putU32(std::vector<uint8_t>& v, uint32_t x) {
  for (int i = 0; i < 4; i++) v.push_back(uint8_t(x >> (8 * i)));
}

static uint32_t getU32(const uint8_t* p) {
  return uint32_t(p[0]) | uint32_t(p[1]) << 8 | uint32_t(p[2]) << 16 | uint32_t(p[3]) << 24;
}

/** Zero runs as [0x00][len u16], literals as [len 1..255][bytes]. */
static void zeroRunEncode(const uint8_t* d, size_t n, std::vector<uint8_t>& out) {
  size_t i = 0;
  while (i < n) {
    if (d[i] == 0) {
      size_t j = i;
      while (j < n && d[j] == 0 && j - i < 65535) j++;
      size_t run = j - i;
      out.push_back(0);
      out.push_back(uint8_t(run));
      out.push_back(uint8_t(run >> 8));
      i = j;
    } else {
      size_t j = i;
      while (j < n && j - i < 255 && !(d[j] == 0 && j + 1 < n && d[j + 1] == 0)) j++;
      out.push_back(uint8_t(j - i));
      out.insert(out.end(), d + i, d + j);
      i = j;
    }
  }
}

static bool zeroRunDecode(const uint8_t* d, size_t n, size_t rawLen, std::vector<uint8_t>& out) {
  out.clear();
  out.reserve(rawLen);
  size_t i = 0;
  while (i < n) {
    uint8_t c = d[i++];
    if (c == 0) {
      if (i + 2 > n) return false;
      size_t run = size_t(d[i]) | size_t(d[i + 1]) << 8;
      i += 2;
      out.insert(out.end(), run, 0);
    } else {
      if (i + c > n) return false;
      out.insert(out.end(), d + i, d + i + c);
      i += c;
    }
    if (out.size() > rawLen) return false;
  }
  return out.size() == rawLen;
}

bool zstdAvailable() { return LOCKSTEP_HAVE_ZSTD != 0; }

std::vector<uint8_t> compress(const uint8_t* data, size_t len) {
  std::vector<uint8_t> out;
#if LOCKSTEP_HAVE_ZSTD
  out.push_back(kCodecZstd);
  putU32(out, uint32_t(len));
  size_t bound = ZSTD_compressBound(len);
  size_t base = out.size();
  out.resize(base + bound);
  size_t got = ZSTD_compress(out.data() + base, bound, data, len, 3);
  if (!ZSTD_isError(got)) {
    out.resize(base + got);
    return out;
  }
  out.clear();
#endif
  out.push_back(kCodecZeroRun);
  putU32(out, uint32_t(len));
  zeroRunEncode(data, len, out);
  return out;
}

bool decompress(const uint8_t* data, size_t len, std::vector<uint8_t>* out) {
  if (len < 5) return false;
  uint8_t codec = data[0];
  uint32_t rawLen = getU32(data + 1);
  const uint8_t* p = data + 5;
  size_t n = len - 5;
  switch (codec) {
    case kCodecRaw:
      if (n != rawLen) return false;
      out->assign(p, p + n);
      return true;
    case kCodecZeroRun:
      return zeroRunDecode(p, n, rawLen, *out);
    case kCodecZstd:
#if LOCKSTEP_HAVE_ZSTD
    {
      out->resize(rawLen);
      size_t got = ZSTD_decompress(out->data(), rawLen, p, n);
      return !ZSTD_isError(got) && got == rawLen;
    }
#else
      return false;
#endif
  }
  return false;
}

}  // namespace lockstep
