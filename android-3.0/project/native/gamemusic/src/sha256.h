#pragma once

#include <cstddef>
#include <cstdint>

namespace gamemusic {

void sha256(const uint8_t* data, size_t size, uint8_t digest[32]);

} // namespace gamemusic
