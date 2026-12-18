#pragma once
#include "digest.hpp"
#ifndef _WIN32
#include <fcntl.h>
#endif

struct Cartridge {
    std::unique_ptr<u8[]> bytes;
    size_t size = 0;

    bool read(uintptr_t borrowed, const uint8_t expected[32]) {
#ifdef _WIN32
        auto h = reinterpret_cast<HANDLE>(borrowed);
        LARGE_INTEGER length{}, zero{};
        if (!borrowed || GetFileType(h) != FILE_TYPE_DISK || !GetFileSizeEx(h, &length) ||
            !SetFilePointerEx(h, zero, nullptr, FILE_BEGIN)) return false;
        size = length.QuadPart;
#else
        if (borrowed > INT32_MAX) return false;
        int fd = int(borrowed);
        struct stat info{};
        const int flags = fcntl(fd, F_GETFL);
        if (flags < 0 || (flags & O_ACCMODE) != O_RDONLY || (flags & O_PATH) ||
            fstat(fd, &info) || !S_ISREG(info.st_mode)) return false;
        size = info.st_size;
#endif
        if (size < 1024 || size > 512u * 1024 * 1024) return false;
        bytes = std::make_unique<u8[]>(size);
        for (size_t pos = 0; pos < size;) {
            const auto part = std::min<size_t>(1u << 20, size - pos);
#ifdef _WIN32
            DWORD got = 0;
            if (!ReadFile(h, bytes.get() + pos, DWORD(part), &got, nullptr) || !got) return false;
#else
            auto got = pread(fd, bytes.get() + pos, part, pos);
            if (got < 0 && errno == EINTR) continue;
            if (got <= 0) return false;
#endif
            pos += got;
        }
        uint8_t actual[32];
        melonDS::download_play::bulk_sha256::sha256(bytes.get(), size, actual);
        if (std::memcmp(actual, expected, 32)) return false;
        for (int offset : {0x20, 0x30}) {
            uint32_t first = 0, len = 0;
            std::memcpy(&first, bytes.get() + offset, 4);
            std::memcpy(&len, bytes.get() + offset + 12, 4);
            if (first < 0x200 || !len || uint64_t(first) + len > size) return false;
        }
        return true;
    }
};
