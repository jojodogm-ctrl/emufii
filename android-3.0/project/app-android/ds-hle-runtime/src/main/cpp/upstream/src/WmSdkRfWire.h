#pragma once
// Explicit semantic capability, no gamecode, guest pointers or implicit DATA.
#include "WmSdkTape.h"
namespace melonDS::wm_sdk::net {
inline void encodeRfRequest(tape::Writer& w,const rf::Request& q){
 w.u16(q.version);w.u32(q.contract);w.u8(uint8_t(q.op));
 if(q.op!=rf::Operation::Claim)w.session(q.source);
 switch(q.op){
 case rf::Operation::Claim:break;
 case rf::Operation::Offer:{const auto& d=q.offer;if(d.source!=q.source)throw tape::Fault("RF offer source");w.u64(d.order);w.u16(d.targets);w.u16(d.port);w.u16(d.priority);w.u16(d.length);w.u16(d.retryLimit);w.u16(d.wire);w.array(d.bytes);break;}
 case rf::Operation::Cycle:w.u64(q.serial);w.u64(q.frame);w.u16(q.line);w.u64(q.tick64);break;
 case rf::Operation::Advance:w.u64(q.tick64);break;
 case rf::Operation::BindMp:for(auto seed:q.seeds)w.u16(seed);break;
 case rf::Operation::Retire:break;
 case rf::Operation::TakeResult:break;
 case rf::Operation::Release:w.u64(q.lease);break;
 default:throw tape::Fault("RF operation");
 }
}
inline rf::Request decodeRfRequest(tape::Reader& r){
 rf::Request q;q.version=r.u16();q.contract=r.u32();auto op=r.u8();if(op>uint8_t(rf::Operation::Retire))throw tape::Fault("RF operation");q.op=rf::Operation(op);
 if(q.op!=rf::Operation::Claim)q.source=r.session();
 switch(q.op){
 case rf::Operation::Claim:break;
 case rf::Operation::Offer:{auto& d=q.offer;d.source=q.source;d.order=r.u64();d.targets=r.u16();d.port=r.u16();d.priority=r.u16();d.length=r.u16();d.retryLimit=r.u16();d.wire=r.u16();d.bytes=r.array<512>();break;}
 case rf::Operation::Cycle:q.serial=r.u64();q.frame=r.u64();q.line=r.u16();q.tick64=r.u64();break;
 case rf::Operation::Advance:q.tick64=r.u64();break;
 case rf::Operation::BindMp:for(auto& seed:q.seeds)seed=r.u16();break;
 case rf::Operation::Retire:break;
 case rf::Operation::TakeResult:break;
 case rf::Operation::Release:q.lease=r.u64();break;
 }r.end();return q;
}
inline void encodeRfResponse(tape::Writer& w,const rf::Response& q){
 w.u16(rf::Version);w.u32(rf::Sdk274RadioContract);w.u8(uint8_t(q.status));w.u64(q.round);w.u64(q.lease);w.u16(q.participants);w.u16(q.credit);w.u16(q.budget);w.u16(q.messages);w.boolean(q.hasResult);
 if(q.hasResult){const auto& x=q.result;w.session(x.source);w.u64(x.order);w.u16(x.original);w.u16(x.acknowledged);w.u16(x.remaining);w.u16(x.error);w.boolean(x.cancelled);}
}
inline rf::Response decodeRfResponse(tape::Reader& r){
 if(r.u16()!=rf::Version||r.u32()!=rf::Sdk274RadioContract)throw tape::Fault("RF response capability");rf::Response q;auto s=r.u8();if(s>uint8_t(rf::Status::Busy)||s==uint8_t(rf::Status::Pending)||s==uint8_t(rf::Status::Deferred))throw tape::Fault("RF status");q.status=rf::Status(s);q.round=r.u64();q.lease=r.u64();q.participants=r.u16();q.credit=r.u16();q.budget=r.u16();q.messages=r.u16();q.hasResult=r.boolean();
 if(q.participants>14||(q.participants&1)||q.credit>256||q.budget>6||q.messages>rf::Bus::MaxBatch)throw tape::Fault("RF response bounds");
 if(q.hasResult){auto& x=q.result;x.source=r.session();x.order=r.u64();x.original=r.u16();x.acknowledged=r.u16();x.remaining=r.u16();x.error=r.u16();x.cancelled=r.boolean();
  if(q.status!=rf::Status::Ready||!x.order||q.lease!=x.order||!x.original||x.original>14||(x.acknowledged&~x.original)||(x.remaining&~x.original)||(x.remaining&x.acknowledged)||(x.error!=0&&x.error!=15)||x.source.aid>=4)throw tape::Fault("RF native result");
 }else if(q.lease)throw tape::Fault("RF lease without result");r.end();return q;
}
inline void encodeRfAdmission(tape::Writer& w,const rf::Admission& n){
 w.u16(rf::Version);w.u32(rf::Sdk274RadioContract);w.u64(n.endpoint);w.session(n.source);w.u64(n.revision);w.u64(n.order);w.u64(n.ticket);w.u16(n.port);w.u16(n.targets);w.u16(n.wire);w.u16(n.sdkSequence);w.u16(n.before);w.u16(n.after);w.boolean(n.first);
}
inline rf::Admission decodeRfAdmission(tape::Reader& r){
 if(r.u16()!=rf::Version||r.u32()!=rf::Sdk274RadioContract)throw tape::Fault("RF admission capability");
 rf::Admission n;n.endpoint=r.u64();n.source=r.session();n.revision=r.u64();n.order=r.u64();n.ticket=r.u64();n.port=r.u16();n.targets=r.u16();n.wire=r.u16();n.sdkSequence=r.u16();n.before=r.u16();n.after=r.u16();n.first=r.boolean();r.end();
 if(!n.endpoint||n.source.aid>=4||!n.revision||!n.order||!n.ticket||n.port>15||!n.targets||n.targets>14||(n.source.aid?n.targets!=1:(n.targets&1)!=0))throw tape::Fault("RF admission identity");
 if(n.port&8){if(n.wire>0x7fff||(n.first&&(n.wire!=(n.before&0x7fff)||n.sdkSequence!=uint16_t(n.before<<1)||n.after!=uint16_t(n.before+1))))throw tape::Fault("RF admission sequence");}
 else if(n.wire!=0xffff||n.sdkSequence!=0xffff||n.before||n.after)throw tape::Fault("RF raw sequence");return n;
}
} // namespace melonDS::wm_sdk::net
