#include "aes.h"

#include <cstring>

namespace gamemusic {

namespace {

uint8_t sbox[256], inverse[256];

uint8_t xtime(uint8_t x) { return uint8_t((x << 1) ^ ((x & 0x80) ? 0x1B : 0)); }

uint8_t multiply(uint8_t a, uint8_t b) {
  uint8_t r = 0;
  while (b) {
    if (b & 1) r ^= a;
    a = xtime(a);
    b >>= 1;
  }
  return r;
}

struct Tables {
  Tables() {
    uint8_t p = 1, q = 1;
    do {
      p = p ^ uint8_t(p << 1) ^ ((p & 0x80) ? 0x1B : 0);
      q ^= q << 1;
      q ^= q << 2;
      q ^= q << 4;
      if (q & 0x80) q ^= 0x09;
      const uint8_t x = q ^ uint8_t(q << 1 | q >> 7) ^ uint8_t(q << 2 | q >> 6) ^ uint8_t(q << 3 | q >> 5) ^
                        uint8_t(q << 4 | q >> 4);
      sbox[p] = x ^ 0x63;
    } while (p != 1);
    sbox[0] = 0x63;
    for (int i = 0; i < 256; ++i) inverse[sbox[i]] = uint8_t(i);
  }
};

const Tables tables;

void addRoundKey(uint8_t* s, const uint8_t* k) {
  for (int i = 0; i < 16; ++i) s[i] ^= k[i];
}

} // namespace

Aes128::Aes128(const uint8_t key[16]) {
  std::memcpy(round_[0], key, 16);
  uint8_t rcon = 1;
  for (int r = 1; r <= 10; ++r) {
    const uint8_t* prev = round_[r - 1];
    uint8_t* next = round_[r];
    uint8_t t[4] = {sbox[prev[13]], sbox[prev[14]], sbox[prev[15]], sbox[prev[12]]};
    t[0] ^= rcon;
    rcon = xtime(rcon);
    for (int i = 0; i < 4; ++i) next[i] = prev[i] ^ t[i];
    for (int i = 4; i < 16; ++i) next[i] = prev[i] ^ next[i - 4];
  }
}

void Aes128::encrypt(const uint8_t in[16], uint8_t out[16]) const {
  uint8_t s[16];
  std::memcpy(s, in, 16);
  addRoundKey(s, round_[0]);
  for (int r = 1; r <= 10; ++r) {
    for (auto& b : s) b = sbox[b];
    uint8_t t[16];
    for (int c = 0; c < 4; ++c) {
      for (int row = 0; row < 4; ++row) t[c * 4 + row] = s[((c + row) % 4) * 4 + row];
    }
    if (r < 10) {
      for (int c = 0; c < 4; ++c) {
        uint8_t* col = t + c * 4;
        const uint8_t a0 = col[0], a1 = col[1], a2 = col[2], a3 = col[3];
        col[0] = uint8_t(xtime(a0) ^ xtime(a1) ^ a1 ^ a2 ^ a3);
        col[1] = uint8_t(a0 ^ xtime(a1) ^ xtime(a2) ^ a2 ^ a3);
        col[2] = uint8_t(a0 ^ a1 ^ xtime(a2) ^ xtime(a3) ^ a3);
        col[3] = uint8_t(xtime(a0) ^ a0 ^ a1 ^ a2 ^ xtime(a3));
      }
    }
    std::memcpy(s, t, 16);
    addRoundKey(s, round_[r]);
  }
  std::memcpy(out, s, 16);
}

void Aes128::decrypt(const uint8_t in[16], uint8_t out[16]) const {
  uint8_t s[16];
  std::memcpy(s, in, 16);
  addRoundKey(s, round_[10]);
  for (int r = 9; r >= 0; --r) {
    uint8_t t[16];
    for (int c = 0; c < 4; ++c) {
      for (int row = 0; row < 4; ++row) t[((c + row) % 4) * 4 + row] = s[c * 4 + row];
    }
    for (auto& b : t) b = inverse[b];
    addRoundKey(t, round_[r]);
    if (r > 0) {
      for (int c = 0; c < 4; ++c) {
        uint8_t* col = t + c * 4;
        const uint8_t a0 = col[0], a1 = col[1], a2 = col[2], a3 = col[3];
        col[0] = multiply(a0, 14) ^ multiply(a1, 11) ^ multiply(a2, 13) ^ multiply(a3, 9);
        col[1] = multiply(a0, 9) ^ multiply(a1, 14) ^ multiply(a2, 11) ^ multiply(a3, 13);
        col[2] = multiply(a0, 13) ^ multiply(a1, 9) ^ multiply(a2, 14) ^ multiply(a3, 11);
        col[3] = multiply(a0, 11) ^ multiply(a1, 13) ^ multiply(a2, 9) ^ multiply(a3, 14);
      }
    }
    std::memcpy(s, t, 16);
  }
  std::memcpy(out, s, 16);
}

void Aes128::decryptCbc(const uint8_t iv[16], uint8_t* data, size_t length) const {
  uint8_t chain[16], next[16];
  std::memcpy(chain, iv, 16);
  for (size_t at = 0; at + 16 <= length; at += 16) {
    std::memcpy(next, data + at, 16);
    decrypt(data + at, data + at);
    for (int i = 0; i < 16; ++i) data[at + i] ^= chain[i];
    std::memcpy(chain, next, 16);
  }
}

void Aes128::cryptCtr(const uint8_t ctr[16], uint8_t* data, size_t length) const {
  uint8_t counter[16], stream[16];
  std::memcpy(counter, ctr, 16);
  for (size_t at = 0; at < length; at += 16) {
    encrypt(counter, stream);
    for (size_t i = 0; i < 16 && at + i < length; ++i) data[at + i] ^= stream[i];
    for (int i = 15; i >= 0 && ++counter[i] == 0; --i) {
    }
  }
}

void decryptXts(const Aes128& data, const Aes128& tweak, uint64_t firstSector, size_t sectorSize, uint8_t* buffer,
                size_t length) {
  for (size_t at = 0; at + sectorSize <= length; at += sectorSize) {
    uint8_t t[16] = {};
    uint64_t sector = firstSector + at / sectorSize;
    for (int i = 15; i >= 8; --i, sector >>= 8) t[i] = uint8_t(sector);
    tweak.encrypt(t, t);
    for (size_t block = 0; block < sectorSize; block += 16) {
      uint8_t* p = buffer + at + block;
      for (int i = 0; i < 16; ++i) p[i] ^= t[i];
      data.decrypt(p, p);
      for (int i = 0; i < 16; ++i) p[i] ^= t[i];
      uint8_t carry = 0;
      for (int i = 0; i < 16; ++i) {
        const uint8_t next = t[i] >> 7;
        t[i] = uint8_t(t[i] << 1 | carry);
        carry = next;
      }
      if (carry) t[0] ^= 0x87;
    }
  }
}

} // namespace gamemusic
