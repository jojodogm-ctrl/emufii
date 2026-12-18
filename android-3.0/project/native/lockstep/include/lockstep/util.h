#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace lockstep {

uint64_t fnv1a64(const uint8_t* data, size_t len, uint64_t seed = 0xcbf29ce484222325ull);
uint32_t crc32(const uint8_t* data, size_t len, uint32_t crc = 0);

/** CRC32 of the ROM image without its container header: the iNES 16 bytes and any 512-byte trainer. */
uint32_t romIdentityCrc(const std::string& system, const std::vector<uint8_t>& rom);

enum Codec : uint8_t { kCodecRaw = 0, kCodecZeroRun = 1, kCodecZstd = 2 };

/** [codec u8][raw length u32][payload]; zstd when built with it, zero-run otherwise. */
std::vector<uint8_t> compress(const uint8_t* data, size_t len);
bool decompress(const uint8_t* data, size_t len, std::vector<uint8_t>* out);
bool zstdAvailable();

}  // namespace lockstep
