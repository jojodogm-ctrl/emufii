#include <cstring>
#include <mutex>

#include "internal.h"
#include "sha256.h"

namespace gamemusic {

namespace {

// SHA-256 of the Wii common key: the key comes from the player's console, this code holds its hash alone.
const uint8_t kCommonKeySha256[32] = {0xde, 0x38, 0xae, 0xab, 0x4f, 0xe0, 0xc3, 0x6d, 0x82, 0x8a, 0x47,
                                      0xe6, 0xfd, 0x31, 0x51, 0x00, 0xe7, 0xce, 0x23, 0x4d, 0x3b, 0x00,
                                      0xaa, 0x25, 0xe6, 0xad, 0x6f, 0x5f, 0xf2, 0x82, 0x4a, 0xf8};

// The console's OTP holds the common key at 0x14, a Wii U's in its Wii bank too; BootMii's keys.bin stores the
// OTP at 0x100, after its text header.
constexpr size_t kOtpCommonKey = 0x14;
constexpr size_t kKeysBinOtp = 0x100;

std::mutex keyMutex;
uint8_t commonKey[16];
bool commonKeySet = false;

} // namespace

static int validatedOffset(const uint8_t* data, size_t size, const uint8_t expected[32]) {
  if (!data) return -1;
  for (size_t offset : {kKeysBinOtp + kOtpCommonKey, kOtpCommonKey, size_t(0)}) {
    // Sixteen bytes are the key alone, as the app keeps it.
    if (offset == 0 ? size != 16 : size < offset + 16) continue;
    uint8_t digest[32];
    sha256(data + offset, 16, digest);
    if (std::memcmp(digest, expected, sizeof digest) != 0) continue;
    return int(offset);
  }
  return -1;
}

int validatedWiiKeyOffset(const uint8_t* data, size_t size) {
  return validatedOffset(data, size, kCommonKeySha256);
}

int setWiiKeys(const uint8_t* data, size_t size, const uint8_t expected[32]) {
  const int at = validatedOffset(data, size, expected);
  if (at < 0) return -1;
  std::lock_guard<std::mutex> lock(keyMutex);
  std::memcpy(commonKey, data + at, 16);
  commonKeySet = true;
  return at;
}

int setWiiKeys(const uint8_t* data, size_t size) { return setWiiKeys(data, size, kCommonKeySha256); }

bool wiiCommonKey(uint8_t key[16]) {
  std::lock_guard<std::mutex> lock(keyMutex);
  if (commonKeySet) std::memcpy(key, commonKey, 16);
  return commonKeySet;
}

} // namespace gamemusic
