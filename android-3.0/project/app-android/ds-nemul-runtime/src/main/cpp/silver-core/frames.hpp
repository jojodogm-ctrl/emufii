#pragma once

namespace frames {
static std::mutex guard;
static std::condition_variable next;
static std::condition_variable owner;
static uint32_t target = 0, ready = 0, done = 0;
static bool stopping = false;
static Input controls[N]{};

static uint32_t all() { return (1u << g_nCon) - 1; }

static bool get(int k, uint32_t frame, Input& input) {
    std::unique_lock<std::mutex> hold(guard);
    if (g_active != &g_con[k].ctx || NDS::Current != g_con[k].nds) forbidden("context");
    if (frame == 1) {
        ready |= 1u << k;
        if (ready == all()) owner.notify_one();
    }
    next.wait(hold, [&]{ return stopping || target >= frame; });
    if (stopping) return false;
    if (target != frame) forbidden("frame order");
    input = controls[k];
    return true;
}

static void complete(int k, uint32_t frame) {
    std::lock_guard<std::mutex> hold(guard);
    if (frame != target || (done & (1u << k))) forbidden("duplicate");
    done |= 1u << k;
    if (done == all()) owner.notify_one();
}
}
