#pragma once
// ONE local native-MP lifecycle contract. No wire4 extension, SDK result,
// guest pointer, callback grant or hardware-stop claim is encoded here.
#include "WmSdkNativeMp.h"
namespace melonDS::wm_sdk::native_mp::lifecycle {
inline constexpr uint16_t Version=1;
inline constexpr bool LiveDispatchAllowed=false;
struct Options {bool enabled=false;bool rofGuestEndMp=false;}; // per authenticated room
inline bool application(uint32_t c){return c==Dq9ApplicationContract||c==Sdk320Contract;}
inline bool sameView(const EndpointView&a,const EndpointView&b){
 return a.endpoint==b.endpoint&&a.parent==b.parent&&a.link==b.link&&a.startOrdinal==b.startOrdinal
  &&a.aid==b.aid&&a.mp==b.mp&&a.mac==b.mac&&a.bssid==b.bssid&&a.channel==b.channel
  &&a.advertisement==b.advertisement&&a.advertising==b.advertising&&a.beaconIntervalTu==b.beaconIntervalTu;
}
struct BindingReceipt {
 uint16_t version=Version;uint32_t contract=0;uint64_t incarnation=0,serial=0;
 EndpointView before{};
};
inline bool valid(const BindingReceipt&b){return b.version==Version&&application(b.contract)&&b.incarnation&&b.serial&&b.before.endpoint&&b.before.link&&b.before.startOrdinal&&b.before.mp.epoch;}
inline bool same(const BindingReceipt&a,const BindingReceipt&b){return a.version==b.version&&a.contract==b.contract&&a.incarnation==b.incarnation&&a.serial==b.serial&&sameView(a.before,b.before);}
// API9 is allowed ONLY while this actual bound old MP exists. This contract
// cannot implement Main9 after EndMP, nor pre-MP EndParent with epoch0. Those
// need separately qualified parent reset/withdrawal, never an invented epoch.
struct Invocation {
 BindingReceipt binding{};uint64_t occurrence=0;uint16_t api=0,command=0;
};
// Exact AFXP guest Main10 EndMP and Main1 Reset have different first
// native commands. The receipt identifies the actual invocation, not a grant
// to execute either command or publish a callback in the guest.
inline bool rofGuestInvocation(const Invocation& i){
 const auto& b=i.binding.before;
 return i.binding.contract==Sdk320Contract&&b.parent&&b.parent!=b.endpoint&&
        b.aid>=1&&b.aid<=3&&b.aid==b.mp.aid&&
        ((i.api==16&&i.command==0x0216)||(i.api==1&&i.command==0x0308));
}
inline bool valid(const Invocation&i){
 if(!valid(i.binding)||!i.occurrence)return false;
 if(i.binding.contract==Sdk320Contract)return rofGuestInvocation(i);
 return (i.api==16||i.api==9)&&i.command==0x0216;
}
inline bool same(const Invocation&a,const Invocation&b){return same(a.binding,b.binding)&&a.occurrence==b.occurrence&&a.api==b.api&&a.command==b.command;}
struct StopIngressReceipt {Invocation invocation{};uint64_t serial=0;};
inline bool same(const StopIngressReceipt&a,const StopIngressReceipt&b){return a.serial==b.serial&&same(a.invocation,b.invocation);}
// Descriptors are intentionally NOT discharged by this receipt. Genuine
// pending81 publications/free and ReleaseDescriptor(oldMp,order) follow it.
struct QuiescenceReceipt {StopIngressReceipt stopped{};uint64_t serial=0;};
inline bool same(const QuiescenceReceipt&a,const QuiescenceReceipt&b){return a.serial==b.serial&&same(a.stopped,b.stopped);}
struct SendRetireReceipt {QuiescenceReceipt quiet{};uint64_t serial=0;};
inline bool valid(const StopIngressReceipt&r){return r.serial>r.invocation.binding.serial&&valid(r.invocation);}
inline bool valid(const QuiescenceReceipt&r){return r.serial>r.stopped.serial&&valid(r.stopped);}
inline bool valid(const SendRetireReceipt&r){return r.serial>r.quiet.serial&&valid(r.quiet);}
inline bool same(const SendRetireReceipt&a,const SendRetireReceipt&b){return a.serial==b.serial&&same(a.quiet,b.quiet);}
inline bool resettableChild(const Invocation& i){
 const auto& b=i.binding.before;
 return valid(i)&&i.binding.contract==Dq9ApplicationContract&&i.api==16&&b.parent&&b.aid==1&&b.mp.aid==1;
}
struct ChildPreparationResetReceipt {StopIngressReceipt stopped{};uint64_t frameSerial=0,serial=0;};
inline bool valid(const ChildPreparationResetReceipt& r){
 return r.frameSerial&&r.serial>r.stopped.serial&&valid(r.stopped)&&resettableChild(r.stopped.invocation);
}
inline bool same(const ChildPreparationResetReceipt&a,const ChildPreparationResetReceipt&b){
 return a.frameSerial==b.frameSerial&&a.serial==b.serial&&same(a.stopped,b.stopped);
}
enum class Operation:uint8_t {Capture,Validate,BeginStopIngress,PollQuiescence,Retire,ResetStoppedEmptyChild};
struct Request {
 uint16_t version=Version;Operation operation=Operation::Capture;uint32_t contract=0;
 Bus::Session source{};Invocation invocation{};
 std::optional<StopIngressReceipt>stopped;std::optional<QuiescenceReceipt>quiet;
 uint64_t preparedChildSerial=0;
};
// Read-only owned-work snapshot for STRICT PREWIRE ADMISSION refusal only.
// These empty counts never constitute StopIngress, Quiescence or stop proof.
struct WorkSnapshot {
 bool prepared=false;uint16_t indications=0,notices=0,descriptors=0,pendingEvents=0;
 bool prewire()const{return !prepared&&!indications&&!notices&&!pendingEvents;}
};
inline bool valid(const WorkSnapshot&w){return w.indications<=MaxIndications+1&&w.notices<=MaxDescriptors&&w.descriptors<=MaxDescriptors&&w.pendingEvents<=16;}
struct Reply {
 Status status=Status::Unsupported;std::optional<WorkSnapshot>work;
 std::optional<BindingReceipt>binding;std::optional<StopIngressReceipt>stopped;
 std::optional<QuiescenceReceipt>quiet;std::optional<SendRetireReceipt>retired;
 std::optional<ChildPreparationResetReceipt>childPreparationReset;
};
// This is provider ownership evidence only. The NDS owner must separately
// authenticate original alarm/priority/WL effects and actual RECV9/flag returns.
} // namespace melonDS::wm_sdk::native_mp::lifecycle
