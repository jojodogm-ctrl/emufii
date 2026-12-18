#pragma once
// Independently decoded HGSS owner-memory operations; NOT SDK4 admission.
// Private r47_other_hgss_abi, both machines / both Initialize generations.
// ARM7 dispatcher 06001E10/A4/987E9AE9, Initialize 06002B40/A0/BD4129FD.
// Enable+common 06007F88/1F0/66303BFF; PowerOn+worker 060081EC/28C/EE633939.
// No guest code, global service pointers, captured ROM bytes or transport here.
#include <array>
#include <cstdint>

namespace wmguest::hgssinit {

// Native Perle 06008238 compares against 20h: 32 work metadata cells.
// HGSS also initializes 32; the separate ARM9 message pool has 10 records.
constexpr unsigned workQueueEntryCount(bool /*perle*/) { return 32u; }

// These are REQUIRED owner integration effects, not optional notifications.
// An offline caller may record them; that does not constitute execution.
// Names identify call sites, not a claim to implement their complete semantics.
enum class CommonEffect {
    EnterCritical,       // 06000720: preserve the owner's previous interrupt state
    StopActiveMp,        // 06005CEC then 060006C0, only after S+0C == 1 was cleared
    LeaveCritical,       // 06000740: restore that previous state, not always enable
    RetireActiveMp,      // 060079AC(FFFF), only on the same old-MP == 1 branch
    ResetServiceQueues,  // 06001DC0, outside guest status
    InitializeAlarm,    // 06005CD8, outside guest status
    SetGlobal15         // 060030A0(15), only if (flags & 2) == 0
};

// Caller validates the pinned owner and all allocations. Original ARM7 global
// pointers must not be rebound by an HLE owner. These are work-relative writes.
template<class Work32>
void bindWork(uint32_t status, uint32_t callback, Work32 work32) {
    work32(0, status); work32(8, callback);
}

// 06007FD8..06008174 including inspected clear/fill/mutex helpers.
// Status callbacks use offsets, not absolute guest addresses. Effects occur in
// native order; caller owns serialization and exception/critical-section safety.
// State 1 is the final write, after required effects. No callback is published.
template<class Read16, class Read32, class Write8, class Write16,
         class Write32, class Work32, class Effect>
void commonInitializer(uint32_t flags, Read16 r16, Read32 r32, Write8 w8,
                       Write16 w16, Write32 w32, Work32 work32, Effect effect,
                       bool perle=false) {
    effect(CommonEffect::EnterCritical);
    const bool activeMp = r32(0x0c) == 1;
    if (activeMp) { w32(0x0c, 0); effect(CommonEffect::StopActiveMp); }
    w16(0x182, 0); w16(0x86, 0);
    w32(0x14, 0); w32(0x10, 0); w32(0x1c, 0);
    w16(0xce, 0); w16(0xc2, 0);
    w16(0x58, 1); w16(0x5a, 1); w16(0x5c, 6);
    for (unsigned o : {0x98u, 0x92u, 0x94u, 0x9au, 0x9cu}) w16(o, 0);
    if(!perle) {
        constexpr unsigned source[] = {0x58,0x5a,0x5c,0x98,0x92,0x94,0x9a};
        constexpr unsigned target[] = {0x7c0,0x7c2,0x7c4,0x7ca,0x7c6,0x7c8,0x7cc};
        for (unsigned i = 0; i < 7; ++i) w16(target[i], r16(source[i]));
    }
    w32(0x198, 0); w16(0x196, 0);
    for (unsigned o = 0x19c; o < 0x1ec; ++o) w8(o, 0);
    for (unsigned o : {0x38u,0x3au,0x30u,0x32u,0x3cu,0x3eu,0x34u,0x36u}) w16(o, 0);
    w16(0x40, 260); w16(0x42, 240); w16(0x44, 1000); w16(0x46, 0);
    w32(0x48, 523); w32(0x4c, 0); w32(0x50, 0); w32(0x54, 0);
    w16(0xc6, 0); w16(0x1ee, 1); if(!perle)w32(0xc8, flags);
    effect(CommonEffect::LeaveCritical);
    if (activeMp) effect(CommonEffect::RetireActiveMp);
    for (unsigned i = 0; i < workQueueEntryCount(perle); ++i)
        work32(0xd0 + 16*i, 0x8000);
    for (unsigned o = 0x1f8; o < 0x2f8; o += 2) w16(o, 1);
    effect(CommonEffect::ResetServiceQueues);
    for (unsigned o = 0x71c; o < 0x72c; o += 4) w32(o, 0);
    effect(CommonEffect::InitializeAlarm);
    if (!(flags & 2)) effect(CommonEffect::SetGlobal15);
    w16(0, 1);
}

enum class PowerStep {
    Command0304, Command0302, PrepareRadioRegisters, Command0283,
    ConfigureLifetime, Command0306, Command0281, Command0215
};
struct PowerReply {
    uint16_t error = 0;
    uint16_t enabledChannels = 0, allowedChannels = 0;
    std::array<uint8_t,8> version{};
    std::array<uint16_t,4> driverWords{}; // driver +E,+10,+12,+14, in that order
    std::array<uint8_t,6> mac{};
};
struct PowerResult { bool success; uint16_t command, error; };
// Native HGSS, Perle, Platinum, Gen5 and Spirit Tracks PowerOn workers.
// 200/2000/40 below are decimal; MMIO stores are halfwords.
inline constexpr std::array<uint16_t,3> PowerRegisters{{200,2000,0x0202}};
inline constexpr std::array<uint16_t,3> PowerLifetime{{0xffff,40,5}};

// Required hardware callback executes/models each indicated operation and
// supplies its REAL result. Unsupported operations must fail/throw, not fabricate
// successful replies. This helper implements only the verified WM sequencing.
// PrepareRadioRegisters writes 04808124=00C8h, 04808128=07D0h, 04808150=0202h.
// ConfigureLifetime is 06002730(FFFFh,40 decimal,5); native code ignores its reply.
// Command0215 enables indication (argument 1). Command0283 returns channels;
// allowedChannels must come from the owner's 03806968(enabledChannels >> 1)
// model, not a copied 1041 constant. Version/MAC/descriptor values are supplied.
// All writes before a failing command remain. Worker does NOT set state 2 or
// publish a callback: the successful Initialize/PowerOn caller does that later.
template<class Hardware, class Write8, class Write16, class Write32>
PowerResult powerOnWorker(Hardware hardware, Write8 w8, Write16 w16, Write32 w32) {
    auto reply = hardware(PowerStep::Command0304);
    if (reply.error) return {false, 0x304, reply.error};
    reply = hardware(PowerStep::Command0302);
    if (reply.error) return {false, 0x302, reply.error};
    (void)hardware(PowerStep::PrepareRadioRegisters);
    reply = hardware(PowerStep::Command0283);
    if (reply.error) return {false, 0x283, reply.error};
    w16(0x1f4, reply.enabledChannels); w16(0x1f6, reply.allowedChannels);
    (void)hardware(PowerStep::ConfigureLifetime);
    w32(0x7b8, 0x1ff621); w32(0x7bc, 0);
    w16(0x1ec, 2); w16(0x1ee, 1);
    reply = hardware(PowerStep::Command0306);
    if (reply.error) return {false, 0x306, reply.error};
    for (unsigned i = 0; i < 8; ++i) w8(0x20+i, reply.version[i]);
    constexpr unsigned offsets[] = {0x28,0x2c,0x2e,0x2a};
    for (unsigned i = 0; i < 4; ++i) w16(offsets[i], reply.driverWords[i]);
    reply = hardware(PowerStep::Command0281);
    if (reply.error) return {false, 0x281, reply.error};
    for (unsigned i = 0; i < 6; ++i) w8(0xe0+i, reply.mac[i]);
    reply = hardware(PowerStep::Command0215);
    if (reply.error) return {false, 0x215, reply.error};
    return {true, 0, 0};
}

// No callback allocator/publication here. Call only while holding its actual
// owner lease. In particular preserve callback +4 onward on success, and +8
// onward on power failure. Neither successful allocation nor status writes
// alone prove a WM operation completed.
enum class PowerApi : uint16_t { Initialize = 0, PowerOn = 5 };
template<class Write16, class Callback16>
void powerCompletion(PowerApi api, const PowerResult& result, Write16 w16, Callback16 c16) {
    if (result.success) w16(0, 2);
    c16(0, static_cast<uint16_t>(api)); c16(2, result.success ? 0 : 1);
    if (!result.success) { c16(4, result.command); c16(6, result.error); }
}
template<class Callback16> void enableCompletion(Callback16 c16) { c16(0, 3); c16(2, 0); }
// Standalone PowerOn admission; Initialize does not use this state guard.
// false means the caller must not invoke powerOnWorker.
template<class Callback16> bool powerOnStateAllowed(uint16_t state, Callback16 c16) {
    if (state == 1) return true;
    c16(0, 5); c16(2, 3); return false;
}
} // namespace wmguest::hgssinit
