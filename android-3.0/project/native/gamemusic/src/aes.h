#pragma once

#include <cstddef>
#include <cstdint>

namespace gamemusic {

class Aes128 {
public:
  explicit Aes128(const uint8_t key[16]);
  void encrypt(const uint8_t in[16], uint8_t out[16]) const;
  void decrypt(const uint8_t in[16], uint8_t out[16]) const;

  void decryptCbc(const uint8_t iv[16], uint8_t* data, size_t length) const;
  // Counter mode with a 128-bit big-endian counter starting at ctr.
  void cryptCtr(const uint8_t ctr[16], uint8_t* data, size_t length) const;

private:
  uint8_t round_[11][16];
};

// Nintendo's XTS: the sector number is the tweak, big-endian, sectors of `sectorSize` bytes.
void decryptXts(const Aes128& data, const Aes128& tweak, uint64_t firstSector, size_t sectorSize, uint8_t* buffer,
                size_t length);

} // namespace gamemusic
