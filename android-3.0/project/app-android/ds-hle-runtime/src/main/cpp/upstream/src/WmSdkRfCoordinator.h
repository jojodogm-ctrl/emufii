#pragma once
// EXTERNAL candidate: explicit ideal parent-controlled RF, NOT hardware Wifi.
#include "WmSdkRf.h"
#include <algorithm>
#include <memory>
#include <vector>
namespace melonDS::wm_sdk::rf {
class Coordinator {
    struct Slot {bool used=false,done=false,leased=false;uint64_t completedOrdinal=0;bool everAdmitted=false;uint16_t sdkSequence=0xffff;Aggregate aggregate{};NativeResult result{};};
    struct Owner {
        uint64_t token=0,link=1,startOrdinal=0,lastOrder=0,lastSerial=0,lastFrame=0,lastTick=0,round=0,nextAttempt=0;
        Bus::Session generation{};bool claimed=false,poisoned=false,phase209=false,phaseKnown=false,work=false,txBound=false;
        std::array<uint16_t,8> tx{};std::array<Admission,MaxDescriptors> notices{};unsigned noticeCount=0;uint64_t noticeRevision=0;
        unsigned credit=0,budget=0;std::array<Slot,MaxDescriptors> slots{};
    };
    std::array<Owner,8> owners{};
    bool used=false,exhausted=false;uint64_t nextCompleted=1;
    Owner* find(uint64_t t){for(auto& o:owners)if(t&&o.token==t)return &o;return nullptr;}
    const Owner* find(uint64_t t)const{for(const auto& o:owners)if(t&&o.token==t)return &o;return nullptr;}
    static const EndpointView* view(uint64_t t,const std::array<EndpointView,8>& v){for(const auto& e:v)if(t&&e.token==t)return &e;return nullptr;}
    static uint64_t room(const EndpointView& e){return e.parent?e.parent:e.token;}
    std::array<TargetFence,4> targets(uint64_t domain,const std::array<EndpointView,8>& v,bool freeze)const{
        std::array<TargetFence,4> out{};
        for(const auto& e:v)if(e.token&&room(e)==domain&&e.aid<4){
            const auto* o=find(e.token);if(!o||!o->claimed)continue;
            out[e.aid]={e.token,e.mp,o->link,o->startOrdinal+uint64_t(freeze&&!e.mp.epoch)};
        }
        return out;
    }
    bool finish(Slot& s){if(s.done)return true;if(nextCompleted==UINT64_MAX){exhausted=true;return false;}auto r=s.aggregate.takeResult();if(r){s.result=*r;s.done=true;s.completedOrdinal=nextCompleted++;}return s.done;}
    bool roomBusy(uint64_t domain,const std::array<EndpointView,8>& v){
        for(auto& o:owners){const auto* e=view(o.token,v);if(!e||room(*e)!=domain)continue;
            for(auto& s:o.slots)if(s.used&&(s.aggregate.inFlight()||s.done||s.leased))return true;
        }return false;
    }
    void sync(const std::array<EndpointView,8>& v){
        for(auto& o:owners)if(o.token)for(auto& s:o.slots)if(s.used&&!s.done){
            const auto* src=view(o.token,v);
            if(!src||src->mp!=s.aggregate.original().source)s.aggregate.retire(o.token,s.aggregate.original().source);
            const auto frozen=s.aggregate.targets();
            for(unsigned aid=0;aid<4;++aid)if(s.aggregate.pendingMask()&(1u<<aid)){
                const auto& old=frozen[aid];const auto* e=view(old.endpoint,v);const auto* peer=find(old.endpoint);
                if(!e||!peer||peer->link!=old.link){s.aggregate.departed(old);continue;}
                TargetFence actual{e->token,e->mp,peer->link,peer->startOrdinal};
                if(!old.mp.epoch){
                    if(actual.startOrdinal>old.startOrdinal)o.poisoned=true;
                    else s.aggregate.firstStart(actual);
                }else if(actual.mp.epoch&&(actual.mp!=old.mp||actual.startOrdinal!=old.startOrdinal))o.poisoned=true;
                // StopMP alone is NOT evidence of WM association withdrawal.
                // Keep the descriptor pending, never synthesize success from
                // a temporarily empty MP roster or rebind its old target epoch.
            }
            finish(s);
        }
    }
    Response state(const Owner& o,Status status)const{Response r;r.status=status;r.round=o.round;r.credit=uint16_t(o.credit);r.budget=uint16_t(o.budget);return r;}
    Response execute(Owner& parent,const EndpointView& p,const std::array<EndpointView,8>& v,Bus* bus,uint64_t tick){
        if(parent.poisoned)return state(parent,Status::Rejected);
        unsigned associated=0;for(const auto& e:v)if(e.parent==p.token)associated|=1u<<e.aid;
        if(parent.work&&!roomBusy(p.token,v)){
            parent.work=false;
            if(!associated){parent.credit=0;parent.budget=6;}else{parent.credit=std::min(256u,parent.credit+1);parent.budget=6;}
        }
        if(roomBusy(p.token,v))return state(parent,Status::Busy);
        if(!parent.credit||!parent.budget||tick<parent.nextAttempt)return state(parent,Status::Ready);
        if(parent.round==UINT64_MAX||tick>UINT64_MAX-523)return state(parent,Status::Exhausted);
        auto actual=targets(p.token,v,false);uint16_t participants=0;
        for(unsigned aid=1;aid<4;++aid)if(actual[aid].mp.epoch)participants|=uint16_t(1u<<aid);
        if(!bus)return state(parent,Status::Stale);
        struct Pick {Slot* slot;Owner* owner;uint16_t before,after,sdk;bool first;Bus::BatchSend item;};std::vector<Pick> picks;
        std::array<std::array<uint16_t,8>,4> counterPlan{};
        // Native four-priority FIFO, head failure blocks that port until next
        // round; successful selection clears that port's blocked bit.
        for(unsigned aid=0;aid<4;++aid){
            if(aid&&!(participants&(1u<<aid)))continue;
            const auto* e=aid?view(actual[aid].endpoint,v):&p;auto* o=e?find(e->token):nullptr;if(!o)continue;
            if(o->poisoned)return state(parent,Status::Rejected);
            if(!o->txBound)continue;
            counterPlan[aid]=o->tx;
            std::vector<Slot*> q;for(auto& s:o->slots)if(s.used&&!s.done&&!s.leased&&!s.aggregate.inFlight())q.push_back(&s);
            std::stable_sort(q.begin(),q.end(),[](const Slot* a,const Slot* b){const auto& x=a->aggregate.original();const auto& y=b->aggregate.original();return x.priority<y.priority||(x.priority==y.priority&&x.order<y.order);});
            unsigned packed=0,count=0;uint16_t blocked=0;const unsigned capacity=aid?16:120;
            for(auto* s:q){const auto& data=s->aggregate.original();const auto bit=uint16_t(1u<<data.port);if(blocked&bit)continue;blocked|=bit;
                auto mask=s->aggregate.eligible(actual);mask&=aid?1:participants;if(!mask)continue;
                const auto cost=((data.length+1)&~1u)+((data.port&8)?2:0)+(!aid&&uint16_t(mask|1)!=0x7fff?2:0)+(count?2:0);
                if(cost>capacity-packed)continue;
                if(picks.size()==Bus::MaxBatch)return state(parent,Status::Backpressure);
                Bus::BatchSend item;item.source=data.source;item.targets=mask;item.port=data.port;item.bytes=data.bytes;item.length=data.length;item.wire_sequence=data.wire;
                const bool first=!s->everAdmitted;uint16_t before=0,after=0,sdk=s->sdkSequence;
                if((data.port&8)&&first){before=counterPlan[aid][data.port&7];after=uint16_t(before+1);item.wire_sequence=before&0x7fff;sdk=uint16_t(before<<1);counterPlan[aid][data.port&7]=after;}
                picks.push_back({s,o,before,after,sdk,first,item});packed+=cost;++count;blocked&=uint16_t(~bit);
            }
        }
        // The existing medium reserves eight genuine completion slots/source.
        // A native-valid raw aggregate can exceed that. This prototype refuses
        // that unsupported geometry BEFORE publishing anything; it does not
        // reduce the native RF selection or pretend transient backpressure.
        std::array<unsigned,4> perSource{};
        for(const auto& pick:picks)if(++perSource[pick.item.source.aid]>Bus::MaxCompletionsPerEndpoint){parent.poisoned=true;return state(parent,Status::Rejected);}
        for(unsigned aid=0;aid<4;++aid){
            auto* e=aid?view(actual[aid].endpoint,v):&p;auto* o=e?find(e->token):nullptr;
            if(o&&(o->noticeCount+perSource[aid]>MaxDescriptors||o->noticeRevision>UINT64_MAX-perSource[aid]))return state(parent,Status::Backpressure);
        }
        std::array<Bus::BatchSend,Bus::MaxBatch> batch{};for(unsigned i=0;i<picks.size();++i)batch[i]=picks[i].item;
        if(!picks.empty()){
            const auto admitted=bus->sendBatch(batch,picks.size());
            if(admitted.status!=Bus::Status::Ok)return state(parent,Status::Backpressure);
            for(unsigned i=0;i<picks.size();++i){auto& pick=picks[i];auto& slot=*pick.slot;auto& owner=*pick.owner;const auto& msg=admitted.messages[i];
                if(pick.first&&(msg.port&8)&&!slot.aggregate.assignWire(msg.wire_sequence)){parent.poisoned=true;return state(parent,Status::Rejected);}
                if(!slot.aggregate.adopt(msg)){parent.poisoned=true;return state(parent,Status::Rejected);}
                if(pick.first){slot.everAdmitted=true;slot.sdkSequence=pick.sdk;if(msg.port&8)owner.tx[msg.port&7]=pick.after;}
                owner.notices[owner.noticeCount++]={owner.token,++owner.noticeRevision,slot.aggregate.order(),msg.send_id,msg.source,msg.port,msg.targets,msg.wire_sequence,slot.sdkSequence,pick.before,pick.after,pick.first};
            }
        }
        // Explicit ideal RF: every actual MP-started child answers this poll,
        // possibly empty. This fact is NOT any DATA acknowledgment.
        ++parent.round;--parent.budget;if(associated&&participants==associated)--parent.credit;parent.nextAttempt=tick+523;
        auto r=state(parent,Status::Ready);r.participants=participants;r.messages=uint16_t(picks.size());return r;
    }
public:
    bool everUsed()const{return used;}
    bool claimed(uint64_t token)const{const auto* o=find(token);return o&&o->claimed;}
    uint64_t link(uint64_t token)const{const auto* o=find(token);return o?o->link:0;}
    uint64_t startOrdinal(uint64_t token)const{const auto* o=find(token);return o?o->startOrdinal:0;}
    bool clearToStart(uint64_t token)const{const auto* o=find(token);if(!o)return true;for(const auto& s:o->slots)if(s.used)return false;return !o->poisoned&&o->startOrdinal<UINT64_MAX;}
    bool connected(uint64_t token){auto* o=find(token);if(!o)return true;if(o->link==UINT64_MAX)return false;++o->link;return true;}
    void started(uint64_t token,Bus::Session mp){auto* o=find(token);if(!o)return;++o->startOrdinal;o->generation=mp;o->lastOrder=0;o->txBound=false;o->tx={};o->lastSerial=0;o->phaseKnown=false;o->work=false;o->credit=o->budget=0;o->round=o->nextAttempt=0;}
    void disconnected(uint64_t token){
        auto* old=find(token);if(!old)return;
        // Called BEFORE bus.leave for an actual association unlink, not StopMP.
        for(auto& o:owners)if(o.token)for(auto& s:o.slots)if(s.used&&!s.done){
            const auto frozen=s.aggregate.targets();
            for(const auto& t:frozen)if(t.endpoint==token&&t.link==old->link)s.aggregate.departed(t);
            finish(s);
        }
        if(old->link!=UINT64_MAX)++old->link;else old->poisoned=true;
    }
    void leaving(uint64_t token,Bus::Session mp){
        auto* leaving=find(token);if(!leaving)return;
        for(auto& o:owners)if(o.token)for(auto& s:o.slots)if(s.used&&!s.done){s.aggregate.retire(token,mp);finish(s);}
        leaving->generation={};leaving->work=false;leaving->credit=leaving->budget=0;
    }
    bool receipt(uint64_t token,const Bus::Completion& c){auto* o=find(token);if(!o)return false;
        for(auto& s:o->slots)if(s.used&&s.aggregate.ownsTicket(c)){
            if(!s.aggregate.receipt(c)){o->poisoned=true;return true;}
            // A medium RecipientLeft can revoke already copied, un-ACKed tokens
            // for its OTHER targets. Legacy API82 has no duplicate suppression.
            // Fail closed on this unsupported retransmit case, keeping ownership;
            // never reemit a duplicate or invent an API81 failure/success.
            if(c.outcome==Bus::Outcome::Failed&&s.aggregate.pendingMask())o->poisoned=true;
            finish(s);return true;
        }return false;
    }
    Status prepareRetire(uint64_t token,Bus::Session source,const std::array<EndpointView,8>& v){
        auto* own=find(token);const auto* endpoint=view(token,v);if(!own||!endpoint||own->generation!=source)return Status::Stale;
        if(own->poisoned)return Status::Rejected;
        // A planned EndMP never revokes another recipient's copied lease.
        // Drain the WHOLE current room round before leaving the bus.
        for(auto& o:owners){const auto* peer=view(o.token,v);if(!peer||room(*peer)!=room(*endpoint))continue;for(auto& slot:o.slots)if(slot.used&&slot.aggregate.inFlight())return Status::Busy;}
        for(auto& slot:own->slots)if(slot.used&&!slot.done){if(!slot.aggregate.clearNativeMask(0xffff))return Status::Rejected;finish(slot);}
        return Status::Ready;
    }
    void closed(uint64_t token){auto* o=find(token);if(o)*o={};}
    std::optional<Admission> takeAdmission(uint64_t token){
        auto* o=find(token);if(!o||!o->noticeCount)return {};
        auto result=o->notices[0];for(unsigned i=1;i<o->noticeCount;++i)o->notices[i-1]=o->notices[i];o->notices[--o->noticeCount]={};return result;
    }
    Response control(uint64_t token,const Request& q,const std::array<EndpointView,8>& v,Bus* bus,bool enable){
        if(!enable)return {};
        if(exhausted)return {Status::Exhausted};
        if(q.version!=Version||q.contract!=Sdk274RadioContract)return {Status::Rejected};
        const auto* e=view(token,v);if(!e)return {Status::Stale};
        auto* o=find(token);
        if(q.op==Operation::Claim){
            if(o&&o->claimed)return state(*o,Status::Ready);
            if(e->parent||e->mp.epoch)return {Status::Rejected};
            for(const auto& peer:v)if(peer.parent==token)return {Status::Rejected};
            if(!o){for(auto& slot:owners)if(!slot.token){o=&slot;break;}}
            if(!o)return {Status::Exhausted};
            o->token=token;o->claimed=true;used=true;return state(*o,Status::Ready);
        }
        if(!o||!o->claimed)return {Status::Unsupported};
        sync(v);
        if(q.op==Operation::TakeResult){
            for(const auto& s:o->slots)if(s.used&&s.leased)return state(*o,Status::Busy);
            Slot* selected=nullptr;
            for(auto& s:o->slots)if(s.used&&s.done&&!s.leased&&s.result.source==q.source&&(!selected||s.completedOrdinal<selected->completedOrdinal))selected=&s;
            if(selected){selected->leased=true;auto r=state(*o,Status::Ready);r.hasResult=true;r.result=selected->result;r.lease=selected->result.order;return r;}
            return state(*o,o->poisoned?Status::Rejected:Status::Ready);
        }
        if(q.op==Operation::Release){
            for(auto& s:o->slots)if(s.used&&s.leased&&s.result.source==q.source&&s.result.order==q.lease){s={};return state(*o,Status::Ready);}
            return state(*o,Status::Stale);
        }
        if(!e->mp.epoch||q.source!=e->mp||o->generation!=e->mp)return state(*o,Status::Stale);
        if(o->poisoned)return state(*o,Status::Rejected);
        if(q.op==Operation::BindMp){if(o->txBound)return state(*o,Status::Stale);o->tx=q.seeds;o->txBound=true;return state(*o,Status::Ready);}
        if(!o->txBound)return state(*o,Status::Rejected);
        if(q.op==Operation::Offer){
            if(q.offer.wire!=0xffff)return state(*o,Status::Rejected);
            if(q.offer.source!=q.source||q.offer.order<=o->lastOrder)return state(*o,Status::Stale);
            for(auto& s:o->slots)if(!s.used){
                if(q.offer.length>(e->aid?14:116))return state(*o,Status::Rejected);
                const auto frozen=targets(room(*e),v,true);Aggregate next;
                if(!next.bind(token,q.offer,frozen))return state(*o,Status::Rejected);
                s.used=true;s.aggregate=next;o->lastOrder=q.offer.order;return state(*o,Status::Ready);
            }return state(*o,Status::Backpressure);
        }
        if(e->parent||e->aid)return state(*o,Status::Rejected);
        if(q.op==Operation::Cycle){
            // Only actual coalesced internal1C work reaches this operation.
            // GPU209/260 phases run locally while native callback banks are held.
            // Skipped/coalesced alarms add no credits here; no catch-up batch.
            if(!q.serial||q.serial<=o->lastSerial||q.line!=260||q.tick64<o->lastTick||(o->phaseKnown&&q.frame<o->lastFrame))return state(*o,Status::Stale);
            o->phaseKnown=true;o->lastFrame=q.frame;o->lastTick=q.tick64;o->lastSerial=q.serial;o->work=true;
        }else if(q.op==Operation::Advance){if(!o->phaseKnown||q.tick64<o->lastTick)return state(*o,Status::Stale);o->lastTick=q.tick64;}
        else return state(*o,Status::Rejected);
        return execute(*o,*e,v,bus,q.tick64);
    }
};
} // namespace melonDS::wm_sdk::rf
