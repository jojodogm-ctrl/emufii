#pragma once

#ifndef _WIN32
#include "context_arm.hpp"
#endif

static void consoleThread(int);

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
#ifdef _WIN32
static void* fibers[N]{};
static void* manager = nullptr;
#endif
static bool stopping = false;
static bool departed[N]{}, inside[N]{};
static uint64_t events[N]{};
static uint32_t frame = 0;

#ifdef _WIN32
static void resume(int k) {
    g_active = &g_con[k].ctx;
    NDS::Current = g_con[k].nds;
    SwitchToFiber(fibers[k]);
}

static void relinquish(int k) {
    g_active = nullptr;
    NDS::Current = nullptr;
    SwitchToFiber(manager);
    if (g_active != &g_con[k].ctx || NDS::Current != g_con[k].nds) forbidden("manager context");
}

static VOID WINAPI runFiber(void* arg) {
    const auto k = int(reinterpret_cast<uintptr_t>(arg));
    consoleThread(k);
    if (!stopping) forbidden("worker exit");
    departed[k] = true;
    relinquish(k);
    forbidden("retired console");
}

static void setup() {
    manager = ConvertThreadToFiberEx(nullptr, FIBER_FLAG_FLOAT_SWITCH);
    if (!manager) forbidden("manager fiber");
    for (int k = 0; k < g_nCon; ++k) {
        fibers[k] = CreateFiberEx(64*1024, 2*1024*1024, FIBER_FLAG_FLOAT_SWITCH, runFiber,
                                  reinterpret_cast<void*>(uintptr_t(k)));
        if (!fibers[k]) forbidden("console fiber");
    }
}
static void finish() {
    stopping = true;
    for (int k = 0; k < g_nCon; ++k) {
        if (slots[k].state != Complete || inside[k]) forbidden("unfinished console");
        resume(k);
        if (!departed[k]) forbidden("worker retirement");
        DeleteFiber(fibers[k]);
        fibers[k] = nullptr;
    }
    if (!ConvertFiberToThread()) forbidden("manager exit");
    manager = nullptr;
}

#else
static void resume(int k) {
    g_active = &g_con[k].ctx;
    NDS::Current = g_con[k].nds;
    coop::jump(coop::consoles[k]);
}

static void relinquish(int k) {
    g_active = nullptr;
    NDS::Current = nullptr;
    coop::jump(coop::entry);
    if (g_active != &g_con[k].ctx || NDS::Current != g_con[k].nds) forbidden("manager context");
}

static void run(int k) {
    consoleThread(k);
    if (!stopping) forbidden("worker exit");
    departed[k] = true;
    g_active = nullptr;
    NDS::Current = nullptr;
}

static void setup() {
    coop::setup();
    for (int k = 0; k < g_nCon; ++k)
        coop::create(coop::consoles[k],k,run);
}

static void finish() {
    stopping = true;
    for (int k = 0; k < g_nCon; ++k) {
        if (slots[k].state != Complete || inside[k]) forbidden("unfinished console");
        resume(k);
        if (!departed[k]) forbidden("worker retirement");
        coop::destroy(coop::consoles[k]);
    }
}
#endif

static int choose() {
    int work = -1, blocked = -1;
    for (int k = 0; k < g_nCon; ++k) {
        auto& next = slots[k];
        if (next.state == Computing) return k;
        if (next.state == Granted) forbidden("duplicate turn");
        if (next.state == Complete) continue;
        int& best = next.state == Waiting && !next.waiting->count ? blocked : work;
        if (best == -1 || next.stamp < slots[best].stamp) best = k;
    }
    // Expire the earliest wait only after every possible credit producer has yielded.
    int next = work >= 0 ? work : blocked;
    if (next < 0) return -1;
    slots[next].state = Granted;
    return next;
}

static void dispatch(int k) {
    int selected = choose();
    if (selected == k) return;
    if (selected < 0) {
        relinquish(k);
    } else {
        resume(selected);
    }
    if (g_active != &g_con[k].ctx || NDS::Current != g_con[k].nds) forbidden("worker context");
}

static void start(uint32_t f) {
    if (f != frame + 1 || stopping) forbidden("frame sequence");
    frame = f;
    for (int k = 0; k < g_nCon; ++k) {
        if (slots[k].state != Complete || inside[k]) forbidden("frame barrier");
        slots[k] = {Computing};
    }
    resume(0);
    for (int k = 0; k < g_nCon; ++k)
        if (slots[k].state != Complete || inside[k] || g_frames[k] != f) forbidden("incomplete frame");
}

static void yield(int k, Sem* sem = nullptr) {
    auto& me = slots[k];
    if (me.state != (sem ? Granted : Computing)) forbidden("radio turn");
    me = {sem ? Waiting : Pending, NDS::Current->ARM7Timestamp, sem};
    dispatch(k);
    if (me.state != Granted) forbidden("missing turn");
}

static void complete(int k) {
    if (slots[k].state != Computing || inside[k]) forbidden("finish turn");
    slots[k].state = Complete;
    dispatch(k);
}
struct Turn {
    int k;
    Operation op;
    int result = 0;
    uint64_t data = 0;
    Turn(void* ud, Operation kind) : k(static_cast<InstCtx*>(ud)->instanceId), op(kind) {
        if (k < 0 || k >= g_nCon || inside[k]) forbidden("instance");
        if (frame) yield(k);
        inside[k] = true;
    }
    void payload(const uint8_t* bytes, int size) {
        if (size < 0 || size > int(kMaxFrameSize) || (size && !bytes)) forbidden("radio payload");
        if (size) data = XXH64(bytes, size, 0);
    }
    ~Turn() {
        inside[k] = false;
        if (!frame) return;
        const uint64_t event[] = {frame, uint64_t(k + 1), NDS::Current->ARM7Timestamp, uint64_t(op), uint32_t(result), data};
        events[k] = XXH64(event, sizeof event, events[k]);
        if (slots[k].state != Granted) forbidden("invalid turn");
        slots[k].state = Computing;
    }
};
}

namespace melonDS::Platform {
static bool clockGate(Semaphore* sem, int timeout) {
    if (!radio::frame || !g_active || !radio::inside[g_active->instanceId]) return false;
    if (timeout > 0 && !sem->count) radio::yield(g_active->instanceId, sem);
    return true;
}
static bool consumeCredit(Semaphore* sem) {
    if (sem->count <= 0) return false;
    --sem->count;
    return true;
}
}
namespace frames {
static Input controls[N]{};
static std::mutex guard;
static std::condition_variable next;
static std::condition_variable owner;
static uint32_t target = 0, ready = 0, done = 0;
static bool stopping = false;

static uint32_t all() { return 1; }

// Never switch stacks on a JVM thread. Only this unattached worker owns the console stacks.
static void manager() {
    radio::setup();
    std::unique_lock<std::mutex> hold(guard);
    ready = all();
    owner.notify_one();
    uint32_t current = 0;
    for (;;) {
        next.wait(hold, [&]{ return stopping || target > current; });
        if (stopping) break;
        if (target != current + 1 || done) forbidden("frame request");
        hold.unlock();
        radio::start(++current);
        hold.lock();
        if (target != current || done) forbidden("frame response");
        done = all();
        owner.notify_one();
    }
    hold.unlock();
    radio::finish();
}

static bool get(int k, uint32_t target, Input& input) {
    if (radio::stopping) return false;
    if (radio::frame != target || radio::slots[k].state != radio::Computing) forbidden("next frame");
    if (g_active != &g_con[k].ctx || NDS::Current != g_con[k].nds) forbidden("context");
    input = controls[k];
    return true;
}
}
