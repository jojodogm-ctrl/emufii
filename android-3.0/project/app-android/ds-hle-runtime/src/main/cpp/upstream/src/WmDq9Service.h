#pragma once
// DQIX YDQP r0 original ARM7 contracts, offline qualification only.
// No registry entry, global binding, radio implementation or callback delivery.
#include "WmHgssInitialization.h"
#include "WmHgssV4.h"
#include "WmDq9Common200.h"
#include <optional>
#include <algorithm>
#include <array>
#include <cstdint>
#include <stdexcept>
#include <vector>

namespace wmguest::dq9service {
inline constexpr bool LiveDispatchAllowed=false;

// Records only native-defined stores; callback holes belong to the real lease.
// apply() requires an actual owner callback lease. No allocation/publication here.
struct Completion {
 std::array<uint8_t,256> bytes{}, written{};
 void u16(unsigned o,uint16_t v){put16(bytes.data()+o,v);written[o]=written[o+1]=1;}
 void u32(unsigned o,uint32_t v){put32(bytes.data()+o,v);for(unsigned i=0;i<4;++i)written[o+i]=1;}
 template<class Write8>void apply(Write8 w8)const{for(unsigned i=0;i<256;++i)if(written[i])w8(i,bytes[i]);}
};
inline Completion result(uint16_t api,uint16_t error){Completion c;c.u16(0,api);c.u16(2,error);return c;}
inline Completion driverError(uint16_t api,uint16_t command,uint16_t error,bool scanState=false){auto c=result(api,1);c.u16(4,command);c.u16(6,error);if(scanState)c.u16(8,4);return c;}

// Original full Initialize 027E2A9C/A0, common 027E8160/1AC and power
// 027E841C/210 were replayed together. Hardware supplies real command replies;
// CommonEffect supplies the required owner IRQ/queue/alarm/thread effects.
// State 2 is committed before obtaining the callback lease, as native does.
template<class R16,class R32,class W8,class W16,class W32,class Work32,class Effect,class Hardware>
Completion initialize(uint32_t flags,uint32_t status,uint32_t callback,R16 r16,R32 r32,W8 w8,W16 w16,W32 w32,Work32 work32,Effect effect,Hardware hardware){
 hgssinit::bindWork(status,callback,work32);
 hgssinit::commonInitializer(flags,r16,r32,w8,w16,w32,work32,effect);
 const auto p=hgssinit::powerOnWorker(hardware,w8,w16,w32);
 if(p.success){w16(0,2);return result(0,0);}
 return driverError(0,p.command,p.error);
}
template<class R16,class W16,class W64,class Critical>
Completion parameters23(const hgssv4::Parameters& p,R16 r16,W16 w16,W64 w64,Critical critical){
 hgssv4::Parameters previous{};critical(true);
 const auto error=hgssv4::persistentParameters(p,&previous,r16,w16,w64);
 critical(false);auto c=result(0x23,error);c.u32(4,read32(p.data()));
 for(unsigned i=0;i<previous.size();++i){c.bytes[8+i]=previous[i];c.written[8+i]=1;}
 return c;
}

// A driver reply is NOT a virtual discovered room. These values must come from
// a separately qualified owner driver and its real completion/cancellation.
// The pure helper calls synchronously only for offline native differential tests.
struct ScanArguments {
 uint32_t buffer=0;uint16_t capacity=0,channels=0,dwell=0,kind=0,ssidLength=0,matchLength=0;
 std::array<uint8_t,6>bssid{};std::array<uint8_t,32>ssid{};
};
struct DriverCall {
 uint16_t command=0;std::vector<uint16_t>words;
 std::optional<dq9common200::Packet>common200;
 std::array<uint8_t,32>ssid{},ssidMask{};std::array<uint8_t,6>bssid{};
 std::array<uint8_t,16>channels{};uint16_t replyBufferBytes=0;
};
struct DriverReply {uint16_t error=0,radioState=0;std::vector<std::vector<uint8_t>>bss;};

// Read-only structural preflight for a supplied successful Scan response. Native
// trusts its own driver; this offline adapter refuses inputs without that proven
// contract. A refusal is not converted to a successful empty scan/callback.
inline bool boundedBss(const DriverReply& reply,unsigned capacity){
 if(reply.bss.size()>16)return false;
 unsigned used=0;
 for(const auto& b:reply.bss){
  if(b.size()<44||(b.size()&1)||read16(b.data())*2u!=b.size())return false;
  if(b.size()>capacity-used)return false;
  used+=unsigned(b.size());
  used=(used+3)&~3u;if(used>capacity)return false;
 }
 return true;
}
template<class R16,class R32,class W16,class W32,class WriteBuffer8,class Driver,class Rssi,class Entropy,class Diagnostic>
Completion scanEx26(const ScanArguments& a,R16 r16,R32 r32,W16 w16,W32 w32,WriteBuffer8 buffer8,Driver driver,Rssi rssi,Entropy entropy,Diagnostic diagnostic){
 const auto scanResult=[](uint16_t error){auto c=result(0x26,error);c.u16(8,4);return c;};
 if(r16(0)!=2&&r16(0)!=3&&r16(0)!=5)return scanResult(3);
 w32(0x184,a.buffer);w16(0x190,a.channels);
 const uint16_t hardwareKind=a.kind==2?0:a.kind==3?1:a.kind;
 auto bssid=a.bssid;
 if(read16(bssid.data())!=0xffff&&(bssid[0]&1)){diagnostic();bssid[0]&=0xfe;}
 const auto effective=uint16_t((uint32_t(a.channels)<<1)&r16(0x1f4));
 if(!effective||((r32(0xc8)&1)&&hardwareKind!=1)||!a.buffer||(a.buffer&3)||a.capacity<64)return scanResult(6);
 w16(0xe6,2);
 auto call=[&](uint16_t command,std::vector<uint16_t> words={}){DriverCall d;d.command=command;d.words=std::move(words);if(command==0x200)d.common200=dq9common200::encode(0x26,r16,r32);return driver(d);};
 auto reply=call(0x308);
 if(reply.error)return driverError(0x26,0x308,reply.error,true);
 if(reply.radioState==0x10){
  reply=call(0x200); // Original 027E03D0 builds driver parameters from status.
  if(reply.error)return driverError(0x26,0x200,reply.error); // Native helper does not write state+8 on this path.
  reply=call(0x303);if(reply.error)return driverError(0x26,0x303,reply.error,true);
  w16(0,3);reply=call(1,{1,0,1});if(reply.error)return driverError(0x26,1,reply.error,true);w16(0xc6,1);
 }
 if((hardwareKind==0&&r16(0x1ee)==1)||(hardwareKind!=0&&r16(0x1ee)==0)){
  const uint16_t value=hardwareKind?1:0;reply=call(0x20e,{value});
  if(reply.error)return driverError(0x26,0x20e,reply.error,true);
  w16(0x1ee,value);
 }
 if(a.kind==2||a.kind==3){
  DriverCall mask;mask.command=0x20d;mask.ssidMask.fill(0xff);
  if(a.matchLength<=32)std::fill_n(mask.ssidMask.begin(),a.matchLength,uint8_t(0));
  reply=driver(mask);if(reply.error)return driverError(0x26,0x20d,reply.error,true);
 }
 w16(0,5);DriverCall scan;scan.command=2;scan.bssid=bssid;scan.ssid=a.ssid;
 scan.words={a.ssidLength,hardwareKind,a.dwell};
 unsigned number=0;for(unsigned channel=1;channel<15;++channel)if(effective&(1u<<channel))scan.channels[number++]=uint8_t(channel);
 const unsigned quotient=(a.capacity-64)/66;
 scan.replyBufferBytes=uint16_t(a.capacity-2*quotient+0x5e);
 reply=driver(scan);if(reply.error)return driverError(0x26,2,reply.error,true);
 if(!boundedBss(reply,a.capacity))throw std::runtime_error("DQIX unqualified driver BSS response");
 auto c=result(0x26,0);c.u16(8,reply.bss.empty()?4:5);c.u16(0xa,effective>>1);c.u16(0xe,uint16_t(reply.bss.size()));
 if(reply.bss.empty())return c;
 for(unsigned i=0;i<a.capacity;++i)buffer8(i,0);
 unsigned offset=0;
 for(unsigned i=0;i<reply.bss.size();++i){
  auto b=reply.bss[i];const auto length=unsigned(b.size());
  if(a.ssidLength){
   const auto len=read16(b.data()+0xa);bool contains=false;
   if(len&&len<=32)for(unsigned j=0;j<len;++j)contains|=b[0xc+j]!=0;
   if(!contains){put16(b.data()+0xa,a.ssidLength);std::copy(a.ssid.begin(),a.ssid.end(),b.begin()+0xc);}
  }
  for(unsigned j=0;j<length;++j)buffer8(offset+j,b[j]);
  c.u32(0x10+4*i,a.buffer+offset);
  const auto raw=read16(reply.bss[i].data()+2)&0xff;
  const auto strength=uint8_t((raw>>2)+((raw&2)?0:25));
  c.u16(0x50+2*i,rssi(strength));entropy(strength);offset=(offset+length+3)&~3u;
 }
 return c;
}
template<class R16,class W16,class Driver>
Completion endScan0b(R16 r16,W16 w16,Driver driver){
 if(r16(0)!=5)return result(0xb,3);
 auto r=driver(0x302,0);if(r.error)return driverError(0xb,0x302,r.error);
 w16(0,2);
 if(r16(0x1ee)==0){r=driver(0x20e,1);if(r.error)return driverError(0xb,0x20e,r.error);w16(0x1ee,1);}
 return result(0xb,0);
}
template<class R16,class W16,class Driver,class Effect>
Completion end02(R16 r16,W16 w16,Driver driver,Effect effect){
 if(r16(0)!=2)return result(2,3);
 const auto r=driver(0x301,0);if(r.error)return driverError(2,0x301,r.error);
 w16(0,1);effect(1);w16(0,0);return result(2,0);
}

struct Generation {uint64_t endpoint=0,epoch=0;uint32_t owner=0;};
inline bool same(Generation a,Generation b){return a.endpoint==b.endpoint&&a.epoch==b.epoch&&a.owner==b.owner;}
inline bool valid(Generation a){return a.endpoint&&a.epoch&&!(a.owner&31)&&mainRange(a.owner,0xf00);}
// One begin transaction, then wait for a real callback lease; never repeat
// state/driver effects after callback pressure. Owner change refuses completion.
class DeferredCompletion {
 Generation generation{};Completion completion{};bool pending=false;
public:
 bool waiting()const{return pending;}
 template<class Begin>bool begin(Generation g,Begin operation){if(pending||!valid(g))return false;completion=operation();generation=g;pending=true;return true;}
 template<class Lease>bool finish(Generation g,Lease& lease){if(!pending||!same(g,generation)||!lease.owned())return false;completion.apply([&](unsigned o,uint8_t v){lease.write8(o,v);});pending=false;return true;}
};
} // namespace wmguest::dq9service
