#pragma once

#include <algorithm>
#include <cstdint>
#include <optional>
#include <vector>
#include "WfsAbmpArenaPlan.h"

namespace melonDS::wm_sdk::abmp_bulk {

using Bytes = std::vector<std::uint8_t>;
constexpr std::uint8_t SendCode = 48, CreditCode = 49, ReceiveCode = 176, StatusCode = 177;
constexpr std::uint16_t Target = 0x0002; // the explicit two-owner guest, AID 1
constexpr unsigned ChunkBytes = 960, SendHeader = 33, ReceiveHeader = 48, StatusBytes = 26,
    CreditBytes = 21, ReceiveWindow = 32;
constexpr std::uint32_t MaxBlobBytes = 1024 * 1024, MaxTransferBytes = 2 * MaxBlobBytes;
constexpr std::uint32_t CacheBytes = download_play::wfs_bulk::cache_plan::FileBytes +
    download_play::wfs_bulk::cache_plan::TableBytes + download_play::wfs_bulk::arena_cache_plan::FileBytes;
constexpr std::uint32_t ImageBytes = 745636;
static_assert(SendHeader + ChunkBytes <= 1024 && ReceiveHeader + ChunkBytes <= 1024);
static_assert(CacheBytes <= MaxBlobBytes && ImageBytes <= MaxBlobBytes);

enum class Status : std::uint8_t { Queued, Backpressure, Refused };

struct Chunk {
    std::uint32_t id = 0, total = 0, offset = 0;
    std::uint16_t length = 0;
};
struct SendRecord {
    std::uint64_t token = 0, epoch = 0;
    std::uint16_t targets = 0;
    Chunk chunk{};
};
struct ReceiveRecord {
    std::uint64_t sourceToken = 0, sourceEpoch = 0, receiverToken = 0, receiverEpoch = 0;
    Chunk chunk{};
};
struct Receipt {
    std::uint64_t token = 0, epoch = 0;
    std::uint32_t id = 0, offset = 0;
    Status status = Status::Refused;
};
struct Credit {
    std::uint64_t token = 0, epoch = 0;
    std::uint32_t consumed = 0;
};

inline bool validChunk(const Chunk& chunk) {
    return chunk.id && chunk.total <= MaxBlobBytes && chunk.offset < chunk.total &&
        chunk.offset % ChunkBytes == 0 &&
        chunk.length == std::min<std::uint32_t>(ChunkBytes, chunk.total - chunk.offset);
}

namespace detail {
template<class T> T read(const std::uint8_t* bytes) {
    T value = 0;
    for (unsigned i = 0; i < sizeof(T); ++i)
        value |= T(bytes[i]) << (8 * i);
    return value;
}
template<class T> void write(Bytes& bytes, T value) {
    for (unsigned i = 0; i < sizeof(T); ++i)
        bytes.push_back(std::uint8_t(value >> (8 * i)));
}
inline Chunk readChunk(const std::uint8_t* bytes) {
    return {read<std::uint32_t>(bytes), read<std::uint32_t>(bytes + 4),
        read<std::uint32_t>(bytes + 8), read<std::uint16_t>(bytes + 12)};
}
inline void writeChunk(Bytes& bytes, const Chunk& chunk) {
    write(bytes, chunk.id);
    write(bytes, chunk.total);
    write(bytes, chunk.offset);
    write(bytes, chunk.length);
}
} // namespace detail

// Structural decode only. The broker checks validity, authorization and stream
// order before it can return Queued for this chunk.
inline std::optional<SendRecord> decodeSend(const Bytes& bytes) {
    if (bytes.size() < SendHeader || bytes.size() > SendHeader + ChunkBytes || bytes[0] != SendCode)
        return {};
    const auto chunk = detail::readChunk(bytes.data() + 19);
    if (bytes.size() != SendHeader + chunk.length) return {};
    return SendRecord{detail::read<std::uint64_t>(bytes.data() + 1),
        detail::read<std::uint64_t>(bytes.data() + 9), detail::read<std::uint16_t>(bytes.data() + 17), chunk};
}
inline std::optional<ReceiveRecord> decodeReceive(const Bytes& bytes) {
    if (bytes.size() < ReceiveHeader || bytes.size() > ReceiveHeader + ChunkBytes ||
        bytes[0] != ReceiveCode || bytes[1] != 0) return {};
    const auto chunk = detail::readChunk(bytes.data() + 2);
    if (bytes.size() != ReceiveHeader + chunk.length || !validChunk(chunk)) return {};
    const auto* data = bytes.data();
    ReceiveRecord record{detail::read<std::uint64_t>(data + 16), detail::read<std::uint64_t>(data + 24),
        detail::read<std::uint64_t>(data + 32), detail::read<std::uint64_t>(data + 40), chunk};
    if (!record.sourceToken || !record.sourceEpoch || !record.receiverToken || !record.receiverEpoch) return {};
    return record;
}
inline std::optional<Receipt> decodeStatus(const Bytes& bytes) {
    if (bytes.size() != StatusBytes || bytes[0] != StatusCode ||
        bytes[25] > std::uint8_t(Status::Refused)) return {};
    const auto* data = bytes.data();
    return Receipt{detail::read<std::uint64_t>(data + 1), detail::read<std::uint64_t>(data + 9),
        detail::read<std::uint32_t>(data + 17), detail::read<std::uint32_t>(data + 21), Status(bytes[25])};
}
inline std::optional<Credit> decodeCredit(const Bytes& bytes) {
    if (bytes.size() != CreditBytes || bytes[0] != CreditCode) return {};
    const auto* data = bytes.data();
    return Credit{detail::read<std::uint64_t>(data + 1), detail::read<std::uint64_t>(data + 9),
        detail::read<std::uint32_t>(data + 17)};
}

inline Bytes encodeSend(std::uint64_t token, std::uint64_t epoch, const Chunk& chunk, const std::uint8_t* data) {
    if (!token || !epoch || !data || !validChunk(chunk)) return {};
    Bytes bytes{SendCode};
    bytes.reserve(SendHeader + chunk.length);
    detail::write(bytes, token);
    detail::write(bytes, epoch);
    detail::write(bytes, Target);
    detail::writeChunk(bytes, chunk);
    bytes.insert(bytes.end(), data, data + chunk.length);
    return bytes;
}
inline Bytes encodeReceive(const ReceiveRecord& record, const std::uint8_t* data) {
    const auto& chunk = record.chunk;
    if (!data || !validChunk(chunk) || !record.sourceToken || !record.sourceEpoch ||
        !record.receiverToken || !record.receiverEpoch) return {};
    Bytes bytes{ReceiveCode, 0};
    bytes.reserve(ReceiveHeader + chunk.length);
    detail::writeChunk(bytes, chunk);
    detail::write(bytes, record.sourceToken);
    detail::write(bytes, record.sourceEpoch);
    detail::write(bytes, record.receiverToken);
    detail::write(bytes, record.receiverEpoch);
    bytes.insert(bytes.end(), data, data + chunk.length);
    return bytes;
}
inline Bytes encodeStatus(const SendRecord& request, Status status) {
    Bytes bytes{StatusCode};
    bytes.reserve(StatusBytes);
    detail::write(bytes, request.token);
    detail::write(bytes, request.epoch);
    detail::write(bytes, request.chunk.id);
    detail::write(bytes, request.chunk.offset);
    bytes.push_back(std::uint8_t(status));
    return bytes;
}
inline Bytes encodeCredit(std::uint64_t token, std::uint64_t epoch, std::uint32_t consumed) {
    if (!token || !epoch || !consumed) return {};
    Bytes bytes{CreditCode};
    bytes.reserve(CreditBytes);
    detail::write(bytes, token);
    detail::write(bytes, epoch);
    detail::write(bytes, consumed);
    return bytes;
}

} // namespace melonDS::wm_sdk::abmp_bulk
