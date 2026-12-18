#pragma once
// Private zero-RTT, no-collision PHY. This is an explicit modeled environment,
// not a claim that host membership is a received radio packet. The caller
// supplies a deep-copied native102 poll in a receiver-owned, epoch-fenced Bank.
// Only this receive frontier may produce an addressed reply/default receipt.
#include "WmSdkNativeMp.h"
#include <algorithm>
namespace melonDS::wm_sdk::native_mp::phy {
inline uint16_t r16(const uint8_t*p){return uint16_t(p[0]|unsigned(p[1])<<8);}
inline void w16(uint8_t*p,uint16_t v){p[0]=uint8_t(v);p[1]=uint8_t(v>>8);}
inline bool unicast(const std::array<uint8_t,6>&m){return !(m[0]&1)&&std::any_of(m.begin(),m.end(),[](auto x){return x!=0;});}
inline bool valid(const RadioIdentity&r,bool parent){return r.endpoint&&r.link&&r.startOrdinal&&r.mp.epoch&&r.mp.aid<MaxOwners&&parent==(r.mp.aid==0)&&r.channel>=1&&r.channel<=13&&unicast(r.mac)&&unicast(r.bssid)&&(parent?r.mac==r.bssid:r.mac!=r.bssid);}
inline bool pair(const RadioIdentity&p,const RadioIdentity&c){return valid(p,true)&&valid(c,false)&&p.bssid==c.bssid&&p.channel==c.channel&&p.mac!=c.mac;}
inline PhyObservation observe(uint64_t tick64){
 // Frame.tick64 is SysTimestamp/64. The lost low 0..63 master cycles are
 // explicitly quantized; no identity with the emulated Wifi counters is claimed.
 constexpr uint64_t hz=33513982,scale=64000000;
 const auto us=(tick64/hz)*scale+(tick64%hz)*scale/hz;
 PhyObservation p;p.timestampUs=us;p.counterUs=uint32_t(us);return p;
}
struct ProgrammedCount {uint16_t error=0,value=0;};
// Both family constructors were independently executed for this effect.
// W_ID1440 / feature2 and zero-airtime are explicit environment inputs. This
// is the programmed initial counter, not a measurement of an RF countdown.
inline std::optional<ProgrammedCount> commandCount(const Frame&f,uint32_t counterUs){
 const auto maximum=r16(f.parameters.data()+4),targets=r16(f.parameters.data()+6),timing=r16(f.parameters.data()+8),sync=r16(f.parameters.data()+10);
 if(maximum<2||maximum>516||(maximum&1)||targets>14||(targets&1)||f.length>516||(f.length&1))return {};
 unsigned count=0;for(auto m=targets;m;m=uint16_t(m&(m-1)))++count;
 const unsigned replyTime=4*maximum+214;
 if(timing){const unsigned elapsed=uint16_t(uint16_t(counterUs)-sync)/10;
  if(unsigned(timing)<=elapsed+3)return ProgrammedCount{5,0};return ProgrammedCount{0,uint16_t(unsigned(timing)-elapsed-1)};
 }
 return ProgrammedCount{0,uint16_t(((unsigned(f.length)+34)*4+96+replyTime*count+0x388+50)/10)};
}
struct Reply {bool prepared=false;uint16_t rawLength=0;std::array<uint8_t,40> defaultPacket{};};
// Exact 40-byte serializer of Wifi::SendMPDefaultReply (same source is separately
// executed in the verification fixture). Packet source and BSSID are the real
// association's MACs; aid0/null packets are never admitted as defaults.
inline std::array<uint8_t,40> defaultReply(const RadioIdentity&c,uint16_t sequence){
 std::array<uint8_t,40>b{};b[8]=20;b[9]=uint8_t(c.channel);w16(b.data()+10,28);
 w16(b.data()+12,0x158);w16(b.data()+14,0xf0);
 std::copy(c.bssid.begin(),c.bssid.end(),b.begin()+16);std::copy(c.mac.begin(),c.mac.end(),b.begin()+22);
 w16(b.data()+28,0x903);w16(b.data()+30,0xbf);w16(b.data()+32,0x1000);w16(b.data()+34,uint16_t(sequence<<4));return b;
}
inline bool acceptDefault(const RadioIdentity&p,const RadioIdentity&c,const std::array<uint8_t,40>&b){
 // These are actual serializer/selector/regular-gather predicates: positive
 // nonempty transport, actual AID, same channel, source/BSSID equalities and
 // subtype0158 & E7BF ==0118. They do not read or credit application payload.
 return pair(p,c)&&b[9]==p.channel&&r16(b.data()+10)==28&&(r16(b.data()+12)&0xe7bf)==0x118
  &&std::equal(p.bssid.begin(),p.bssid.end(),b.begin()+16)&&std::equal(c.mac.begin(),c.mac.end(),b.begin()+22);
}
inline std::optional<Reply> receiveCopiedPoll(const Bank&b,const RadioIdentity&p,const RadioIdentity&c,const Frame*prepared){
 if(b.parent||b.recipient!=c.mp||!pair(p,c)||!sameRadio(b.radio[0],p)||!sameRadio(b.radio[c.mp.aid],c)
  ||b.parentFrame.source!=p.mp||b.parentFrame.command!=0x102||!(b.parentFrame.targets&(1u<<c.mp.aid))
  ||b.phy.model!=PhyModel::Loopback0Rtt||b.phy.featureFlags!=2||b.phy.rate!=20)return {};
 Reply r;
 if(prepared){
  if(prepared->source!=c.mp||prepared->command!=0x101||prepared->targets!=1||prepared->length>MaxFrameBytes-2)return {};
  const auto maxReply=r16(b.parentFrame.parameters.data()+4);
  if(unsigned(prepared->length)+2>maxReply)return {};
  r.prepared=true;r.rawLength=uint16_t(prepared->length+2);
 }else{
  r.defaultPacket=defaultReply(c,uint16_t(b.round));
  if(!acceptDefault(p,c,r.defaultPacket))return {};
  r.rawLength=0;
 }
 return r;
}
} // namespace melonDS::wm_sdk::native_mp::phy
