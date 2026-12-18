#pragma once

namespace radio {
using Sem = melonDS::Platform::Semaphore;
enum Operation { Begin, End, SendPacket, RecvPacket, SendCmd, SendReply, SendAck, RecvHostPacket, RecvReplies };
enum State { Computing, Pending, Waiting, Granted, Complete };
struct Slot {
    State state = Complete;
    uint64_t stamp = 0;
    Sem* waiting = nullptr;
};

static Slot slots[N]{};
static std::mutex guard;
static std::condition_variable changed[N];
static uint64_t events[N]{};
static uint32_t frame = 0;
static thread_local bool inside = false;

static void start(uint32_t f) {
    std::lock_guard<std::mutex> hold(guard);
    frame = f;
    for (int i = 0; i < g_nCon; ++i) {
        if (slots[i].state != Complete) forbidden("radio barrier");
        slots[i] = {Computing};
    }
}

static void choose(int me) {
    int work = -1, blocked = -1;
    for (int k = 0; k < g_nCon; ++k) {
        auto& next = slots[k];
        if (next.state == Computing || next.state == Granted) return;
        if (next.state == Complete) continue;
        int& best = next.state == Waiting && !next.waiting->count ? blocked : work;
        if (best == -1 || next.stamp < slots[best].stamp) best = k;
    }
    // Expire only when no remaining console can supply a credit in this video frame.
    int next = work >= 0 ? work : blocked;
    if (next < 0) return;
    slots[next].state = Granted;
    if (next != me) changed[next].notify_one();
}

static void yield(int k, Sem* sem = nullptr) {
    std::unique_lock<std::mutex> hold(guard);
    auto& me = slots[k];
    if (me.state != (sem ? Granted : Computing)) forbidden("radio turn");
    me = {sem ? Waiting : Pending, NDS::Current->ARM7Timestamp, sem};
    choose(k);
    if (me.state != Granted && !changed[k].wait_for(hold, std::chrono::seconds(6), [&]{ return me.state == Granted; }))
        forbidden("radio stall");
}

static void complete(int k) {
    std::lock_guard<std::mutex> hold(guard);
    if (slots[k].state != Computing) forbidden("finish turn");
    slots[k].state = Complete;
    choose(k);
}

struct Turn {
    int k;
    Operation op;
    int result = 0;
    uint64_t data = 0;
    Turn(void* ud, Operation kind) : k(static_cast<InstCtx*>(ud)->instanceId), op(kind) {
        if (k < 0 || k >= g_nCon || inside) forbidden("instance");
        if (frame) yield(k);
        inside = true;
    }
    void payload(const uint8_t* bytes, int size) {
        if (size < 0 || size > int(kMaxFrameSize) || (size && !bytes)) forbidden("radio payload");
        if (size) data = XXH64(bytes, size, 0);
    }
    ~Turn() {
        inside = false;
        if (!frame) return;
        const uint64_t event[] = {frame, uint64_t(k + 1), NDS::Current->ARM7Timestamp, uint64_t(op), uint32_t(result), data};
        events[k] = XXH64(event, sizeof event, events[k]);
        std::lock_guard<std::mutex> hold(guard);
        if (slots[k].state != Granted) forbidden("invalid turn");
        slots[k].state = Computing;
    }
};
}

namespace melonDS::Platform {
static bool clockGate(Semaphore* sem, int timeout) {
    if (!radio::inside || !radio::frame) return false;
    if (timeout > 0 && !sem->count) radio::yield(g_active->instanceId, sem);
    return true;
}
static bool consumeCredit(Semaphore* sem) {
    if (sem->count <= 0) return false;
    --sem->count;
    return true;
}
}
