// Independently written, bounded in-process discovery/association model.
// No guest pointers, NDS access, radio timing, or network backend.
#ifndef MELONDS_WM_SDK_SESSION_H
#define MELONDS_WM_SDK_SESSION_H
#include <algorithm>
#include <deque>
#include <array>
#include <cstdint>
#include <mutex>
#include "WmSdkTransport.h"
#include "WmSdkRfCoordinator.h"
#include "WmSdkNativeMpCoordinator.h"

namespace melonDS::wm_sdk {
class SessionRegistry final : public Transport {
public:
    using Bus = wm_prototype::MessageBus;
    static constexpr unsigned MaxSavedPlayers = 8;
private:
    friend class snapshot::RegistryCodec;
    struct Endpoint {
        Token token = 0, parent = 0;
        Mac mac{};
        Bss bss{};
        bool advertising = false, parentNotified = false, childNotified = false, fault = false;
        std::uint16_t maxChildren = 0, aid = 0;
        std::uint64_t nativeAdvertisement = 0; // actual admitted identity/interval generation
        std::deque<Bss> beacons;
        std::uint32_t beaconSeq = 0;
        std::array<Event, 16> events{};
        unsigned count = 0;
        unsigned medium = 8;
        Bus::Session mp{};
        Token mpDomain = 0;
        std::uint16_t departedAids = 0; // Disclosed peers unlinked in this parent MP epoch.
        std::uint64_t frame = 0;
        bool frameKnown = false;
        SavedRoomResult saved{};
        // Fixed, endpoint-generation-owned retention for one opt-in send.
        // Single terminal-send snapshots remain unsupported. Bulk retirement
        // below is preserved by the registry's explicit RCP1 extension.
        Bus::Message terminalSend{};
        Bus::CompletionResult terminalCompletion{};
        bool retainReceipts = false;
        std::array<Bus::Completion,MaxStopMpReceipts> retired{};
        unsigned retiredCount = 0;
    };
    struct SavedRoom {
        Token owner = 0;
        SavedRoomOffer offer{};
        std::array<Token,MaxSavedPlayers> seats{};
        std::array<unsigned,MaxSavedPlayers> aids{}; // actual validated per-seat offers
        SavedRoomState state = SavedRoomState::Pending;
        SavedRoomReason reason = SavedRoomReason::None;
    };
    std::mutex mutex;
    // Namespace admission gate. Packet adapters must dispatch through
    // dispatchInIncarnation; bare Transport calls are trusted owner calls.
    std::mutex incarnationMutex;
    std::uint64_t transportIncarnation = 1;
    std::array<Endpoint, 8> endpoints{};
    // One bus per parent slot; never reconstruct on reuse (epochs must not repeat).
    std::array<Bus, 8> media{};
    Token nextToken = 1;
    std::array<SavedRoom,8> savedRooms{};
    std::uint64_t lastSavedEpoch = 0; // bounded replay protection, never reset
    const bool frameDelivery;
    const bool rfEnabled;
    const bool nativeMpEnabled;
    const native_mp::lifecycle::Options nativeLifecycleOptions;
    std::unique_ptr<native_mp::Coordinator> nativeRadio;
    std::unique_ptr<rf::Coordinator> radio;

    // Capacity is independent of admission: only reviewed profile validators
    // may authorize a roster, and every array index/AID stays within the bus.
    static bool validSavedOffer(const SavedRoomOffer& o) {
        return o.players >= 2 && o.players <= MaxSavedPlayers &&
            o.seat >= 1 && o.seat <= o.players && o.savedAid < MaxSavedPlayers && saved_room::valid(o);
    }
    static unsigned savedAidForSeat(const SavedRoomOffer& base, unsigned seat) {
        if (!validSavedOffer(base) || seat < 1 || seat > base.players) return MaxSavedPlayers;
        auto o = base; o.seat = seat;
        // Recover the exact pinned mapping through the profile validator. Do
        // not index MPDS's 3x4 table using another profile's player count.
        for (unsigned aid = 0; aid < MaxSavedPlayers; ++aid) {
            o.savedAid = aid;
            if (validSavedOffer(o)) return aid;
        }
        return MaxSavedPlayers; // legacy snapshot reconstruction fails closed
    }
    Endpoint* find(Token t) {
        if (t) for (auto& e : endpoints) if (e.token == t) return &e;
        return nullptr;
    }
    bool reserved(const Endpoint& e) const {
        return e.saved.room || savedRooms[&e-endpoints.data()].owner;
    }
    static bool pristine(const Endpoint& e) {
        return !e.parent && !e.advertising && !e.fault && !e.count && e.medium == 8
            && !e.retainReceipts && !e.retiredCount;
    }
    void rejectSaved(Token room, SavedRoomReason reason) {
        auto* owner = find(room);
        if (owner) {
            auto& r = savedRooms[owner-endpoints.data()];
            if (r.owner == room) { r.state = SavedRoomState::Rejected; r.reason = reason; }
        }
        for (auto& e : endpoints) if (e.token && e.saved.room == room) {
            stopMpLocked(e);
            e.parent = 0; e.aid = 0;
            e.saved.state = SavedRoomState::Rejected; e.saved.reason = reason;
            e.saved.members = 0; e.saved.session = {};
        }
    }
    static void push(Endpoint& e, const Event& event) {
        // Teardown cannot silently lose a notification. A consumer encountering
        // this fault must stop the experiment; admission checks prevent it.
        if (e.count == e.events.size()) e.fault = true;
        else e.events[e.count++] = event;
    }
    static void purge(Endpoint& e, Token peer) {
        unsigned n = 0;
        for (unsigned i = 0; i < e.count; ++i)
            if (e.events[i].peer != peer) e.events[n++] = e.events[i];
        e.count = n;
    }
    void unlink(Endpoint& child, bool notifyParent, bool notifyChild, std::uint16_t reason) {
        auto* parent = find(child.parent);
        if(nativeRadio&&parent&&notifyParent&&child.parentNotified&&!parent->fault
           &&(parent->count<parent->events.size()
              ||std::any_of(parent->events.begin(),parent->events.begin()+parent->count,
                            [&](const Event& event){return event.peer==child.token;})))
            nativeRadio->recordSm64VsWithdrawal(parent->token,parent->mp,child.token,child.mp,child.aid);
        if(radio)radio->disconnected(child.token);
        if(nativeRadio){
            if(parent)nativeRadio->retireDqManagementOnUnlink(child.token,nativeViewsLocked(),transportIncarnation);
            nativeRadio->disconnected(child.token);
        }
        stopMpLocked(child);
        if (parent) {
            purge(*parent, child.token);
            purge(child, parent->token);
            if (notifyParent && child.parentNotified) {
                if (parent->mp.epoch) parent->departedAids |= std::uint16_t(1u << child.aid);
                push(*parent, {Event::Kind::Disconnected, child.token, true, child.aid, reason, child.mac, {}, {}});
            }
            if (notifyChild)
                push(child, {child.childNotified ? Event::Kind::Disconnected : Event::Kind::ConnectFailed,
                             parent->token, false, child.aid, reason, parent->mac, {}, {}});
        }
        child.parent = 0;
        child.aid = 0;
        child.parentNotified = child.childNotified = false;
    }
    void stopMpLocked(Endpoint& e) {
        if (e.medium >= media.size()) return;
        auto& bus = media[e.medium];
        if(radio)radio->leaving(e.token,e.mp);
        if(nativeRadio)nativeRadio->leaving(e.token,e.mp);
        bus.leave(e.mp);
        // Drain ALL retired bus credits as before. Only an explicitly armed
        // send keeps its exact terminal result, including failure/cancellation;
        // leave does not convert an unacknowledged send into Delivered.
        for (;;) {
            const auto result = bus.poll_completion(e.mp);
            if (result.status != Bus::Status::Ok) break;
            if(radio&&radio->receipt(e.token,result.completion))continue;
            if(e.retainReceipts) {
                if(e.retiredCount==e.retired.size())e.fault=true;
                else e.retired[e.retiredCount++]=result.completion;
            } else if (isTerminal(e, result.completion.message)) e.terminalCompletion = result;
        }
        e.mp = {}; e.medium = 8; e.mpDomain = 0; e.departedAids = 0;
    }
    static bool isTerminal(const Endpoint& e, const Bus::Message& message) {
        return e.terminalSend.send_id && e.terminalSend.send_id == message.send_id &&
            e.terminalSend.source == message.source;
    }
    static void clearTerminal(Endpoint& e) {
        e.terminalSend = {}; e.terminalCompletion = {};
    }
    Bus::SendResult sendLocked(Endpoint* e, unsigned mask, unsigned port,
        const std::array<std::uint8_t,512>& data, unsigned length, Bus::Sequence wireSequence, bool block=false) {
        if (!e || e->medium >= media.size() || (radio&&radio->claimed(e->token)) || (nativeRadio&&nativeRadio->claimed(e->token))) return {Bus::Status::SourceNotReady,{}};
        if (frameDelivery && (!e->frameKnown || e->frame == UINT64_MAX))
            return {Bus::Status::SourceNotReady,{}};
        // Opt-in HLE model: immutable sends become eligible in the next
        // emulated frame, not immediately according to host thread scheduling.
        if(block)return media[e->medium].send_block(e->mp,mask,data,length,frameDelivery ? e->frame+1 : 0);
        return media[e->medium].send(e->mp, mask, port, data, length, wireSequence,
                                    frameDelivery ? e->frame+1 : 0);
    }
    std::array<rf::EndpointView,8> rfViewsLocked()const {
        std::array<rf::EndpointView,8> v{};
        for(unsigned i=0;i<endpoints.size();++i){const auto& e=endpoints[i];v[i]={e.token,e.parent,radio?radio->link(e.token):0,radio?radio->startOrdinal(e.token):0,e.aid,e.mp};}
        return v;
    }
    void rfDrainLocked(){
        if(!radio)return;
        for(auto& e:endpoints)if(e.token&&radio->claimed(e.token)&&e.medium<media.size()){
            for(;;){auto r=media[e.medium].poll_completion(e.mp);if(r.status!=Bus::Status::Ok)break;
                if(!radio->receipt(e.token,r.completion))e.fault=true;
            }
        }
    }
public:
    explicit SessionRegistry(bool clocked = false,bool coordinatedRf=false,bool nativeMp=false,native_mp::lifecycle::Options lifecycle={})
        : frameDelivery(clocked),rfEnabled(coordinatedRf),nativeMpEnabled(nativeMp),nativeLifecycleOptions(lifecycle) {}
    std::array<native_mp::EndpointView,8> nativeViewsLocked() const {
        std::array<native_mp::EndpointView,8> v{};
        for(unsigned i=0;i<endpoints.size();++i){const auto& e=endpoints[i];
            v[i]={e.token,e.parent,nativeRadio?nativeRadio->link(e.token):0,nativeRadio?nativeRadio->startOrdinal(e.token):0,e.aid,e.mp,e.mac,{},{}};
            const Endpoint* parent=&e;
            if(e.parent){parent=nullptr;for(const auto& p:endpoints)if(p.token==e.parent)parent=&p;}
            if(parent&&parent->advertising){std::copy_n(parent->bss.begin()+4,6,v[i].bssid.begin());v[i].channel=get16(parent->bss.data()+0x36);}
            v[i].advertisement=e.nativeAdvertisement;v[i].advertising=e.advertising;v[i].beaconIntervalTu=e.advertising?get16(e.bss.data()+0x32):0;
        }return v;
    }
    bool nativeMpSnapshotUnsupported() const{return nativeRadio&&nativeRadio->everUsed();}
    std::optional<native_mp::Admission> takeNativeMpAdmission(Token t) override {
        std::lock_guard<std::mutex> lock(mutex);return nativeRadio?nativeRadio->takeAdmission(t):std::nullopt;
    }
    native_mp::Response pollNativeMpControl(Token t,const native_mp::Request& q,std::uint64_t) override {
        std::lock_guard<std::mutex> lock(mutex);
        if(!nativeMpEnabled)return {};
        auto* e=find(t);if(!e||reserved(*e)||e->fault||(radio&&radio->claimed(t)))return {native_mp::Status::Rejected};
        if(q.op==native_mp::Operation::Claim&&(e->parent||e->advertising||e->count||e->retiredCount||e->terminalSend.send_id||e->retainReceipts))return {native_mp::Status::Rejected};
        if(!nativeRadio)nativeRadio=std::make_unique<native_mp::Coordinator>(nativeLifecycleOptions);
        auto* bus=e->medium<media.size()?&media[e->medium]:nullptr;
        if(q.op==native_mp::Operation::EndParent&&e->count)return {native_mp::Status::Rejected};
        auto value=nativeRadio->control(t,q,nativeViewsLocked(),bus,true,transportIncarnation);
        // Retire is an actual lifecycle operation only after the original
        // native control, owned banks and genuine admission notices drain.
        if(q.op==native_mp::Operation::Retire&&value.status==native_mp::Status::Ready)stopMpLocked(*e);
        if(q.op==native_mp::Operation::EndParent&&value.status==native_mp::Status::Ready){e->advertising=false;e->bss={};e->maxChildren=0;}
        return value;
    }
    native_mp::lifecycle::Reply pollNativeMpLifecycle(Token t,const native_mp::lifecycle::Request&q,std::uint64_t) {
        std::lock_guard<std::mutex> lock(mutex);
        if(!nativeMpEnabled||!nativeLifecycleOptions.enabled)return {};
        auto*e=find(t);if(!e||reserved(*e)||e->fault||!nativeRadio||(radio&&radio->claimed(t)))return {native_mp::Status::Rejected};
        if(q.operation==native_mp::lifecycle::Operation::ResetStoppedEmptyChild&&e->count)
            return {native_mp::Status::Pending};
        auto result=nativeRadio->lifecycleControl(t,q,nativeViewsLocked(),transportIncarnation);
        if(result.work)result.work->pendingEvents=uint16_t(e->count);
        // ONLY the final authenticated operation may remove the old MP. The
        // StopIngress and Quiescence operations do not call stopMpLocked.
        if(q.operation==native_mp::lifecycle::Operation::Retire&&result.status==native_mp::Status::Ready){
            if(!result.retired||!result.quiet||!result.stopped||result.retired->quiet.stopped.invocation.binding.before.mp!=e->mp)return {native_mp::Status::Rejected};
            stopMpLocked(*e);
        }
        return result;
    }
    bool rfSnapshotUnsupported()const{return radio&&radio->everUsed();}
    std::optional<rf::Admission> takeRfAdmission(Token t) override {
        std::lock_guard<std::mutex> lock(mutex);return radio?radio->takeAdmission(t):std::nullopt;
    }
    rf::Response pollRfControl(Token t,const rf::Request& q,std::uint64_t) override {
        std::lock_guard<std::mutex> lock(mutex);
        if(!rfEnabled)return {};
        auto* e=find(t);if(!e||reserved(*e)||e->fault)return {rf::Status::Rejected};
        if(nativeRadio&&nativeRadio->claimed(t))return {rf::Status::Rejected};
        if(!radio)radio=std::make_unique<rf::Coordinator>();
        rfDrainLocked();
        if(q.op==rf::Operation::Retire){
            if(q.version!=rf::Version||q.contract!=rf::Sdk274RadioContract)return {rf::Status::Rejected};
            const auto status=radio->prepareRetire(t,q.source,rfViewsLocked());if(status==rf::Status::Ready)stopMpLocked(*e);return {status};
        }
        auto* bus=e->medium<media.size()?&media[e->medium]:nullptr;
        return radio->control(t,q,rfViewsLocked(),bus,true);
    }
    class SnapshotQuiescence {
        friend class SessionRegistry;
        SessionRegistry* owner;
        std::unique_lock<std::mutex> admission, state;
        explicit SnapshotQuiescence(SessionRegistry& r)
            : owner(&r), admission(r.incarnationMutex), state(r.mutex) {}
    public:
        SnapshotQuiescence(SnapshotQuiescence&&) = default;
        SnapshotQuiescence& operator=(SnapshotQuiescence&&) = delete;
        SnapshotQuiescence(const SnapshotQuiescence&) = delete;
    };
    // Caller must park ALL owner threads at the coordinated semantic cut first.
    // This guard freezes this registry only, not core state or broker IO/queues.
    // Same-thread lexical lifetime; do not call normal registry methods inside.
    SnapshotQuiescence quiesceForSnapshot() { return SnapshotQuiescence(*this); }
    bool supportsMediumSnapshot() const override { return !rfEnabled && !nativeMpEnabled; }
    snapshot::Status exportSnapshot(const SnapshotQuiescence&, snapshot::Bytes&);
    snapshot::Status importSnapshot(const SnapshotQuiescence&, const snapshot::Bytes&, std::uint64_t freshIncarnation);
    static snapshot::Status validateSnapshot(const snapshot::Bytes&);
    std::uint64_t incarnation() {
        std::lock_guard<std::mutex> lock(incarnationMutex); return transportIncarnation;
    }
    // Bind an adapter's queued work to the incarnation at admission. The check
    // and complete operation share the import gate, so an old packet cannot
    // pass a check before restore and execute afterward. No nested dispatch,
    // incarnation query or snapshot acquisition inside action.
    template<class F> bool dispatchInIncarnation(std::uint64_t expected, F&& action) {
        std::lock_guard<std::mutex> lock(incarnationMutex);
        if (!expected || expected != transportIncarnation) return false;
        action(*this); return true;
    }
    SavedRoomResult lookupSavedRoom(Token t, const SavedRoomOffer& offer) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if (!e) return {SavedRoomState::Rejected, SavedRoomReason::InvalidEndpoint};
        if (!validSavedOffer(offer)) return {SavedRoomState::Rejected, SavedRoomReason::InvalidOffer};
        if (reserved(*e) || !pristine(*e)) return {SavedRoomState::Rejected, SavedRoomReason::Busy};
        for (const auto& r : savedRooms) if (r.owner && r.offer.epoch == offer.epoch) {
            if (!saved_room::matches(r.offer, offer)) return {SavedRoomState::Rejected, SavedRoomReason::Mismatch};
            if (r.state == SavedRoomState::Rejected) return {SavedRoomState::Rejected, r.reason};
            if (r.state == SavedRoomState::Ready) return {SavedRoomState::Rejected, SavedRoomReason::Duplicate};
            return {SavedRoomState::Pending, SavedRoomReason::None,
                r.seats[0] == r.owner ? r.owner : 0, offer.epoch};
        }
        if (offer.epoch <= lastSavedEpoch) return {SavedRoomState::Rejected, SavedRoomReason::Stale};
        return {SavedRoomState::Pending, SavedRoomReason::None, 0, offer.epoch};
    }
    SavedRoomResult adoptSavedRoom(Token t, Token room, const SavedRoomOffer& offer) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t); auto* owner = find(room);
        if (!e || !owner) return {SavedRoomState::Rejected, SavedRoomReason::InvalidEndpoint};
        if (e->saved.room) {
            rejectSaved(e->saved.room, SavedRoomReason::Duplicate);
            return e->saved;
        }
        auto& r = savedRooms[owner-endpoints.data()];
        // A parent cannot also be a seat in another pending/admitted room.
        if ((owner->saved.room && owner->saved.room != room) ||
            (savedRooms[e-endpoints.data()].owner && t != room))
            return {SavedRoomState::Rejected, SavedRoomReason::Busy};
        if (owner->saved.room == room && owner->saved.state == SavedRoomState::Rejected)
            return {SavedRoomState::Rejected, owner->saved.reason, room, owner->saved.epoch};
        if (r.owner && r.state == SavedRoomState::Rejected)
            return {SavedRoomState::Rejected, r.reason, room, r.offer.epoch};
        if (!pristine(*e) || (!r.owner && !pristine(*owner))) {
            if (r.owner) rejectSaved(room, SavedRoomReason::Busy);
            return {SavedRoomState::Rejected, SavedRoomReason::Busy};
        }
        if (!validSavedOffer(offer) || ((t == room) != (offer.seat == 1))) {
            e->saved = {SavedRoomState::Rejected, SavedRoomReason::InvalidOffer, room, offer.epoch};
            if (r.owner) rejectSaved(room, SavedRoomReason::InvalidOffer);
            return e->saved;
        }
        if (!r.owner) {
            if (offer.epoch <= lastSavedEpoch) {
                e->saved = {SavedRoomState::Rejected, SavedRoomReason::Stale, room, offer.epoch};
                return e->saved;
            }
            lastSavedEpoch = offer.epoch;
            r = {}; r.owner = room; r.offer = offer;
        }
        e->saved = {SavedRoomState::Pending, SavedRoomReason::None, room, offer.epoch};
        if (!saved_room::matches(r.offer, offer)) {
            rejectSaved(room, SavedRoomReason::Mismatch); return e->saved;
        }
        if (r.state != SavedRoomState::Pending || r.seats[offer.seat-1]) {
            rejectSaved(room, SavedRoomReason::Duplicate); return e->saved;
        }
        r.seats[offer.seat-1] = t;
        r.aids[offer.seat-1] = offer.savedAid;
        for (unsigned i=0; i<offer.players; ++i) if (!r.seats[i]) return e->saved;
        // Complete real roster under one registry lock. No Connected events:
        // transport membership is not evidence that any guest callback occurred.
        const auto medium = static_cast<unsigned>(owner-endpoints.data());
        for (unsigned i=0; i<offer.players; ++i) {
            auto* peer = find(r.seats[i]);
            if (!peer || !pristine(*peer)) {
                rejectSaved(room, SavedRoomReason::Disconnected); return e->saved;
            }
            auto joined = media[medium].join(r.aids[i]);
            if (joined.status != Bus::Status::Ok) {
                rejectSaved(room, SavedRoomReason::Capacity); return e->saved;
            }
            clearTerminal(*peer);
            peer->medium = medium; peer->mp = joined.session; peer->mpDomain = room;
        }
        for (unsigned i=0; i<offer.players; ++i) {
            auto& peer = *find(r.seats[i]);
            peer.parent = i ? room : 0; peer.aid = peer.mp.aid;
            media[medium].make_ready(peer.mp);
            peer.saved = {SavedRoomState::Ready, SavedRoomReason::None, room, offer.epoch,
                static_cast<std::uint16_t>((1u << offer.players)-1), peer.mp};
        }
        r.state = SavedRoomState::Ready;
        return e->saved;
    }
    SavedRoomResult pollSavedRoom(Token t) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        return e ? e->saved : SavedRoomResult{SavedRoomState::Rejected, SavedRoomReason::InvalidEndpoint};
    }
    bool advanceFrame(Token t, std::uint64_t frame) override {
        if (!frameDelivery) return true;
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if (!e || (e->frameKnown && frame < e->frame)) return false;
        e->frame = frame; e->frameKnown = true;
        return true;
    }
    Token open(const Mac& mac) override {
        std::lock_guard<std::mutex> lock(mutex);
        for (const auto& e : endpoints) if (e.token && e.mac == mac) return 0;
        if (!nextToken) return 0; // never recycle an exhausted generation
        for (auto& e : endpoints) if (!e.token) {
            e = {}; e.mac = mac; e.token = nextToken++;
            return e.token;
        }
        return 0;
    }
    void close(Token t) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if (!e) return;
        if (reserved(*e)) rejectSaved(e->saved.room ? e->saved.room : t, SavedRoomReason::Disconnected);
        savedRooms[e-endpoints.data()] = {};
        stopMpLocked(*e);
        if (e->parent) unlink(*e, true, false, 3);
        for (auto& c : endpoints) if (c.parent == t) unlink(c, false, true, 3);
        if(radio)radio->closed(t);
        if(nativeRadio)nativeRadio->closed(t);
        *e = {};
    }
    Bus::SessionResult startMp(Token t) override { return *tryStartMp(t,true); }
    std::optional<Bus::SessionResult> tryStartMp(Token t,bool admit) {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if (!e || reserved(*e) || e->fault || e->retiredCount || e->medium < media.size()) return Bus::SessionResult{};
        auto* parent = e->parent ? find(e->parent) : e;
        if (!parent || !parent->advertising || (e->parent && !e->childNotified)) return Bus::SessionResult{};
        if(radio&&!radio->clearToStart(t))return Bus::SessionResult{};
        if(nativeRadio&&!nativeRadio->clearToStart(t))return Bus::SessionResult{};
        if(!admit)return std::nullopt;
        const unsigned medium = static_cast<unsigned>(parent-endpoints.data());
        auto result = media[medium].join(e->parent ? e->aid : 0);
        if (result.status != Bus::Status::Ok) return result;
        clearTerminal(*e);
        e->medium = medium; e->mp = result.session; e->mpDomain = parent->token;
        media[medium].make_ready(e->mp);
        if(radio)radio->started(t,e->mp);
        if(nativeRadio)nativeRadio->started(t,e->mp);
        return result;
    }
    void stopMp(Token t) override {
        std::lock_guard<std::mutex> lock(mutex);
        if (auto* e = find(t)) {
            clearTerminal(*e); // Explicit owner reset also clears a retired receipt.
            if (reserved(*e)) rejectSaved(e->saved.room ? e->saved.room : t, SavedRoomReason::Disconnected);
            else stopMpLocked(*e);
            // Explicit legacy Stop deliberately discards its own receipts.
            // Retention protects involuntary unlink, not this reset contract.
            e->retiredCount=0;e->retired={};
        }
    }
    bool enableReceiptRetention(Token t) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e=find(t);
        if(!e || reserved(*e) || e->fault || e->medium<media.size() || e->terminalSend.send_id)return false;
        e->retainReceipts=true;return true;
    }
    std::optional<std::vector<Bus::Completion>> stopMpWithReceipts(Token t) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        // Saved-cohort rejection affects other owners too; unsupported here.
        if (!e || reserved(*e) || e->fault) return std::nullopt;
        static_assert(Bus::MaxCompletionsPerEndpoint + 1 <= MaxStopMpReceipts,
                      "stop receipts exceed owner bound");
        if((radio&&radio->claimed(t))||(nativeRadio&&nativeRadio->claimed(t))){
            stopMpLocked(*e);clearTerminal(*e);return std::vector<Bus::Completion>{};
        }
        std::vector<Bus::Completion> receipts;
        // Allocate before any mutation. Bus capacity plus one retained terminal
        // receipt bounds every push, including completions made ready by leave.
        receipts.reserve(MaxStopMpReceipts);
        for(unsigned i=0;i<e->retiredCount;++i)receipts.push_back(e->retired[i]);
        if (e->terminalCompletion.status == Bus::Status::Ok)
            receipts.push_back(e->terminalCompletion.completion);
        if (e->medium < media.size()) {
            auto& bus = media[e->medium];
            bus.leave(e->mp);
            for (;;) {
                const auto result = bus.poll_completion(e->mp);
                if (result.status != Bus::Status::Ok) break;
                receipts.push_back(result.completion);
            }
            e->mp = {}; e->medium = 8; e->mpDomain = 0; e->departedAids = 0;
        }
        clearTerminal(*e);
        e->retiredCount=0;e->retired={};
        return receipts;
    }
    // Participation is independent of whether a peer has sent application data.
    std::optional<std::uint16_t> mpReadyMask(Token t, Bus::Session expected) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e=find(t);
        if(!e || !expected.epoch || e->medium>=media.size() || e->mp!=expected)return std::nullopt;
        std::uint16_t mask=0;
        for(const auto& peer:endpoints)
            if(peer.token && peer.token!=t && peer.medium==e->medium && peer.mpDomain==e->mpDomain
               && peer.mp.epoch && (!e->mp.aid || !peer.mp.aid))mask|=std::uint16_t(1u<<peer.mp.aid);
        return mask;
    }
    // Read-only broker fence. A delayed packet must never be submitted using
    // the endpoint's NEW current epoch after a stop/restart on the same socket.
    Bus::SessionResult currentMp(Token t) {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e=find(t);
        if(!e || e->medium>=media.size())return {Bus::Status::SourceNotReady,{}};
        return {Bus::Status::Ok,e->mp};
    }
    struct MpIdentity { Token domain=0; Bus::Session session{}; };
    std::optional<MpIdentity> currentMpIdentity(Token t) {
        std::lock_guard<std::mutex> lock(mutex);auto* e=find(t);
        if(!e||e->medium>=media.size())return std::nullopt;
        return MpIdentity{e->mpDomain,e->mp};
    }
    struct AssociationIdentity {Token domain=0;unsigned aid=0;};
    std::optional<AssociationIdentity> associationIdentity(Token t){
        std::lock_guard<std::mutex> lock(mutex);auto* e=find(t);
        if(!e||(!e->parent&&!e->advertising))return std::nullopt;
        return AssociationIdentity{e->parent?e->parent:e->token,e->parent?unsigned(e->aid):0};
    }
    struct RetainedRecipientFence {
        Token domain=0;
        std::array<Token,Bus::EndpointCount> peers{};
        bool retired=false;
    };
    // Ordinary wire Send owns an identity before bus admission. Bind the
    // disclosed associations now, even when the source uses legacy Stop.
    // A just-unlinked AID can still be present in the owner's native bitmap.
    std::optional<RetainedRecipientFence> captureRetainedRecipients(Token t,const Bus::Message& message){
        std::lock_guard<std::mutex> lock(mutex);
        const auto* source=find(t);
        constexpr unsigned targetMask=(1u<<Bus::EndpointCount)-1;
        if(!source||reserved(*source)||!source->mp.epoch||source->mp!=message.source
            ||!source->mpDomain||!message.targets||(message.targets&~targetMask))return std::nullopt;
        RetainedRecipientFence fence;fence.domain=source->mpDomain;
        if(source->mp.aid){
            if(message.targets!=1||!source->childNotified||source->parent!=fence.domain)return std::nullopt;
            fence.peers[0]=source->parent;
        }else{
            if(message.targets&1u)return std::nullopt;
            fence.retired=(message.targets&source->departedAids)!=0;
            for(const auto& peer:endpoints)if(peer.parent==fence.domain&&peer.parentNotified&&
                (message.targets&(1u<<peer.aid)))fence.peers[peer.aid]=peer.token;
        }
        if(!fence.retired&&std::none_of(fence.peers.begin(),fence.peers.end(),[](Token peer){return peer!=0;}))return std::nullopt;
        return fence;
    }
    // Run at the acknowledged unlink/close boundary before an association can
    // be reused. MP epochs alone cannot establish that an association left.
    void retireDepartedRecipients(RetainedRecipientFence& fence){
        if(fence.retired)return;
        std::lock_guard<std::mutex> lock(mutex);
        for(unsigned aid=0;aid<fence.peers.size();++aid){
            if(!fence.peers[aid])continue;
            const auto* peer=find(fence.peers[aid]);
            if(!peer||(aid?(peer->parent!=fence.domain||peer->aid!=aid):!peer->advertising)){
                fence.retired=true;return;
            }
        }
    }
    Token associationDomain(Token t) {
        std::lock_guard<std::mutex> lock(mutex);auto* e=find(t);
        return e?(e->parent?e->parent:e->token):0;
    }
    bool liveReceiptSessions(Token t,Token domain,const Bus::DeliveryToken& receipt) {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e=find(t);
        if(!e || e->medium>=media.size() || e->mpDomain!=domain || e->mp!=receipt.recipient)return false;
        for(const auto& source:endpoints)
            if(source.token && source.medium==e->medium && source.mpDomain==domain && source.mp==receipt.source)return true;
        return false;
    }
    Bus::SendResult send(Token t, unsigned mask, unsigned port, const std::array<std::uint8_t,512>& data,
                         unsigned length, Bus::Sequence wireSequence = 0xffff) override {
        std::lock_guard<std::mutex> lock(mutex);
        return sendLocked(find(t), mask, port, data, length, wireSequence);
    }
    Bus::SendResult sendBlock(Token t,unsigned mask,const std::array<std::uint8_t,512>& data,unsigned length) override {
        std::lock_guard<std::mutex> lock(mutex);
        return sendLocked(find(t),mask,Bus::BlockPort,data,length,0xffff,true);
    }
    Bus::SendResult sendTerminal(Token t, unsigned mask, unsigned port, const std::array<std::uint8_t,512>& data,
                                 unsigned length, Bus::Sequence wireSequence = 0xffff) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if (!e || e->medium >= media.size()) return {Bus::Status::SourceNotReady,{}};
        if (e->retainReceipts || e->terminalSend.send_id) return {Bus::Status::Backpressure,{}};
        const auto result = sendLocked(e, mask, port, data, length, wireSequence);
        if (result.status == Bus::Status::Ok) e->terminalSend = result.message;
        return result;
    }
    Bus::DeliveryResult take(Token t, Token& domain) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if (!e || e->medium >= media.size()) return {Bus::Status::SourceNotReady,{}};
        if(nativeRadio&&nativeRadio->claimed(t))return {Bus::Status::Empty,{}};
        domain = e->mpDomain;
        if (frameDelivery && !e->frameKnown) return {Bus::Status::SourceNotReady,{}};
        return media[e->medium].take_delivery(e->mp, frameDelivery ? e->frame : UINT64_MAX);
    }
    Bus::Status acknowledge(Token t, Token domain, const Bus::DeliveryToken& token) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if (!e || e->medium >= media.size() || e->mpDomain != domain) return Bus::Status::StaleSession;
        if (frameDelivery && !e->frameKnown) return Bus::Status::SourceNotReady;
        return media[e->medium].acknowledge(e->mp, token, frameDelivery ? e->frame : 0);
    }
    Bus::CompletionResult completion(Token t) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if(e && e->fault)return {Bus::Status::SourceNotReady,{}};
        if(e&&((radio&&radio->claimed(t))||(nativeRadio&&nativeRadio->claimed(t))))return {Bus::Status::Empty,{}};
        if(e && e->retiredCount) {
            const auto result=e->retired[0];
            for(unsigned i=1;i<e->retiredCount;++i)e->retired[i-1]=e->retired[i];
            e->retired[--e->retiredCount]={};return {Bus::Status::Ok,result};
        }
        if (e && e->terminalCompletion.status == Bus::Status::Ok) {
            const auto result = e->terminalCompletion;
            clearTerminal(*e);
            return result;
        }
        if (!e || e->medium >= media.size()) return {Bus::Status::SourceNotReady,{}};
        if (frameDelivery && !e->frameKnown) return {Bus::Status::SourceNotReady,{}};
        const auto result = media[e->medium].poll_completion(e->mp, frameDelivery ? e->frame : UINT64_MAX);
        if (result.status == Bus::Status::Ok && isTerminal(*e, result.completion.message)) clearTerminal(*e);
        return result;
    }
    bool advertise(Token t, const Bss& bss, std::uint16_t maxChildren) override { return *tryAdvertise(t,bss,maxChildren,true); }
    std::optional<bool> tryAdvertise(Token t,const Bss& bss,std::uint16_t maxChildren,bool admit) {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        // Preserve the native ceiling; actual membership still allocates only AID1..7 below.
        if (!e || reserved(*e) || e->parent || e->fault || maxChildren < 1 || maxChildren > 15
            || !std::equal(e->mac.begin(), e->mac.end(), bss.begin() + 4)
            || get16(bss.data() + 0x36) < 1 || get16(bss.data() + 0x36) > 13
            || get16(bss.data() + 0x3c) < 16 || get16(bss.data() + 0x3c) > 128) return false;
        // Updating an already admitted announcement must not suspend an MP
        // owner which still owes real receive callbacks/ACKs during departure.
        if(!admit&&!e->advertising)return std::nullopt;
        // GameInfo updates do not invent a new advertisement generation. A real
        // identity/channel/interval replacement does, and old beacons stay fenced.
        const bool nextAnnouncement=!e->advertising||get16(e->bss.data()+0x36)!=get16(bss.data()+0x36)||get16(e->bss.data()+0x32)!=get16(bss.data()+0x32)||!std::equal(e->bss.begin()+4,e->bss.begin()+10,bss.begin()+4);
        if(nextAnnouncement){if(e->nativeAdvertisement==UINT64_MAX)return false;++e->nativeAdvertisement;e->beacons.clear();}
        e->bss = bss; e->maxChildren = maxChildren; e->advertising = true;
        if(e->beacons.empty()||e->beacons.back()!=bss){
            e->beacons.push_back(bss);++e->beaconSeq;
            if(e->beacons.size()>BeaconHistory)e->beacons.erase(e->beacons.begin());
        }
        return true;
    }
    struct BeaconBatchResult {Token parent=0;std::uint32_t first=0,latest=0;std::vector<Bss> beacons;};
    std::optional<BeaconBatchResult> tryScanBeacons(Token t,std::uint16_t channel,const Mac& filter,std::uint32_t after,bool admit) {
        std::lock_guard<std::mutex> lock(mutex);
        if (!find(t)||channel<1||channel>13)return BeaconBatchResult{};
        if(!admit)return std::nullopt;
        const bool broadcast = std::all_of(filter.begin(), filter.end(), [](auto b) { return b == 255; });
        for (const auto& e : endpoints) {
            if (e.token == t || !e.advertising || get16(e.bss.data() + 0x36) != channel || (!broadcast && filter != e.mac))
                continue;
            BeaconBatchResult out{e.token,0,e.beaconSeq,{}};
            if(e.beacons.empty()){out.first=e.beaconSeq;out.beacons.push_back(e.bss);return out;}
            const std::uint32_t oldest=e.beaconSeq-std::uint32_t(e.beacons.size())+1;
            std::uint32_t start;
            if(after==BeaconLatest||after<oldest-1||after>e.beaconSeq)
                start=std::max<std::uint32_t>(oldest,e.beaconSeq>=BeaconBatch?e.beaconSeq-BeaconBatch+1:oldest);
            else start=after+1;
            out.first=start;
            for(std::uint32_t s=start;s<=e.beaconSeq&&out.beacons.size()<BeaconBatch;++s)out.beacons.push_back(e.beacons[s-oldest]);
            return out;
        }
        return BeaconBatchResult{};
    }
    Advertisement scan(Token t, std::uint16_t channel, const Mac& filter) override { return *tryScan(t,channel,filter,true); }
    std::optional<Advertisement> tryScan(Token t,std::uint16_t channel,const Mac& filter,bool admit) {
        std::lock_guard<std::mutex> lock(mutex);
        if (!find(t)||channel<1||channel>13)return Advertisement{};
        if(!admit)return std::nullopt;
        const bool broadcast = std::all_of(filter.begin(), filter.end(), [](auto b) { return b == 255; });
        for (const auto& e : endpoints)
            if (e.token != t && e.advertising && get16(e.bss.data() + 0x36) == channel
                && (broadcast || filter == e.mac)) return Advertisement{e.token, e.bss};
        return Advertisement{};
    }
    // Both endpoints reserve a callback slot before membership is installed.
    // The token is the generation captured by a real scan, not just a MAC.
    bool connect(Token childToken, Token parentToken, const Bss& observed, const ConnectData& data) override { return *tryConnect(childToken,parentToken,observed,data,true); }
    std::optional<bool> tryConnect(Token childToken,Token parentToken,const Bss& observed,const ConnectData& data,bool admit) {
        std::lock_guard<std::mutex> lock(mutex);
        auto* c = find(childToken); auto* p = find(parentToken);
        if (!c || !p || reserved(*c) || reserved(*p) || c == p || c->parent || c->advertising || !p->advertising
            || c->fault || p->fault || !(p->bss[0x4b] & 1)
            || c->count != 0 || p->count >= p->events.size()
            || !std::equal(observed.begin() + 4, observed.begin() + 10, p->mac.begin())
            || !std::equal(observed.begin() + 0x44, observed.begin() + 0x4a, p->bss.begin() + 0x44)
            || get16(observed.data() + 0x36) != get16(p->bss.data() + 0x36)) return false;
        // Do not let reconnect erase an earlier disconnect which ARM9 has not
        // consumed yet, even if the MAC/AID happen to be reused.
        for (unsigned i = 0; i < p->count; ++i) if (p->events[i].peer == childToken) return false;
        unsigned mask = 0, count = 0;
        for (const auto& e : endpoints) if (e.parent == parentToken) { mask |= 1u << e.aid; ++count; }
        if(radio&&(radio->claimed(childToken)!=radio->claimed(parentToken)))return false;
        if(radio&&radio->claimed(parentToken)&&count>=3)return false;
        if(nativeRadio&&(!nativeRadio->compatible(childToken,parentToken)||(nativeRadio->claimed(parentToken)&&count>=3)))return false;
        if(nativeRadio&&!nativeRadio->associationAllowed(childToken,parentToken,observed,nativeViewsLocked(),p->bss))return false;
        if (count >= p->maxChildren) return false;
        std::uint16_t aid = 1;
        while (aid < 8 && (mask & (1u << aid))) ++aid;
        if (aid == 8) return false;
        if(!admit)return std::nullopt;
        if(radio&&!radio->connected(childToken))return false;
        if(nativeRadio&&!nativeRadio->connected(childToken))return false;
        clearTerminal(*c);
        c->parent = parentToken; c->aid = aid;
        if(nativeRadio)nativeRadio->forgetDqParentLastDeparture(parentToken);
        push(*p, {Event::Kind::Connected, childToken, true, aid, 0, c->mac, data, p->bss});
        push(*c, {Event::Kind::Connected, parentToken, false, aid, 0, p->mac, {}, p->bss});
        return true;
    }
    std::uint16_t disconnect(Token t, std::uint16_t mask) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        if (!e) return 0;
        if (reserved(*e)) {
            const auto removed = static_cast<std::uint16_t>(mask &
                (e->aid ? 1u : (e->saved.members & ~1u)));
            if (mask) rejectSaved(e->saved.room ? e->saved.room : t, SavedRoomReason::Disconnected);
            return removed;
        }
        if (e->parent) {
            if (!(mask & 1)) return 0;
            const auto* p=find(e->parent);
            if(mask==1&&nativeRadio&&p&&e->parentNotified&&!p->fault&&!e->fault
               &&(p->count<p->events.size()||std::any_of(p->events.begin(),p->events.begin()+p->count,
                   [&](const Event& event){return event.peer==t;}))){
                nativeRadio->recordRofGuestDeparture(p->token,p->mp,t,e->aid,transportIncarnation);
                if(std::none_of(endpoints.begin(),endpoints.end(),[&](const Endpoint& peer){return peer.parent==p->token&&peer.token!=t;}))
                    nativeRadio->recordDqParentLastDeparture(p->token,p->mp,t,e->aid);
            }
            unlink(*e, true, false, 3);
            return 1;
        }
        std::uint16_t removed = 0;
        for (auto& c : endpoints) if (c.parent == t && (mask & (1u << c.aid))) {
            removed |= std::uint16_t(1u << c.aid);
            unlink(c, false, true, 3);
        }
        return removed;
    }
    // Caller checks its own callback lease/FIFO BEFORE consuming this event.
    bool pop(Token t, Event& event, bool& fault) override {
        std::lock_guard<std::mutex> lock(mutex);
        auto* e = find(t);
        fault = !e || e->fault;
        if (fault || !e->count) return false;
        event = e->events[0];
        for (unsigned i = 1; i < e->count; ++i) e->events[i-1] = e->events[i];
        --e->count;
        if (event.kind == Event::Kind::Connected) {
            auto* c = event.toParent ? find(event.peer) : e;
            if (c) {
                if (event.toParent) {
                    c->parentNotified = true;
                    e->departedAids &= std::uint16_t(~(1u << event.aid));
                } else c->childNotified = true;
            }
        }
        return true;
    }
};
} // namespace melonDS::wm_sdk
#include "WmSdkSnapshotRegistry.h"
#endif
