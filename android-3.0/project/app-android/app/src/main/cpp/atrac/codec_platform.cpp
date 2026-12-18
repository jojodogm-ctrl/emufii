#include <android/log.h>
#include <cstdarg>
#include <cstdlib>
#include <cstring>

#include "mem.h"

// Supply the standalone decoder's platform hooks without linking the PSP emulator.
void av_log(int level, const char *format, ...) {
    if (level > AV_LOG_WARNING) return;
    va_list args;
    va_start(args, format);
    __android_log_vprint(ANDROID_LOG_WARN, "EmufiiAtrac", format, args);
    va_end(args);
}

void *av_malloc(size_t size) {
    void *ptr = nullptr;
    return posix_memalign(&ptr, 32, size == 0 ? 1 : size) == 0 ? ptr : nullptr;
}

void *av_mallocz(size_t size) {
    void *ptr = av_malloc(size);
    if (ptr) std::memset(ptr, 0, size);
    return ptr;
}

void av_free(void *ptr) {
    std::free(ptr);
}

void av_freep(void *address) {
    void *ptr;
    std::memcpy(&ptr, address, sizeof(ptr));
    av_free(ptr);
    ptr = nullptr;
    std::memcpy(address, &ptr, sizeof(ptr));
}
