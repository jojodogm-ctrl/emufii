#pragma once
// Pure HGSS request/MP-parameter helpers, not a profile or WM service.
// Private evidence: r47_other_hgss_abi, both seats' loaded ARM7 VRAM images.
// StartMP 06004D3C/394/5414D56A (address/length/CRC32); temporary block
// 06004E58..06004F28 inclusive. ARM9 020DFB00..020DFC6C submits 64 bytes.
// Field names here are descriptive only; offsets, widths,
// unsigned frequency bounds and signed count comparison were decoded in RAM.
// Caller owns identity/allocation checks and serialized status access. This
// implements neither service initialization nor StartMP setup/callbacks/alarms.
#include "WmSdkAbi.h"
#include <algorithm>
#include <cstddef>

namespace wmguest::hgssv4 {
using Parameters = std::array<uint8_t, 28>;
using TemporaryParameters = std::array<uint8_t, 16>;
using StartMpRequestBytes = std::array<uint8_t, 64>;

struct StartMpRequest {
    uint16_t reserved = 0; // Request +02, retained by the codec, not interpreted.
    uint32_t receive = 0, receiveSize = 0, send = 0, sendSize = 0;
    Parameters parameters{}; // +14..+2F, preserved without applying them.
    TemporaryParameters temporary{}; // +30..+3F, including reserved byte +3F.
};

// Exact little-endian wire codec, not a C++ struct overlay or a range validator.
// In particular +08/+10 are u32 arguments, even though later native status
// stores narrow their sizes. A 48-byte request cannot supply this ABI's tail.
inline std::optional<StartMpRequest> decodeStartMp(const uint8_t* bytes, size_t size) {
    if (!bytes || size != 64 || read16(bytes) != 0x0e) return std::nullopt;
    StartMpRequest r;
    r.reserved = read16(bytes + 2);
    r.receive = read32(bytes + 4); r.receiveSize = read32(bytes + 8);
    r.send = read32(bytes + 12); r.sendSize = read32(bytes + 16);
    std::copy_n(bytes + 0x14, r.parameters.size(), r.parameters.begin());
    std::copy_n(bytes + 0x30, r.temporary.size(), r.temporary.begin());
    return r;
}
inline std::optional<StartMpRequest> decodeStartMp(const StartMpRequestBytes& bytes) {
    return decodeStartMp(bytes.data(), bytes.size());
}
inline StartMpRequestBytes encodeStartMp(const StartMpRequest& r) {
    StartMpRequestBytes bytes{};
    put16(bytes.data(), 0x0e); put16(bytes.data() + 2, r.reserved);
    put32(bytes.data() + 4, r.receive); put32(bytes.data() + 8, r.receiveSize);
    put32(bytes.data() + 12, r.send); put32(bytes.data() + 16, r.sendSize);
    std::copy(r.parameters.begin(), r.parameters.end(), bytes.begin() + 0x14);
    std::copy(r.temporary.begin(), r.temporary.end(), bytes.begin() + 0x30);
    return bytes;
}

// Complete persistent worker 060085B4..060088AB plus its literal pool through
// 060088BF: length 30C, CRC32 801B679F in both captured seats. Size setters
// 06000900..06000957: length 58, CRC32 79F1E8C3. No SDK-version inference.
// API23 (06008558) passes a previous-value buffer; StartMP passes nullptr.
// The caller supplies serialized status-relative u16/u64 access, replacing
// only the worker's interrupt save/restore (06000720/06000740). This helper
// does not construct callbacks, claim requests, or grant runtime admission.
// p and previous, when supplied, must be distinct owned buffers.
template<class Read16, class Write16, class Write64>
uint16_t persistentParameters(const Parameters& p, Parameters* previous,
                              Read16 r16, Write16 w16, Write64 w64) {
    uint32_t mask = read32(p.data());
    const uint16_t state = r16(0);
    uint16_t error = 0;
    if ((state == 9 || state == 10) && (mask & 0x2c00)) {
        mask &= ~uint32_t(0x2c00); error = 3;
    }
    if (previous) {
        put32(previous->data(), 0x3fff);
        constexpr unsigned fields[] = {0x58,0x5a,0x5c,0x30,0x32,0x44,0x46,0x40,0x42,0x98};
        for (unsigned i = 0; i < 10; ++i) put16(previous->data() + 4 + 2*i, r16(fields[i]));
        constexpr unsigned modes[] = {0x92,0x94,0x9a,0x9c};
        for (unsigned i = 0; i < 4; ++i) (*previous)[24+i] = uint8_t(r16(modes[i]));
    }
    // Frequencies are independent, not clamped against one another here.
    // Only current/maximum clamp signed count; minimum does not.
    for (unsigned i = 0; i < 3; ++i) if (mask & (1u << i)) {
        const uint16_t raw = read16(p.data() + 4 + 2*i);
        const uint16_t value = raw ? raw : uint16_t(16);
        w16(0x58 + 2*i, value); w16(0x7c0 + 2*i, value);
        if (i) {
            const uint16_t count = r16(0x62);
            const int32_t signedCount = count < 0x8000 ? int32_t(count) : int32_t(count) - 0x10000;
            if (signedCount > int32_t(value)) w16(0x62, value);
        }
    }
    for (unsigned i = 0; i < 2; ++i) if (mask & (8u << i)) {
        const uint16_t raw = read16(p.data() + 10 + 2*i);
        // ARM rounds then narrows to u16, so FFFF compares as zero. Setter
        // retains the original value and its role-dependent +4/+2 suffix.
        const uint16_t rounded = uint16_t((uint32_t(raw) + 1) & ~1u);
        const uint16_t limit = i ? uint16_t(0x200) : r16(0x34);
        if (rounded > limit) error = 6;
        else {
            w16(0x30 + 2*i, raw);
            const bool child = r16(0x188) != 0;
            w16(child == (i == 0) ? 0x3a : 0x38, uint16_t(uint32_t(raw) + (i ? 2 : 4)));
        }
    }
    for (unsigned i = 0; i < 2; ++i) if (mask & (0x20u << i)) {
        const uint16_t value = read16(p.data() + 14 + 2*i);
        if (value > 10000) error = 6;
        else {
            w16(0x44 + 2*i, value);
            w64(0x48 + 8*i, (uint64_t(value) * 33514) >> 16);
        }
    }
    for (unsigned i = 0; i < 2; ++i) if (mask & (0x80u << i)) {
        const uint16_t value = read16(p.data() + 18 + 2*i);
        // 060087EC..06008810: accept <=190 OR [220,262], not >262.
        if (value <= 190 || (value >= 220 && value <= 262)) w16(0x40 + 2*i, value);
        else error = 6;
    }
    if (mask & 0x200) {
        const uint16_t value = read16(p.data() + 22);
        w16(0x98, value); w16(0x7ca, value);
    }
    if (mask & 0x400) w16(0x92, p[24]); // no write to effective +7C6
    if (mask & 0x800) w16(0x94, p[25]); // no write to effective +7C8
    if (mask & 0x1000) {
        w16(0x9a, p[26]); w16(0x7cc, r16(0x9a));
    }
    if (mask & 0x2000) w16(0x9c, p[27]);
    return error; // invalid fields override error 3; valid fields remain applied
}

// Apply only HandleMask's proven status writes, after the caller's persistent
// parameter stage. All callbacks use status-relative offsets and u16 accesses.
// False means native states 9/10 skip this block; it is not a StartMP error.
// Other states still enter here; the surrounding native handler checks them
// later. Unknown mask bits and temporary +0F are ignored, never normalized.
template<class Read16, class Write16>
bool temporaryParameters(const TemporaryParameters& p, Read16 r16, Write16 w16) {
    const uint16_t state = r16(0);
    if (state == 9 || state == 10) return false;
    const uint32_t mask = read32(p.data());
    const auto frequency = [&](uint32_t bit, unsigned input, unsigned persistent) {
        const uint16_t raw = mask & bit ? read16(p.data() + input) : r16(persistent);
        return raw ? raw : uint16_t(16);
    };
    const uint16_t maximum = frequency(4, 8, 0x5c);
    const uint16_t minimum = std::min(frequency(1, 4, 0x58), maximum);
    const uint16_t current = std::min(frequency(2, 6, 0x5a), maximum);
    w16(0x7c4, maximum); w16(0x7c0, minimum); w16(0x7c2, current);
    // LDRSH/CMP/STRHGT at 06004ED0..06004ED8: only the count is signed.
    // Explicit extension avoids implementation-defined unsigned-to-int16 casts.
    const uint16_t rawCount = r16(0x62);
    const int32_t count = rawCount < 0x8000 ? int32_t(rawCount) : int32_t(rawCount) - 0x10000;
    if (count > int32_t(maximum)) w16(0x62, maximum);
    w16(0x7ca, mask & 0x200 ? read16(p.data() + 10) : r16(0x98));
    // Selected modes are LDRB, inherited modes LDRH. Neither is bool-coerced.
    w16(0x7c6, mask & 0x400 ? uint16_t(p[12]) : r16(0x92));
    w16(0x7c8, mask & 0x800 ? uint16_t(p[13]) : r16(0x94));
    w16(0x7cc, mask & 0x1000 ? uint16_t(p[14]) : r16(0x9a));
    return true;
}
} // namespace wmguest::hgssv4
