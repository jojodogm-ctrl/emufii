#pragma once
// Original DQIX Common200 027E03D0 and WL_ParamSetAll 027EE3F0.
// This is an owned control model, not a copy of an ARM7 driver allocation.
#include <algorithm>
#include <array>
#include <cstdint>
namespace wmguest::dq9common200 {
inline constexpr bool LiveDispatchAllowed=false;
using Packet=std::array<uint8_t,160>;
inline uint16_t get16(const Packet& p,unsigned o){return uint16_t(p[o]|uint16_t(p[o+1])<<8);}
inline void set16(Packet& p,unsigned o,uint16_t v){p[o]=uint8_t(v);p[o+1]=uint8_t(v>>8);}
template<class R16,class R32>Packet encode(uint16_t api,R16 r16,R32 r32,Packet owned={}){
 // Native wrapper clears the entire 12-byte WL header. +1A is never written
 // or consumed; preserve its owned storage rather than import a stack image.
 std::fill_n(owned.begin(),12,uint8_t(0));set16(owned,12,0x200);set16(owned,14,0x48);
 const auto copy=[&](unsigned src,unsigned dst,unsigned n){for(unsigned i=0;i<n;i+=2)set16(owned,dst+i,r16(src+i));};
 copy(0xe0,0x10,6);set16(owned,0x16,7);set16(owned,0x18,r16(0x1f4));
 set16(owned,0x1c,r16(0xe6));set16(owned,0x1e,r16(0x1ec));
 const bool encrypted=r32(0x198)!=0;
 if(encrypted){set16(owned,0x20,r16(0x196));set16(owned,0x22,r16(0xc4));copy(0x19c,0x24,80);}
 else{set16(owned,0x20,0);set16(owned,0x22,0);std::fill_n(owned.begin()+0x24,80,uint8_t(0));}
 set16(owned,0x74,1);set16(owned,0x76,1);set16(owned,0x78,r16(0xe6)==1?0:16);set16(owned,0x7a,10);
 std::fill_n(owned.begin()+0x7c,32,uint8_t(0));
 if(api!=0x26)std::fill_n(owned.begin()+0x84,24,uint8_t(0xff));
 set16(owned,0x9c,r16(0x1ee));set16(owned,0x9e,encrypted?1:0);return owned;
}
inline bool exactHeader(const Packet& p){for(unsigned i=0;i<12;++i)if(p[i])return false;return get16(p,12)==0x200&&get16(p,14)==0x48;}
struct Control {
 std::array<uint8_t,6>mac{};std::array<uint8_t,80>keys{};std::array<uint8_t,32>ssidMask{};
 uint16_t field32a=0,channels=0,mode=0,scanMode=0,rate=0,wepMode=0,keyId=0;
 uint16_t flags33a=0,lostLimit=0,lostCounter=0,beaconPeriod=0,wepEnabled=0;
 uint16_t capability3c0=0,field3ce=0;
 // Existing virtual endpoint flags, never physical MMIO or driver pointers.
 uint32_t changed=0;
};
// Native validates each setter separately, ORs all returns and keeps successful
// stores even when another argument is invalid. State !=10 refuses all stores.
// Fields with no software consumers remain retained typed control parameters.
inline uint16_t apply(const Packet& p,uint16_t radioState,Control& c){
 if(!exactHeader(p))return 4;
 if(radioState!=0x10)return 1;
 uint16_t error=0;
 const auto value=[&](unsigned o){return get16(p,o);};
 if(value(0x10)&1)error|=5;else{std::copy_n(p.begin()+0x10,6,c.mac.begin());c.changed|=2;}
 if(value(0x16)>255)error|=5;else c.field32a=value(0x16);
 if(!(value(0x18)&0x7ffe))error|=5;else{c.channels=value(0x18);c.changed|=4;}
 if(value(0x1c)>3)error|=5;else{c.mode=c.scanMode=value(0x1c);c.changed|=8;}
 if(value(0x1e)>2)error|=5;else c.rate=value(0x1e);
 if(value(0x20)>3)error|=5;else{
  c.wepMode=value(0x20);
  c.capability3c0=uint16_t((c.capability3c0&~0x10u)|(c.wepMode?0x10:0));
  c.field3ce=uint16_t((c.field3ce&~0x4000u)|(c.wepMode?0x4000:0));
 }
 if(value(0x22)>3)error|=5;else c.keyId=value(0x22);
 std::copy_n(p.begin()+0x24,80,c.keys.begin());
 if(value(0x74)>1)error|=5;else c.flags33a=uint16_t((c.flags33a&~1u)|(value(0x74)&1));
 if(value(0x76)>1)error|=5;else c.flags33a=uint16_t((c.flags33a&~2u)|((value(0x76)&1)<<1));
 if(value(0x78)>255)error|=5;else{c.lostLimit=value(0x78);c.lostCounter=0;}
 if(value(0x7a)<10)error|=5;else c.beaconPeriod=value(0x7a);
 std::copy_n(p.begin()+0x7c,32,c.ssidMask.begin());
 if(value(0x9c)>1)error|=5;else{
  c.flags33a=uint16_t((c.flags33a&~4u)|((value(0x9c)&1)<<2));
  c.capability3c0=uint16_t((c.capability3c0&~0x20u)|(value(0x9c)?0x20:0));
 }
 if(value(0x9e)>1)error|=5;else c.wepEnabled=value(0x9e);
 return error;
}
} // namespace wmguest::dq9common200
