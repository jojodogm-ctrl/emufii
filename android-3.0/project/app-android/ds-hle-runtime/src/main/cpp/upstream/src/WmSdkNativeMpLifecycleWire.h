#pragma once
// Future coherent TEST cohort only. RPC29 belongs to Tetris CapacityV1.
// RPC30 does not alter NativeMP/wire4 or infer a guest WM/WL stop result.
#include "WmSdkNativeMpLifecycle.h"
#include "WmSdkTape.h"
namespace melonDS::wm_sdk::net::source_lifecycle {
namespace lc=native_mp::lifecycle;
using Status=native_mp::Status;
inline constexpr uint8_t RpcCode=30;
inline constexpr uint16_t WireVersion=1;
inline constexpr size_t MaxBytes=1024;
// Fixed little-endian widths (Session is 1+8 bytes). Even the full duplicated
// receipt chain fits the existing ordinary record limit, including RPC prefix.
inline constexpr size_t BindingBytes=90,InvocationBytes=102,StoppedBytes=110,QuietBytes=118,RetiredBytes=126;
inline constexpr size_t MaxRequestBytes=9+8+39+16+InvocationBytes+1+StoppedBytes+1+QuietBytes;
inline constexpr size_t MaxReplyBytes=9+39+1+2+9+BindingBytes+StoppedBytes+QuietBytes+RetiredBytes;
inline constexpr size_t ResetRequestBytes=9+8+39+16+InvocationBytes+1+StoppedBytes+1+8;
inline constexpr size_t ResetReplyBytes=9+39+1+2+9+BindingBytes+StoppedBytes+16;
static_assert(ResetRequestBytes<=MaxRequestBytes&&ResetReplyBytes<=MaxReplyBytes,"source lifecycle reset record bound");
static_assert(MaxRequestBytes<=MaxBytes&&MaxReplyBytes<=MaxBytes,"source lifecycle ordinary record bound");
enum class Kind:uint8_t {Negotiate=0,Control=1};
// Generation/nonce come from the authenticated fresh owner. They are not a
// clock, process id, guest slot address or inferred endpoint generation.
struct Options {bool enabled=false;uint32_t contract=0;uint64_t nonce=0,generation=0;};
struct Envelope {
 Kind kind=Kind::Negotiate;uint64_t endpoint=0,incarnation=0,generation=0,nonce=0;uint32_t contract=0;
};
struct Peer {std::optional<Envelope> agreed;uint64_t lastRofNonce=0,lastRofGeneration=0;};
inline bool sameOwner(const Envelope&a,const Envelope&b){return a.endpoint==b.endpoint&&a.incarnation==b.incarnation&&a.generation==b.generation&&a.nonce==b.nonce&&a.contract==b.contract;}
inline bool validOwner(const Envelope&e){return unsigned(e.kind)<=unsigned(Kind::Control)&&e.endpoint&&e.generation&&e.nonce&&lc::application(e.contract)&&(e.kind!=Kind::Control||e.incarnation);}
inline void envelope(tape::Writer&w,const Envelope&e){
 if(!validOwner(e))throw tape::Fault("source lifecycle envelope");
 w.u16(WireVersion);w.u8(uint8_t(e.kind));w.u64(e.endpoint);w.u64(e.incarnation);w.u64(e.generation);w.u64(e.nonce);w.u32(e.contract);
}
inline Envelope envelope(tape::Reader&r){
 if(r.u16()!=WireVersion)throw tape::Fault("source lifecycle wire version");
 Envelope e;auto kind=r.u8();if(kind>1)throw tape::Fault("source lifecycle kind");e.kind=Kind(kind);
 e.endpoint=r.u64();e.incarnation=r.u64();e.generation=r.u64();e.nonce=r.u64();e.contract=r.u32();
 if(!validOwner(e))throw tape::Fault("source lifecycle envelope");return e;
}
inline void view(tape::Writer&w,const native_mp::EndpointView&v){
 w.u64(v.endpoint);w.u64(v.parent);w.u64(v.link);w.u64(v.startOrdinal);w.u16(v.aid);w.session(v.mp);
 w.array(v.mac);w.array(v.bssid);w.u16(v.channel);w.u64(v.advertisement);w.boolean(v.advertising);w.u16(v.beaconIntervalTu);
}
inline native_mp::EndpointView view(tape::Reader&r){
 native_mp::EndpointView v;v.endpoint=r.u64();v.parent=r.u64();v.link=r.u64();v.startOrdinal=r.u64();v.aid=r.u16();v.mp=r.session();
 v.mac=r.array<6>();v.bssid=r.array<6>();v.channel=r.u16();v.advertisement=r.u64();v.advertising=r.boolean();v.beaconIntervalTu=r.u16();return v;
}
inline void binding(tape::Writer&w,const lc::BindingReceipt&b){if(!lc::valid(b))throw tape::Fault("source lifecycle binding");w.u16(b.version);w.u32(b.contract);w.u64(b.incarnation);w.u64(b.serial);view(w,b.before);}
inline lc::BindingReceipt binding(tape::Reader&r){lc::BindingReceipt b;b.version=r.u16();b.contract=r.u32();b.incarnation=r.u64();b.serial=r.u64();b.before=view(r);if(!lc::valid(b))throw tape::Fault("source lifecycle binding");return b;}
inline void invocation(tape::Writer&w,const lc::Invocation&i){if(!lc::valid(i))throw tape::Fault("source lifecycle invocation");binding(w,i.binding);w.u64(i.occurrence);w.u16(i.api);w.u16(i.command);}
inline lc::Invocation invocation(tape::Reader&r){lc::Invocation i;i.binding=binding(r);i.occurrence=r.u64();i.api=r.u16();i.command=r.u16();if(!lc::valid(i))throw tape::Fault("source lifecycle invocation");return i;}
inline void stopped(tape::Writer&w,const lc::StopIngressReceipt&s){if(!lc::valid(s))throw tape::Fault("source lifecycle stop receipt");invocation(w,s.invocation);w.u64(s.serial);}
inline lc::StopIngressReceipt stopped(tape::Reader&r){lc::StopIngressReceipt s;s.invocation=invocation(r);s.serial=r.u64();if(!lc::valid(s))throw tape::Fault("source lifecycle stop receipt");return s;}
inline void quiet(tape::Writer&w,const lc::QuiescenceReceipt&q){if(!lc::valid(q))throw tape::Fault("source lifecycle quiet receipt");stopped(w,q.stopped);w.u64(q.serial);}
inline lc::QuiescenceReceipt quiet(tape::Reader&r){lc::QuiescenceReceipt q;q.stopped=stopped(r);q.serial=r.u64();if(!lc::valid(q))throw tape::Fault("source lifecycle quiet receipt");return q;}
inline void retired(tape::Writer&w,const lc::SendRetireReceipt&s){if(!lc::valid(s))throw tape::Fault("source lifecycle retire receipt");quiet(w,s.quiet);w.u64(s.serial);}
inline lc::SendRetireReceipt retired(tape::Reader&r){lc::SendRetireReceipt s;s.quiet=quiet(r);s.serial=r.u64();if(!lc::valid(s))throw tape::Fault("source lifecycle retire receipt");return s;}
inline bool validRequest(const Envelope&e,const lc::Request&q){
 using O=lc::Operation;
 if(q.version!=lc::Version||unsigned(q.operation)>unsigned(O::ResetStoppedEmptyChild)||q.contract!=e.contract||!q.source.epoch||q.source.aid>=native_mp::MaxOwners)return false;
 const bool resetting=q.operation==O::ResetStoppedEmptyChild;
 if(resetting!=bool(q.preparedChildSerial))return false;
 if(q.operation==O::Capture)return lc::same(q.invocation,lc::Invocation{})&&!q.stopped&&!q.quiet;
 const auto&i=q.invocation;
 if(!lc::valid(i)||i.binding.before.endpoint!=e.endpoint||i.binding.incarnation!=e.incarnation||i.binding.contract!=e.contract||i.binding.before.mp!=q.source)return false;
 if(q.stopped&&(!lc::valid(*q.stopped)||!lc::same(q.stopped->invocation,i)))return false;
 if(q.quiet&&(!q.stopped||!lc::valid(*q.quiet)||!lc::same(q.quiet->stopped,*q.stopped)))return false;
 if(resetting)return bool(q.stopped)&&!q.quiet&&lc::resettableChild(q.invocation);
 if(q.operation==O::PollQuiescence)return bool(q.stopped)&&!q.quiet;
 if(q.operation==O::Retire)return bool(q.stopped)&&bool(q.quiet);
 return !q.stopped&&!q.quiet;
}
inline void requestBody(tape::Writer&w,const Envelope&e,const lc::Request&q){
 if(!validRequest(e,q))throw tape::Fault("source lifecycle request identity");
 w.u16(q.version);w.u8(uint8_t(q.operation));w.u32(q.contract);w.session(q.source);
 if(q.operation!=lc::Operation::Capture)invocation(w,q.invocation);
 w.boolean(bool(q.stopped));if(q.stopped)stopped(w,*q.stopped);w.boolean(bool(q.quiet));if(q.quiet)quiet(w,*q.quiet);
 if(q.operation==lc::Operation::ResetStoppedEmptyChild)w.u64(q.preparedChildSerial);
}
inline lc::Request requestBody(tape::Reader&r,const Envelope&e){
 lc::Request q;q.version=r.u16();auto op=r.u8();if(op>unsigned(lc::Operation::ResetStoppedEmptyChild))throw tape::Fault("source lifecycle operation");q.operation=lc::Operation(op);q.contract=r.u32();q.source=r.session();
 if(q.operation!=lc::Operation::Capture)q.invocation=invocation(r);
 if(r.boolean())q.stopped=stopped(r);if(r.boolean())q.quiet=quiet(r);
 if(q.operation==lc::Operation::ResetStoppedEmptyChild)q.preparedChildSerial=r.u64();
 if(!validRequest(e,q))throw tape::Fault("source lifecycle request identity");return q;
}
// Complete RPC arguments: token is authenticated again by the ordinary broker
// dispatch before serve() can observe the duplicated inner endpoint identity.
inline void writeRequest(tape::Writer&w,const Envelope&e,const lc::Request&q={}){
 w.u64(e.endpoint);envelope(w,e);if(e.kind==Kind::Control)requestBody(w,e,q);else if(e.incarnation)throw tape::Fault("source lifecycle negotiation incarnation");
 if(w.bytes.size()>MaxBytes-9)throw tape::Fault("source lifecycle request bound");
}
inline bool validReply(const Envelope&e,const lc::Request&q,const lc::Reply&v){
 using O=lc::Operation;
 if(unsigned(v.status)>unsigned(Status::Exhausted)||v.status==Status::Deferred)return false;
 if(v.status!=Status::Ready)return !v.binding&&!v.stopped&&!v.quiet&&!v.retired&&!v.work&&!v.childPreparationReset;
 const bool resetting=q.operation==O::ResetStoppedEmptyChild;
 if(resetting!=bool(v.childPreparationReset))return false;
 if(!v.binding||!lc::valid(*v.binding)||v.binding->before.endpoint!=e.endpoint||v.binding->incarnation!=e.incarnation||v.binding->contract!=e.contract||v.binding->before.mp!=q.source)return false;
 if(!v.work||!lc::valid(*v.work))return false;
 if(q.operation!=O::Capture&&!lc::same(*v.binding,q.invocation.binding))return false;
 if(v.stopped&&(!lc::valid(*v.stopped)||!lc::same(v.stopped->invocation.binding,*v.binding)||(q.operation!=O::Capture&&!lc::same(v.stopped->invocation,q.invocation))))return false;
 if(v.quiet&&(!v.stopped||!lc::valid(*v.quiet)||!lc::same(v.quiet->stopped,*v.stopped)))return false;
 if(v.retired&&(!v.quiet||!lc::valid(*v.retired)||!lc::same(v.retired->quiet,*v.quiet)))return false;
 if(q.operation==O::Capture)return !v.stopped&&!v.quiet&&!v.retired;
 if(q.operation==O::Validate)return !v.retired;
 if(q.operation==O::BeginStopIngress)return bool(v.stopped)&&!v.quiet&&!v.retired;
 if(!v.stopped||!q.stopped||!lc::same(*v.stopped,*q.stopped))return false;
 if(resetting){
  const auto& reset=*v.childPreparationReset;
  return lc::valid(reset)&&lc::same(reset.stopped,*v.stopped)&&reset.frameSerial==q.preparedChildSerial
   &&!v.quiet&&!v.retired&&!v.work->prepared&&!v.work->indications&&!v.work->notices;
 }
 if(q.operation==O::PollQuiescence)return bool(v.quiet)&&!v.retired;
 return bool(v.quiet)&&bool(v.retired)&&q.quiet&&lc::same(*v.quiet,*q.quiet);
}
inline void replyBody(tape::Writer&w,const Envelope&e,const lc::Request&q,const lc::Reply&v){
 if(!validReply(e,q,v))throw tape::Fault("source lifecycle reply shape");
 w.u8(uint8_t(v.status));const uint8_t f=uint8_t(bool(v.work))|uint8_t(bool(v.binding))<<1|uint8_t(bool(v.stopped))<<2|uint8_t(bool(v.quiet))<<3|uint8_t(bool(v.retired))<<4|uint8_t(bool(v.childPreparationReset))<<5;w.u8(f);
 if(v.work){w.boolean(v.work->prepared);w.u16(v.work->indications);w.u16(v.work->notices);w.u16(v.work->descriptors);w.u16(v.work->pendingEvents);}
 if(v.binding)binding(w,*v.binding);if(v.stopped)stopped(w,*v.stopped);if(v.quiet)quiet(w,*v.quiet);if(v.retired)retired(w,*v.retired);
 if(v.childPreparationReset){w.u64(v.childPreparationReset->frameSerial);w.u64(v.childPreparationReset->serial);}
}
inline lc::Reply replyBody(tape::Reader&r,const Envelope&e,const lc::Request&q){
 lc::Reply v;v.status=Status(r.u8());const auto f=r.u8();if(f&~63u)throw tape::Fault("source lifecycle reply flags");
 if(f&1){v.work.emplace();v.work->prepared=r.boolean();v.work->indications=r.u16();v.work->notices=r.u16();v.work->descriptors=r.u16();v.work->pendingEvents=r.u16();}
 if(f&2)v.binding=binding(r);if(f&4)v.stopped=stopped(r);if(f&8)v.quiet=quiet(r);if(f&16)v.retired=retired(r);
 if(f&32){
  if(!v.stopped)throw tape::Fault("source lifecycle reset lacks stop");
  v.childPreparationReset=lc::ChildPreparationResetReceipt{*v.stopped,r.u64(),r.u64()};
 }
 if(!validReply(e,q,v))throw tape::Fault("source lifecycle reply shape");return v;
}
inline lc::Reply readReply(tape::Reader&r,const Envelope&expected,const lc::Request&q={}){
 const auto e=envelope(r);if(e.kind!=expected.kind||e.endpoint!=expected.endpoint||e.generation!=expected.generation||e.nonce!=expected.nonce||e.contract!=expected.contract||(e.kind==Kind::Control&&e.incarnation!=expected.incarnation)||!e.incarnation)throw tape::Fault("source lifecycle reply owner");
 if(e.kind==Kind::Negotiate){const auto s=Status(r.u8());if(s!=Status::Ready&&s!=Status::Unsupported&&s!=Status::Rejected)throw tape::Fault("source lifecycle negotiation status");r.end();return {s};}
 if(r.u8()!=unsigned(q.operation))throw tape::Fault("source lifecycle reply operation");auto v=replyBody(r,e,q);r.end();return v;
}
// Returns the negotiated incarnation only from this actual matching response.
inline uint64_t readNegotiation(tape::Reader&r,const Envelope&expected){
 const auto e=envelope(r);const auto s=Status(r.u8());r.end();
 if(e.kind!=Kind::Negotiate||e.endpoint!=expected.endpoint||e.generation!=expected.generation||e.nonce!=expected.nonce||e.contract!=expected.contract||!e.incarnation||(s!=Status::Ready&&s!=Status::Unsupported&&s!=Status::Rejected))throw tape::Fault("source lifecycle negotiation reply");
 return s==Status::Ready?e.incarnation:0;
}
template<class Registry> inline void serve(tape::Reader&r,tape::Writer&w,Peer&peer,uint64_t token,uint64_t incarnation,bool enabled,bool pristine,bool carrierBusy,Registry&registry,bool rofGuestEndMp=false){
 auto e=envelope(r);if(e.endpoint!=token||!token||!incarnation)throw tape::Fault("source lifecycle authenticated endpoint");
 lc::Request q;if(e.kind==Kind::Control)q=requestBody(r,e);r.end(); // all bytes validated before any effect
 lc::Reply v;
 const bool permitted=enabled&&e.contract==(rofGuestEndMp?native_mp::Sdk320Contract:native_mp::Dq9ApplicationContract);
 if(e.kind==Kind::Negotiate){
  if(e.incarnation)throw tape::Fault("source lifecycle negotiation incarnation");
  e.incarnation=incarnation;
  if(permitted&&pristine&&!carrierBusy){
   if(peer.agreed)v.status=sameOwner(*peer.agreed,e)?Status::Ready:Status::Rejected;
   else if(rofGuestEndMp&&peer.lastRofNonce&&(e.nonce!=peer.lastRofNonce||e.generation<=peer.lastRofGeneration))v.status=Status::Rejected;
   else {
    peer.agreed=e;v.status=Status::Ready;
    if(rofGuestEndMp){peer.lastRofNonce=e.nonce;peer.lastRofGeneration=e.generation;}
   }
  }
  envelope(w,e);w.u8(uint8_t(v.status));
 }else{
  if(permitted&&peer.agreed&&sameOwner(*peer.agreed,e)&&e.incarnation==incarnation){
   if(carrierBusy)v.status=Status::Busy;else v=registry.pollNativeMpLifecycle(token,q,0);
  }else v.status=permitted?Status::Rejected:Status::Unsupported;
  envelope(w,e);w.u8(uint8_t(q.operation));replyBody(w,e,q,v);
 }
 if(w.bytes.size()>MaxBytes)throw tape::Fault("source lifecycle response bound");
}
} // namespace melonDS::wm_sdk::net::source_lifecycle
