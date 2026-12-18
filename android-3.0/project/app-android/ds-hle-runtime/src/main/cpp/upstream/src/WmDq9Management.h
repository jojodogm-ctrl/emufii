#pragma once
// Private software management-template codec. These bytes are not a PHY
// receipt: the carrier must supply a real production/receive lease separately.
#include "WmDq9Beacon.h"
namespace wmguest::dq9management {
inline constexpr bool LiveDispatchAllowed=false;
using Bytes=std::vector<uint8_t>;using Mac=std::array<uint8_t,6>;
struct Source {Mac mac;uint16_t flags33a,wepMode,powerMode,commonWord,reference,rateMode;};
enum class Result {Ok,Malformed,UnqualifiedSource};
struct Template {Result result=Result::Malformed;Bytes management;};
inline Template fromParent09(const Bytes&q,const Source&s){
 if((s.mac[0]&1)||s.flags33a>7||s.wepMode||s.powerMode>1||s.commonWord!=10||s.rateMode!=2)return{Result::UnqualifiedSource,{}};
 const auto validated=dq9beacon::fromParent09(q,{s.mac,0,dq9beacon::nativeCapabilities(s.flags33a,s.wepMode)});
 if(validated.result!=dq9beacon::Result::Ok)return{};
 // Original027F151C starts a fresh software header. Timestamp/sequence here
 // are its zeroed template fields, not claimed final hardware values.
 Bytes b(36,0);put16(b.data(),0x80);std::fill_n(b.begin()+4,6,uint8_t(0xff));
 std::copy(s.mac.begin(),s.mac.end(),b.begin()+10);std::copy(s.mac.begin(),s.mac.end(),b.begin()+16);
 put16(b.data()+32,read16(q.data()+0x32));put16(b.data()+34,dq9beacon::nativeCapabilities(s.flags33a,s.wepMode));
 // Original027F159C tests the actual Common200-controlled bit0. A hidden
 // SSID omits the entire IE; it does not publish a 32-byte semantic name.
 if(!(s.flags33a&1)){b.push_back(0);b.push_back(32);b.insert(b.end(),q.begin()+18,q.begin()+50);}
 b.insert(b.end(),{1,2,0x82,0x84,3,1,uint8_t(read16(q.data()+0x36)),5,5,0,uint8_t(read16(q.data()+0x34)),0,0,0});
 const unsigned gi=read16(q.data()+0x3c);b.push_back(0xdd);b.push_back(uint8_t(gi+8));b.insert(b.end(),{0,9,0xbf,0});
 const auto word=s.powerMode==1?s.commonWord:uint16_t(0xffff);
 b.push_back(uint8_t(word));b.push_back(uint8_t(word>>8));b.push_back(uint8_t(s.reference));b.push_back(uint8_t(s.reference>>8));
 b.insert(b.end(),q.begin()+0x3e,q.begin()+0x3e + gi);
 return{Result::Ok,std::move(b)};
}
enum class Decode {Ok,Malformed,UnqualifiedFrame,NeedsRawLane,OwnerMismatch};
struct NativeBss {Decode result=Decode::Malformed;Bytes bss;};
// Narrow complete management frame from this qualified parent program only.
// No registry token, marker or matching SSID is a receive-lease substitute.
inline NativeBss fromManagement(const Bytes&f,const Mac&actualSource,uint16_t rssi){
 if(f.size()<36||f.size()>512)return{};
 if(read16(f.data())!=0x80)return{Decode::UnqualifiedFrame,{}};
 if(!std::equal(actualSource.begin(),actualSource.end(),f.begin()+10)||!std::equal(actualSource.begin(),actualSource.end(),f.begin()+16))return{Decode::OwnerMismatch,{}};
 if(!std::all_of(f.begin()+4,f.begin()+10,[](uint8_t v){return v==0xff;}))return{Decode::UnqualifiedFrame,{}};
 std::optional<Bytes>ssid,gi;bool rates=false;uint16_t channel=0,dtim=0;
 for(unsigned at=36;at<f.size();){
  if(at+2>f.size()||unsigned(f[at+1])>f.size()-at-2)return{};
  const unsigned kind=f[at],size=f[at+1],begin=at+2;at=begin+size;
  switch(kind){
  case 0:if(ssid||size!=32)return{Decode::UnqualifiedFrame,{}};ssid=Bytes(f.begin()+begin,f.begin()+at);break;
  case 1:if(rates||size!=2||f[begin]!=0x82||f[begin+1]!=0x84)return{Decode::UnqualifiedFrame,{}};rates=true;break;
  case 3:if(channel||size!=1||f[begin]<1||f[begin]>13)return{Decode::UnqualifiedFrame,{}};channel=f[begin];break;
  case 5:if(dtim||size!=5||f[begin]||f[begin+1]!=2||f[begin+2]||f[begin+3]||f[begin+4])return{Decode::UnqualifiedFrame,{}};dtim=2;break;
  case 0xdd:
   if(size<8||f[begin]!=0||f[begin+1]!=9||f[begin+2]!=0xbf||f[begin+3]!=0)return{Decode::NeedsRawLane,{}};
   if(gi||size<24||size>136)return{Decode::UnqualifiedFrame,{}};
   gi=Bytes(f.begin()+begin+8,f.begin()+at);break;
  default:return{Decode::NeedsRawLane,{}};
  }
 }
 if(!gi)return{Decode::NeedsRawLane,{}};
 if(!rates||!channel||!dtim)return{Decode::UnqualifiedFrame,{}};
 Bytes b((64+gi->size()+1)&~size_t(1),0);put16(b.data(),uint16_t(b.size()/2));put16(b.data()+2,rssi);std::copy(actualSource.begin(),actualSource.end(),b.begin()+4);
 if(ssid){put16(b.data()+0xa,32);std::copy(ssid->begin(),ssid->end(),b.begin()+12);}
 put16(b.data()+0x2c,read16(f.data()+34));put16(b.data()+0x2e,3);put16(b.data()+0x30,3);put16(b.data()+0x32,read16(f.data()+32));put16(b.data()+0x34,dtim);put16(b.data()+0x36,channel);put16(b.data()+0x3c,uint16_t(gi->size()));std::copy(gi->begin(),gi->end(),b.begin()+0x40);
 if(dq9beacon::layout(b.data(),unsigned(b.size()))!=dq9beacon::Result::Ok)return{Decode::UnqualifiedFrame,{}};
 return{Decode::Ok,std::move(b)};
}
} // namespace wmguest::dq9management
