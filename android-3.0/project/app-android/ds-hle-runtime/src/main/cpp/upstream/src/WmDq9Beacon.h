#pragma once
// Exact DQIX native parent09 -> native ScanEx descriptor ->192B carrier codec.
// Pure component only. Radio metadata and ownership must be supplied by a real
// qualified owner/carrier; there are no defaults or fabricated AP/empty scans.
#include "WmDq9Service.h"
#include <optional>
namespace wmguest::dq9beacon {
inline constexpr bool LiveDispatchAllowed=false;
using Bytes=std::vector<uint8_t>;using Mac=std::array<uint8_t,6>;using Carrier=std::array<uint8_t,192>;
enum class Result{Ok,Malformed,NeedsRawBssLane,NoNintendoGameInfo,UnqualifiedNativeCodec,ChannelUnsupported,OwnerMismatch,NoOwnedParent};
struct Metadata {Mac bssid;uint16_t rssiWord,capabilities;};
// Original RadioStart037F8E48 rebuilds the capability word from1, the
// configured preamble bit and WEP mode; it does not reuse captured cap RAM.
inline uint16_t nativeCapabilities(uint16_t flags33a,uint16_t wepMode){return uint16_t(1|((flags33a&4)?0x20:0)|(wepMode?0x10:0));}
struct Native {Result result=Result::Malformed;Bytes bytes;};
inline Result layout(const uint8_t* p,unsigned bytes){
 if(bytes>192)return Result::NeedsRawBssLane;
 if(bytes<64||(bytes&1)||read16(p)*2u!=bytes)return Result::Malformed;
 const unsigned gi=read16(p+0x3c);
 if(gi<16)return Result::NoNintendoGameInfo;
 if(gi>128||bytes!=((64+gi+1)&~1u)||read16(p+0xa)>32)return Result::Malformed;
 if(read16(p+0x40)!=1||read16(p+0x42)!=1||unsigned(p[0x4a])+16!=gi||(p[0x4b]&~7))return Result::UnqualifiedNativeCodec;
 if(read16(p+0x36)<1||read16(p+0x36)>13)return Result::ChannelUnsupported;
 return Result::Ok;
}
inline Native fromParent09(const Bytes& q,const Metadata& m){
 if(q.size()<78||read16(q.data()+12)!=9||q.size()!=16+2u*read16(q.data()+14))return{};
 for(unsigned i=0;i<12;++i)if(q[i])return{};
 const unsigned gi=read16(q.data()+0x3c);
 if(gi<16||gi>128||q.size()!=62+((gi+1)&~1u)||read16(q.data()+16)!=32)return{};
 // API8 produces these exact PHY/IE control parameters. No SDK400/402 codec
 // or admission is selected by a marker or an arbitrary matching GI header.
 if(read16(q.data()+0x34)!=2||read16(q.data()+0x38)!=3||read16(q.data()+0x3a)!=3)return{Result::UnqualifiedNativeCodec,{}};
 Bytes b((64+gi+1)&~1u,0);put16(b.data(),uint16_t(b.size()/2));put16(b.data()+2,m.rssiWord);
 std::copy(m.bssid.begin(),m.bssid.end(),b.begin()+4);put16(b.data()+0xa,32);std::copy_n(q.begin()+18,32,b.begin()+12);
 put16(b.data()+0x2c,m.capabilities);put16(b.data()+0x2e,3);put16(b.data()+0x30,3);
 put16(b.data()+0x32,read16(q.data()+0x32));put16(b.data()+0x34,2);put16(b.data()+0x36,read16(q.data()+0x36));
 put16(b.data()+0x3c,uint16_t(gi));std::copy_n(q.begin()+0x3e,gi,b.begin()+0x40);
 const auto r=layout(b.data(),unsigned(b.size()));return{r,r==Result::Ok?std::move(b):Bytes{}};
}
struct Packed {Result result=Result::Malformed;Carrier bytes{};};
inline Packed pack(const Bytes& b,const Mac& actualEndpointMac){
 const auto r=layout(b.data(),unsigned(b.size()));if(r!=Result::Ok)return{r,{}};
 if(!std::equal(actualEndpointMac.begin(),actualEndpointMac.end(),b.begin()+4))return{Result::OwnerMismatch,{}};
 Packed p;p.result=Result::Ok;std::copy(b.begin(),b.end(),p.bytes.begin());return p;
}
inline Native unpack(uint64_t actualParentToken,const Carrier& b,const Mac& actualParentMac){
 if(!actualParentToken)return{Result::NoOwnedParent,{}};
 const unsigned bytes=read16(b.data())*2u;if(bytes>192)return{Result::NeedsRawBssLane,{}};
 const auto r=layout(b.data(),bytes);if(r!=Result::Ok)return{r,{}};
 if(!std::equal(actualParentMac.begin(),actualParentMac.end(),b.begin()+4))return{Result::OwnerMismatch,{}};
 return{Result::Ok,Bytes(b.begin(),b.begin()+bytes)};
}
} // namespace wmguest::dq9beacon
