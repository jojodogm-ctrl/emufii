#pragma once

namespace presentation {
static int owner = -1;
static int pairs = 0;
static std::array<int16_t,8192> samples;

static void record(const int16_t* values, int n) {
    if (n < 0 || n > int(samples.size()/2)) forbidden("audio size");
    pairs = n;
    std::copy_n(values, 2*n, samples.data());
}

static void copy(void* dst, uint32_t frame) {
    constexpr size_t bytes = 256 * 192 * sizeof(uint32_t);
    auto& gpu = g_con[owner].nds->GPU;
    auto* sequence = static_cast<uint64_t*>(dst);
    auto* pixels = static_cast<uint8_t*>(dst)+8;
    __atomic_store_n(sequence, uint64_t(frame)*2-1, __ATOMIC_SEQ_CST);
    std::memcpy(pixels, gpu.Framebuffer[gpu.FrontBuffer][0].get(), bytes);
    std::memcpy(pixels+bytes, gpu.Framebuffer[gpu.FrontBuffer][1].get(), bytes);
    __atomic_store_n(sequence, uint64_t(frame)*2, __ATOMIC_RELEASE);
}
}
