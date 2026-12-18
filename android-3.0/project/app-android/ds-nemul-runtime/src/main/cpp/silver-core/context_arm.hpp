#pragma once

#include <cstddef>
#include <fenv.h>
#include <sys/mman.h>

#if !defined(__aarch64__) || !defined(__ANDROID__) || __ANDROID_API__ != 31
#error Android arm64 API 31 only
#endif
#if __has_feature(shadow_call_stack) || __has_feature(address_sanitizer) || __has_feature(hwaddress_sanitizer)
#error Unsupported stack instrumentation
#endif

namespace coop {
struct alignas(16) Registers {
    uint64_t x19to30[12], vectors[16], sp, fpcr, fpsr, platform;
};
static_assert(sizeof(Registers)==256 && offsetof(Registers,vectors)==96 && offsetof(Registers,sp)==224 &&
              offsetof(Registers,fpcr)==232 && offsetof(Registers,fpsr)==240 && offsetof(Registers,platform)==248);
extern "C" void silver_seed(Registers*);
extern "C" void silver_switch(Registers*, const Registers*);

struct Stack {
    Registers regs{};
    uint8_t* memory=nullptr;
    uintptr_t low=0, high=0;
    size_t bytes=0;
    void (*run)(int)=nullptr;
    int index=-1;
    bool started=false, retired=false;
};

static Stack entry;
static Stack* volatile active=&entry;
static Stack consoles[N];

extern "C" [[noreturn]] void silver_bad_context() {
    forbidden("context");
}

static void checkStack(Stack& stack, uintptr_t pos) {
    if (&stack!=&entry && (pos<stack.low || pos>stack.high)) forbidden("stack bounds");
}

static void jump(Stack& to) {
    auto* from=active;
    if (from==&to || to.retired || !to.regs.sp || (to.regs.sp&15) ||
        (to.started!=(to.regs.x19to30[11]!=0))) forbidden("stack target");
    checkStack(to,to.regs.sp);
    active=&to;
    silver_switch(&from->regs,&to.regs);
    if (active!=from || from->retired) forbidden("stack owner");
    checkStack(*from,reinterpret_cast<uintptr_t>(&from));
}

extern "C" [[noreturn]] void silver_enter(int index) {
    auto& here=*active;
    checkStack(here,reinterpret_cast<uintptr_t>(&index));
    if (&here==&entry || !here.run || here.index!=index || here.started) forbidden("stack start");
    here.started=true;
    try {
        here.run(index);
    } catch (...) {
        forbidden("worker exception");
    }
    here.retired=true;
    jump(entry);
    forbidden("resumed after exit");
}

static void create(Stack& stack, int index, void (*run)(int)) {
    const auto page=sysconf(_SC_PAGESIZE);
    constexpr size_t Size=2*1024*1024;
    if (stack.memory || active!=&entry || (page!=4096 && page!=16384)) forbidden("stack allocation");
    stack.bytes=Size+2*size_t(page);
    auto* base=static_cast<uint8_t*>(mmap(nullptr,stack.bytes,PROT_NONE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0));
    if (base==MAP_FAILED || mprotect(base+page,Size,PROT_READ|PROT_WRITE)) forbidden("stack guards");
    stack.memory=base;
    stack.index=index;
    stack.run=run;
    stack.low=reinterpret_cast<uintptr_t>(base+page);
    stack.high=stack.low+Size;
    stack.regs.sp=stack.high;
    stack.regs.x19to30[0]=index;
    silver_seed(&stack.regs);
}

static void destroy(Stack& stack) {
    if (active!=&entry || !stack.retired || !stack.memory || munmap(stack.memory,stack.bytes))
        forbidden("release stack");
    stack={};
}

static void trial(int) {
    volatile uint64_t marks[32]{};
    for (unsigned i=0;i<32;++i) marks[i]=0x20100000u+i;
    if (fesetround(FE_DOWNWARD)) forbidden("rounding");
    for (int i=0;i<12;++i) {
        jump(entry);
        if (fegetround()!=FE_DOWNWARD) forbidden("worker FP");
        for (unsigned j=0;j<32;++j)
            if (marks[j]!=0x20100000u+j) forbidden("worker locals");
    }
}

static void setup() {
    entry.started=true;
    if (fegetround()!=FE_TONEAREST) forbidden("initial FP");
    Stack check;
    create(check,0,trial);
    for (int i=0;i<13;++i) {
        jump(check);
        if (fegetround()!=FE_TONEAREST || (check.retired!=(i==12))) forbidden("manager FP");
    }
    destroy(check);
}
}
