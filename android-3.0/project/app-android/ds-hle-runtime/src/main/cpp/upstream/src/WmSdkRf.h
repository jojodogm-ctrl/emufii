#pragma once
// Coordinated-RF descriptor ownership. EXTERNAL candidate, no NDS pointers.
#include "WmSdkMessageBus.h"
#include <array>
#include <cstdint>
#include <optional>
namespace melonDS::wm_sdk::rf {
using Bus=wm_prototype::MessageBus;
inline constexpr uint16_t Version=2;
// Finite producer contract, selected only after local loaded-code/owner pins.
inline constexpr uint32_t Sdk274RadioContract=0x274001;
inline constexpr unsigned MaxOwners=4,MaxDescriptors=32;
// Pending owns a carrier RPC; Busy owns no RPC (real tickets/callback bank
// still outstanding). Deferred means another API owns the control lane.
enum class Status:uint8_t {Unsupported,Ready,Pending,Rejected,Stale,Backpressure,Exhausted,Deferred,Busy};
struct TargetFence {uint64_t endpoint=0;Bus::Session mp{};uint64_t link=0,startOrdinal=0;};
struct Offer {
    Bus::Session source{};uint64_t order=0;uint16_t targets=0,port=0,priority=0;
    uint16_t length=0,retryLimit=0,wire=0xffff;
    std::array<uint8_t,512> bytes{};
};
struct NativeResult {
    Bus::Session source{};uint64_t order=0;uint16_t original=0,acknowledged=0,remaining=0,error=0;
    bool cancelled=false;
};
class Aggregate {
    uint64_t sourceEndpoint=0;Offer offer{};std::array<TargetFence,4> frozen{};
    uint16_t remaining=0,acknowledged=0,retries=0;bool bound=false,retired=false,reported=false,attempted=false;
    std::optional<Bus::Message> ticket;
    static bool same(const Bus::Message& a,const Bus::Message& b){
        return a.source==b.source&&a.send_id==b.send_id&&a.sequence==b.sequence&&a.port==b.port
            &&a.targets==b.targets&&a.wire_sequence==b.wire_sequence;
    }
public:
    bool bind(uint64_t endpoint,const Offer& data,const std::array<TargetFence,4>& targets){
        if(bound||!endpoint||!data.order||!data.source.epoch||data.source.aid>=4||data.port>15||data.priority>3
           ||!data.length||data.length>512||!data.targets||data.targets>14
           ||(data.source.aid?data.targets!=1:(data.targets&1)!=0))return false;
        for(unsigned aid=0;aid<4;++aid)if(data.targets&(1u<<aid))
            if(!targets[aid].endpoint||(!targets[aid].mp.epoch&&(!targets[aid].link||!targets[aid].startOrdinal))
               ||(targets[aid].mp.epoch&&targets[aid].mp.aid!=aid))return false;
        sourceEndpoint=endpoint;offer=data;frozen=targets;remaining=data.targets;retries=data.retryLimit;bound=true;return true;
    }
    // Only a target which had not started MP at enqueue may bind its FIRST
    // actual start in this SAME association. An old MP target never rebinds.
    bool firstStart(const TargetFence& actual){
        if(!bound||!actual.mp.epoch)return false;
        const auto aid=actual.mp.aid;if(aid>=4||!(remaining&(1u<<aid)))return false;
        auto& old=frozen[aid];
        if(old.mp.epoch||old.endpoint!=actual.endpoint||old.link!=actual.link
            ||old.startOrdinal!=actual.startOrdinal)return false;
        old=actual;return true;
    }
    const std::array<TargetFence,4>& targets()const{return frozen;}
    uint64_t order()const{return offer.order;}
    const Offer& original()const{return offer;}
    uint16_t pendingMask()const{return remaining;}
    uint16_t realAckMask()const{return acknowledged;}
    bool inFlight()const{return bool(ticket);}
    bool ownsTicket(const Bus::Completion& c)const{return ticket&&same(c.message,*ticket);}
    bool owns(uint64_t endpoint,Bus::Session s)const{return bound&&sourceEndpoint==endpoint&&offer.source==s;}
    uint16_t eligible(const std::array<TargetFence,4>& actual)const{
        if(!bound||retired||ticket||reported)return 0;
        uint16_t mask=0;
        for(unsigned aid=0;aid<4;++aid)if((remaining&(1u<<aid))&&actual[aid].endpoint==frozen[aid].endpoint
            &&actual[aid].mp.epoch&&actual[aid].mp==frozen[aid].mp
            &&actual[aid].link==frozen[aid].link&&actual[aid].startOrdinal==frozen[aid].startOrdinal)mask|=uint16_t(1u<<aid);
        return mask;
    }
    bool clearNativeMask(uint16_t mask){if(!bound||ticket||reported||retired)return false;remaining&=uint16_t(~mask);return true;}
    bool assignWire(uint16_t wire){
        if(!bound||reported||retired||ticket||attempted||offer.port<8||offer.wire!=0xffff||wire>0x7fff)return false;
        offer.wire=wire;return true;
    }
    bool adopt(const Bus::Message& actual){
        if(!bound||retired||reported||ticket||!actual.send_id||actual.source!=offer.source||actual.port!=offer.port
           ||actual.wire_sequence!=offer.wire||!actual.targets||(actual.targets&~remaining))return false;
        ticket=actual;attempted=true;return true;
    }
    bool receipt(const Bus::Completion& actual){
        if(!ticket||!same(actual.message,*ticket)||(actual.acknowledged&~ticket->targets))return false;
        if(actual.outcome==Bus::Outcome::Delivered){
            if(actual.acknowledged!=ticket->targets||actual.reason!=Bus::Reason::None)return false;
        }else if(actual.acknowledged==ticket->targets||actual.reason==Bus::Reason::None)return false;
        acknowledged|=actual.acknowledged;remaining&=uint16_t(~actual.acknowledged);
        if(actual.outcome==Bus::Outcome::Cancelled)retired=true;
        ticket.reset();if(remaining&&retries)--retries;return true;
    }
    bool departed(const TargetFence& old){
        if(!bound)return false;
        bool changed=false;
        for(unsigned aid=0;aid<4;++aid)if((remaining&(1u<<aid))&&old.endpoint==frozen[aid].endpoint&&old.mp==frozen[aid].mp&&old.link==frozen[aid].link&&old.startOrdinal==frozen[aid].startOrdinal){
            remaining&=uint16_t(~(1u<<aid));changed=true;
        }
        return changed; // no ACK invented and no re-add of recycled AIDs
    }
    void retire(uint64_t endpoint,Bus::Session s){if(owns(endpoint,s))retired=true;}
    std::optional<NativeResult> takeResult(){
        if(!bound||reported||ticket)return {};
        const bool rawExpired=attempted&&!(offer.port&8)&&remaining&&!retries;
        if(!retired&&remaining&&!rawExpired)return {};
        reported=true;return NativeResult{offer.source,offer.order,offer.targets,acknowledged,remaining,
            uint16_t(rawExpired?15:0),retired};
    }
};
enum class Operation:uint8_t {Claim,Offer,Cycle,Advance,TakeResult,Release,BindMp,Retire};
// All clocks are supplied by the parent owner. tick64 is the native OS-tick
// domain; frame/line come from the qualified GPU reader, never wall time.
struct Request {
    Operation op=Operation::Claim;uint16_t version=Version;uint32_t contract=Sdk274RadioContract;
    Bus::Session source{};Offer offer{};std::array<uint16_t,8> seeds{};uint64_t serial=0,frame=0,tick64=0,lease=0;uint16_t line=0;
};
struct Response {
    Status status=Status::Unsupported;uint64_t round=0,lease=0;uint16_t participants=0,credit=0,budget=0,messages=0;
    bool hasResult=false;NativeResult result{};
};
struct Admission {
    uint64_t endpoint=0,revision=0,order=0,ticket=0;Bus::Session source{};
    uint16_t port=0,targets=0,wire=0xffff,sdkSequence=0xffff,before=0,after=0;bool first=false;
};
struct EndpointView {uint64_t token=0,parent=0,link=0,startOrdinal=0;uint16_t aid=0;Bus::Session mp{};};
} // namespace melonDS::wm_sdk::rf
