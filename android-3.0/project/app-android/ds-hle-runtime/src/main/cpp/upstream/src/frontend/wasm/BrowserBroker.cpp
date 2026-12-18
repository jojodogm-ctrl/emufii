// Clean-room provenance: our native broker dispatcher and public project
// transport interfaces; see docs/CLEANROOM.md. Reuses the ACTUAL SessionRegistry,
// MessageBus and WmSdkNet codecs. This is a carrier adapter, no game protocol.
#include "BrowserBroker.h"
#include "../../WmSdkNet.h"
#include "../../WmSdkSession.h"
#include "../../WmSdkNativeMpLifecycleWire.h"
#include <utility>
#include "../../WmAbmpBulkWire.h"
#include <limits>
#if defined(NIFI2_PRIVATE_BROKER_FAULT_TRACE)
#include <cstdio>
#include <exception>
#ifdef __ANDROID__
#include <android/log.h>
#endif
#endif

namespace melonDS::wm_sdk::browser {
using namespace net;
namespace checkpoint {
namespace snap = melonDS::wm_sdk::snapshot;
constexpr std::uint64_t MaxAge = 8ULL * 60 * 60 * 1000000;
constexpr std::array<std::uint8_t, 8> Magic{{'W','M','B','W','S','N','A','P'}};
// The old outer v1 format did not distinguish WAN32 from the default medium.
// New WAN64 geometry must fail before any payload or replacement is staged.
constexpr std::uint16_t Version = snap::Version==1 ? 1 : 0x8041;
struct Peer {
    Token token = 0;
    SavedRoomResult saved{};
    std::uint64_t lastSend = 0, lastWatch = 0;
    ReadyWatch watch{};
};
struct Pending { unsigned peer; std::uint64_t remaining, age; Bytes packet; };
struct Image {
    unsigned capacity = 0, rtt = 0;
    Broker::Handle nextHandle = 0;
    std::uint64_t incarnation = 0, operation = 0;
    std::vector<Peer> peers;
    std::deque<Pending> pending;
    std::map<std::pair<Token, Bus::SendId>, Bus::Message> originals;
    Bytes registry;
};
template<class F> snap::Status attempt(F action) {
    try { return snap::attempt(action); }
    catch (const Fault&) { return snap::Status::InvalidImage; }
}
struct Output : Writer {
    void blob(const Bytes& b, std::size_t max) {
        snap::require(b.size() <= max && bytes.size() + 4 + b.size() <= Broker::MaxSnapshotBytes,
            snap::Status::ResourceLimit);
        u32(static_cast<std::uint32_t>(b.size())); bytes.insert(bytes.end(), b.begin(), b.end());
    }
};
struct Input {
    const Bytes& bytes; std::size_t pos = 0;
    explicit Input(const Bytes& b) : bytes(b) { snap::require(b.size() >= 40 && b.size() <= Broker::MaxSnapshotBytes); }
    std::uint64_t number(unsigned width) {
        snap::require(width <= 8 && pos <= bytes.size() && width <= bytes.size() - pos);
        std::uint64_t n = 0;
        for (unsigned i = 0; i < width; ++i) n |= std::uint64_t(bytes[pos++]) << (8 * i);
        return n;
    }
    Bytes blob(std::size_t max) {
        const auto n = number(4); snap::require(n <= max && n <= bytes.size() - pos);
        Bytes b(bytes.begin() + pos, bytes.begin() + pos + n); pos += n; return b;
    }
};
// Same RegistryCodec/MediumCodec and cross-layer invariants as our native
// broker. This outer carrier image additionally preserves replay high-water
// marks and handle allocation; it is not the native socket broker container.
void validate(const Image& s) {
    snap::require(s.capacity >= 2 && s.capacity <= 8 && s.peers.size() == s.capacity &&
        s.rtt <= 1000 && s.incarnation && s.operation && s.pending.size() <= Bus::MaxInflight * s.capacity && s.originals.size() <= Bus::MaxInflight);
    snap::require(!s.nextHandle || s.nextHandle > s.capacity);
    auto registry = snap::RegistryCodec::decode(s.registry);
    snap::require(!registry->clocked && registry->incarnation == s.incarnation, snap::Status::ModeMismatch);
    const auto& endpoints = registry->endpoints;
    const auto endpoint = [&](Token t) {
        for (const auto& e : endpoints) if (t && e.token == t) return &e;
        snap::require(false); return &endpoints[0];
    };
    unsigned live = 0;
    for (const auto& e : registry->endpoints) if (e.token) { ++live; snap::require(!e.fault); }
    snap::require(live == s.capacity);
    std::map<std::pair<Token, std::uint64_t>, bool> external, receipts;
    std::size_t completions = 0;
    for (unsigned i = 0; i < s.capacity; ++i) {
        const auto& p = s.peers[i]; const auto* e = endpoint(p.token);
        snap::validateReadyWatch(p.watch,p.token,p.lastWatch);
        for (unsigned j = 0; j < i; ++j) snap::require(p.token != s.peers[j].token);
        Writer w; encodeSavedResult(w, p.saved); Reader r(w.bytes); (void)decodeSavedResult(r); r.end();
        const auto mapped=[&](const Bus::Message& actual){
            if (!actual.send_id) return; ++completions;
            const auto it = s.originals.find({p.token, actual.send_id}); snap::require(it != s.originals.end());
            const auto& m = it->second;
            Writer mw; mw.message(m); Reader mr(mw.bytes); (void)mr.message(); mr.end();
            snap::require(m.source == actual.source && m.port == actual.port && m.targets == actual.targets &&
                m.wire_sequence == actual.wire_sequence && m.send_id <= p.lastSend &&
                external.emplace(std::make_pair(p.token, m.send_id), true).second);
        };
        for(unsigned j=0;j<e->retiredCount;++j)mapped(e->retired[j].message);
        if (e->medium >= 8) continue;
        for (const auto& c : registry->media[e->medium].endpoints[e->aid].completions)mapped(c.event.message);
    }
    snap::require(completions == s.originals.size());
    std::array<std::uint64_t, 8> lastQueued{};
    for (const auto& d : s.pending) {
        snap::require(d.peer < s.capacity && d.remaining <= s.rtt * 500 && d.age <= MaxAge);
        const auto& p = s.peers[d.peer]; const auto* e = endpoint(p.token);
        Reader r(d.packet); const auto code = r.u8(); snap::require(r.u64() == p.token);
        if (code == Send) {
            const auto m = r.message(); const auto length = r.u16(); (void)r.array<512>(); r.end();
            snap::require(length && length <= 512 && e->medium < 8 && m.source == e->mp &&
                m.send_id <= p.lastSend && m.send_id > lastQueued[d.peer] &&
                external.emplace(std::make_pair(p.token, m.send_id), true).second);
            lastQueued[d.peer] = m.send_id;
        } else {
            snap::require(code == Ack); const auto domain = r.u64(); const auto ack = r.token(); r.end();
            snap::require(e->medium < 8 && domain == e->mpDomain && ack.recipient == e->mp);
            bool found = false;
            for (const auto& slot : registry->media[e->medium].sends)
                if (slot.used && slot.message.send_id == ack.send_id && slot.message.source == ack.source) {
                    const auto bit = 1u << ack.recipient.aid;
                    found = (slot.pending & bit) && (slot.taken & bit) &&
                        slot.recipient_epochs[ack.recipient.aid] == ack.recipient.epoch;
                }
            snap::require(found && receipts.emplace(std::make_pair(p.token, ack.send_id), true).second);
        }
    }
}
Bytes encode(const Image& s) {
    Output w; w.array(Magic); w.u16(Version); w.u8(s.capacity); w.u16(s.rtt);
    w.u32(s.nextHandle); w.u64(s.incarnation); w.u64(s.operation);
    for (const auto& p : s.peers) {
        w.u64(p.token); w.u64(p.lastSend); w.u64(p.lastWatch);
        Writer saved; encodeSavedResult(saved, p.saved); w.blob(saved.bytes, 64);
    }
    w.u16(static_cast<std::uint16_t>(s.pending.size()));
    for (const auto& d : s.pending) { w.u8(d.peer); w.u64(d.remaining); w.u64(d.age); w.blob(d.packet, 1024); }
    w.u16(static_cast<std::uint16_t>(s.originals.size()));
    for (const auto& o : s.originals) {
        w.u64(o.first.first); w.u64(o.first.second); Writer m; m.message(o.second); w.blob(m.bytes, 64);
    }
    w.blob(s.registry, snap::MaxImageBytes);
    if(std::any_of(s.peers.begin(),s.peers.end(),[](const auto& p){return p.watch.id!=0;})){
        w.u32(0x31594452);
        for(const auto& p:s.peers){Writer record;
            if(p.watch.id)encodeReadyWatch(record,p.watch);w.blob(record.bytes,64);}
    }
    snap::require(w.bytes.size() <= Broker::MaxSnapshotBytes - 4, snap::Status::ResourceLimit);
    w.u32(snap::crc32(w.bytes.data(), w.bytes.size())); return std::move(w.bytes);
}
std::unique_ptr<Image> decode(const Bytes& bytes) {
    Input r(bytes); auto s = std::make_unique<Image>();
    for (auto c : Magic) snap::require(r.number(1) == c);
    snap::require(r.number(2) == Version, snap::Status::WrongVersion);
    s->capacity = r.number(1); s->rtt = r.number(2);
    snap::require(s->capacity >= 2 && s->capacity <= 8 && s->rtt <= 1000);
    s->nextHandle = r.number(4); s->incarnation = r.number(8); s->operation = r.number(8);
    for (unsigned i = 0; i < s->capacity; ++i) {
        Peer p; p.token = r.number(8); p.lastSend = r.number(8); p.lastWatch = r.number(8);
        auto b = r.blob(64); Reader rd(b); p.saved = decodeSavedResult(rd); rd.end(); s->peers.push_back(p);
    }
    const auto pending = r.number(2); snap::require(pending <= Bus::MaxInflight * s->capacity);
    for (unsigned i = 0; i < pending; ++i) {
        Pending d; d.peer = r.number(1); d.remaining = r.number(8); d.age = r.number(8);
        d.packet = r.blob(1024); s->pending.push_back(std::move(d));
    }
    const auto originals = r.number(2); snap::require(originals <= Bus::MaxInflight);
    for (unsigned i = 0; i < originals; ++i) {
        const auto token = r.number(8), id = r.number(8); auto b = r.blob(64); Reader rd(b);
        const auto m = rd.message(); rd.end();
        snap::require(token && id && s->originals.emplace(std::make_pair(token, id), m).second);
    }
    s->registry = r.blob(snap::MaxImageBytes);
    if(r.pos+4<bytes.size()){
        snap::require(r.number(4)==0x31594452,snap::Status::WrongVersion);
        bool present=false;
        for(auto& p:s->peers){auto record=r.blob(64);
            if(!record.empty()){Reader rd(record);p.watch=decodeReadyWatch(rd);present=true;}}
        snap::require(present);
    }
    const auto crc = r.number(4);
    snap::require(r.pos == bytes.size() && crc == snap::crc32(bytes.data(), bytes.size() - 4));
    validate(*s); return s;
}
} // namespace checkpoint
struct Broker::Impl {
    struct OwnedSendFence {
        Bus::Session source{};
        Token domain = 0;
        Bus::Mask allowed = 0, retired = 0;
        unsigned port = 0, length = 0;
        std::array<std::uint8_t, Bus::MaxPayload> payload{};
        std::array<Token, Bus::EndpointCount> tokens{};
        std::array<Bus::Session, Bus::EndpointCount> targets{};
    };
    struct Client {
        std::map<std::uint64_t, OwnedSendFence> ownedFences;
        Handle handle = 0;
        Token token = 0;
        source_lifecycle::Peer lifecycle{};
        std::uint64_t lifecycleOpenRpc=0;
        SavedRoomResult saved{};
        Bus::SendId terminal = 0, lastSend = 0;
        ReadyWatch watch{};
        std::uint64_t lastWatch = 0;
        bool prepared = false, released = false, fenced = false;
        std::deque<Bytes> output;
        Bytes drainSent;
        bool drainHadTargets=false;
        Mac mbSourceMac{};
        bool mbSourceMacKnown=false;
    };
    struct DownloadDescriptorReceipt {
        Handle sourceHandle=0,receiverHandle=0;
        std::uint64_t sourceToken=0,receiverToken=0,sourceEpoch=0,receiverEpoch=0;
        std::uint64_t remoteOrdinal=0,busSendId=0,revision=0;
        std::uint16_t targets=0;std::uint8_t receiverAid=0;
        std::array<std::uint8_t,6> sourceMac{},receiverMac{};
        std::array<std::uint8_t,228> descriptor{};
    };
    Handle downloadPublisher=0;Token downloadSourceToken=0;
    Bus::Session downloadSourceSession{};std::uint64_t downloadRevision=0;
    std::array<std::uint8_t,228> downloadDescriptor{};
    std::map<std::pair<Token,Bus::SendId>,DownloadDescriptorReceipt> downloadPending;
    std::array<std::optional<DownloadDescriptorReceipt>,Bus::EndpointCount> downloadReceipts{};
    struct DownloadBulk {
        static constexpr unsigned MaxQueued = 24, WindowRecords = 12;
        static constexpr std::uint64_t WindowUs = 20000;
        struct Packet { std::uint64_t due; Bytes bytes; };
        Handle receiver = 0;
        std::optional<DownloadDescriptorReceipt> receipt;
        bool retired = false;
        std::deque<Packet> output;
        std::uint32_t lastId = 0, total = 0, nextOffset = 0, accepted = 0;
        std::uint64_t window = 0;
        unsigned sent = 0;
        Token creditToken = 0;
        std::uint64_t creditEpoch = 0;
        std::uint32_t handed = 0, credited = 0;

        void retire() {
            retired = receipt.has_value();
            output.clear();
            lastId = total = nextOffset = accepted = 0;
        }
        void bindCredit(const DownloadDescriptorReceipt& first) {
            if (creditToken == first.receiverToken && creditEpoch == first.receiverEpoch) return;
            creditToken = first.receiverToken;
            creditEpoch = first.receiverEpoch;
            handed = credited = 0;
        }
    } downloadBulk;
    bool endpointOpened = false;
    void clearDownloadReceipts(){
        downloadPending.clear();for(auto& x:downloadReceipts)x.reset();
        downloadBulk.retire();
    }
    bool downloadLive(const DownloadDescriptorReceipt& o){
        if(!downloadPublisher||o.sourceHandle!=downloadPublisher||!o.revision||o.revision!=downloadRevision||
           o.sourceToken!=downloadSourceToken||o.sourceEpoch!=downloadSourceSession.epoch||
           o.descriptor!=downloadDescriptor||!o.receiverAid||o.receiverAid>=Bus::EndpointCount||!(o.targets&(1u<<o.receiverAid)))return false;
        auto* source=find(o.sourceHandle);auto* receiver=find(o.receiverHandle);
        if(!source||!receiver||source->token!=o.sourceToken||receiver->token!=o.receiverToken||
           !source->mbSourceMacKnown||!receiver->mbSourceMacKnown||
           source->mbSourceMac!=o.sourceMac||receiver->mbSourceMac!=o.receiverMac)return false;
        const auto smp=registry.currentMp(o.sourceToken),rmp=registry.currentMp(o.receiverToken);
        const auto sa=registry.associationIdentity(o.sourceToken),ra=registry.associationIdentity(o.receiverToken);
        return smp.status==Bus::Status::Ok&&rmp.status==Bus::Status::Ok&&
            smp.session.aid==0&&smp.session.epoch==o.sourceEpoch&&rmp.session.aid==o.receiverAid&&rmp.session.epoch==o.receiverEpoch&&
            sa&&ra&&sa->domain==o.sourceToken&&!sa->aid&&ra->domain==o.sourceToken&&ra->aid==o.receiverAid;
    }
    void downloadSourceAdmitted(Client& c,Token token,const Bus::Message& remote,
                                const Bus::Message& admitted,const std::array<std::uint8_t,512>& bytes,unsigned length){
        if(!downloadPublisher||c.handle!=downloadPublisher||!c.mbSourceMacKnown||
           remote.source.aid||remote.port!=1||!length||bytes[0]!=3)return;
        if(length<229){clearDownloadReceipts();downloadSourceToken=0;downloadSourceSession={};downloadDescriptor={};return;}
        std::array<std::uint8_t,228> descriptor{};std::copy_n(bytes.begin()+1,228,descriptor.begin());
        if(downloadSourceToken!=token||downloadSourceSession!=remote.source||descriptor!=downloadDescriptor){
            clearDownloadReceipts();
            if(downloadRevision==UINT64_MAX){downloadPublisher=0;return;}
            ++downloadRevision;downloadSourceToken=token;downloadSourceSession=remote.source;downloadDescriptor=descriptor;
        }
        if(downloadPending.size()>=Bus::MaxInflight)return;
        DownloadDescriptorReceipt o;o.sourceHandle=c.handle;o.sourceToken=token;o.sourceEpoch=remote.source.epoch;
        o.remoteOrdinal=remote.send_id;o.busSendId=admitted.send_id;o.revision=downloadRevision;
        o.targets=remote.targets;o.sourceMac=c.mbSourceMac;o.descriptor=descriptor;
        downloadPending.emplace(std::make_pair(token,admitted.send_id),o);
    }
    void downloadSourceAcked(Client& receiver,Token domain,const Bus::DeliveryToken& actual){
        const auto i=downloadPending.find({domain,actual.send_id});
        if(i==downloadPending.end()||!receiver.mbSourceMacKnown||actual.source.aid||
           actual.source.epoch!=i->second.sourceEpoch)return;
        auto o=i->second;o.receiverHandle=receiver.handle;o.receiverToken=receiver.token;
        o.receiverAid=actual.recipient.aid;o.receiverEpoch=actual.recipient.epoch;o.receiverMac=receiver.mbSourceMac;
        if(!downloadLive(o))return;
        auto& first=downloadReceipts[unsigned(&receiver-clients.data())];
        // Actual firmware-free Client retains its FIRST accepted CMD3. Identical
        // retransmissions must not silently substitute another delivery identity.
        if(!first||!downloadLive(*first))first=o;
        if (receiver.handle == downloadBulk.receiver && first->targets == abmp_bulk::Target &&
            first->receiverAid == 1 &&
            (!downloadBulk.receipt || !sameDownloadPair(*downloadBulk.receipt, *first))) {
            downloadBulk.retire();
            downloadBulk.receipt = *first;
            downloadBulk.retired = false;
            downloadBulk.bindCredit(*first);
        }
    }
    static bool sameDownloadPair(const DownloadDescriptorReceipt& a, const DownloadDescriptorReceipt& b) {
        return a.sourceToken == b.sourceToken && a.receiverToken == b.receiverToken &&
            a.sourceEpoch == b.sourceEpoch && a.receiverEpoch == b.receiverEpoch;
    }
    const std::optional<DownloadDescriptorReceipt>& downloadReceipt(Client& receiver) {
        auto& first = downloadReceipts[unsigned(&receiver-clients.data())];
        if (first && !downloadLive(*first)) first.reset();
        return first;
    }
    void refreshDownloadBulk() {
        if (!downloadBulk.receipt || downloadBulk.retired) return;
        const auto& bound = *downloadBulk.receipt;
        auto* receiver = find(bound.receiverHandle);
        if (receiver) {
            const auto& first = downloadReceipt(*receiver);
            if (first && first->revision == bound.revision && first->busSendId == bound.busSendId &&
                sameDownloadPair(*first, bound))
                return;
        }
        downloadBulk.retire();
    }
    bool waitingForDownloadReceipt(const Client& source, std::uint64_t epoch) {
        const auto& bulk = downloadBulk;
        const auto* receiver = find(bulk.receiver);
        if (!receiver || !receiver->token) return false;
        const auto parentMp = registry.currentMpIdentity(source.token);
        const auto childMp = registry.currentMpIdentity(receiver->token);
        if (!parentMp || !childMp || parentMp->domain != source.token || childMp->domain != source.token ||
            parentMp->session.aid != 0 || parentMp->session.epoch != epoch || childMp->session.aid != 1)
            return false;
        // Before a current CMD3 ACK, the exact live pair can retry. A pair
        // whose descriptor changed must finish on the ordinary protocol.
        return !bulk.receipt || bulk.receipt->sourceToken != source.token ||
            bulk.receipt->receiverToken != receiver->token || bulk.receipt->sourceEpoch != epoch ||
            bulk.receipt->receiverEpoch != childMp->session.epoch;
    }
    abmp_bulk::Status admitDownloadBulk(const Client& source, const abmp_bulk::SendRecord& record,
                                       const std::uint8_t* data) {
        using abmp_bulk::Status;
        auto& bulk = downloadBulk;
        if (source.handle != downloadPublisher || !source.token || record.token != source.token ||
            record.targets != abmp_bulk::Target || !abmp_bulk::validChunk(record.chunk))
            return Status::Refused;
        refreshDownloadBulk();
        // One authorization per real MP pair. A different CMD3 in the same
        // epochs retires the stream; delayed chunks carry no descriptor ID.
        if (!bulk.receipt || bulk.retired)
            return waitingForDownloadReceipt(source, record.epoch) ? Status::Backpressure : Status::Refused;
        const auto& first = *bulk.receipt;
        if (record.epoch != first.sourceEpoch) return Status::Refused;
        const auto& chunk = record.chunk;
        const bool newBlob = chunk.id > bulk.lastId && !chunk.offset && bulk.nextOffset == bulk.total;
        if (newBlob) {
            if (chunk.total > abmp_bulk::MaxTransferBytes - bulk.accepted)
                return Status::Refused;
        } else if (chunk.id != bulk.lastId || chunk.total != bulk.total || chunk.offset != bulk.nextOffset) {
            return Status::Refused;
        }
        if (bulk.output.size() >= DownloadBulk::MaxQueued)
            return Status::Backpressure;
        bulk.output.push_back({clock + delayUs, abmp_bulk::encodeReceive(
            {first.sourceToken, first.sourceEpoch, first.receiverToken, first.receiverEpoch, chunk}, data)});
        bulk.lastId = chunk.id;
        bulk.total = chunk.total;
        bulk.nextOffset = chunk.offset + chunk.length;
        bulk.accepted += chunk.length;
        return Status::Queued;
    }
    void handleDownloadBulk(Client& source, const Bytes& bytes) {
        if (!downloadBulk.receiver) throw Fault("browser ABMP bulk not bound");
        const auto record = abmp_bulk::decodeSend(bytes);
        if (!record) throw Fault("browser ABMP bulk record");
        const auto status = admitDownloadBulk(source, *record, bytes.data() + abmp_bulk::SendHeader);
        Writer reply;
        reply.bytes = abmp_bulk::encodeStatus(*record, status);
        emit(source, reply);
    }
    void creditDownloadBulk(const Client& receiver, const Bytes& bytes) {
        auto& bulk = downloadBulk;
        if (!bulk.receiver) throw Fault("browser ABMP bulk not bound");
        const auto credit = abmp_bulk::decodeCredit(bytes);
        if (!credit) throw Fault("browser ABMP bulk credit record");
        if (receiver.handle != bulk.receiver || !receiver.token || receiver.token != credit->token ||
            credit->token != bulk.creditToken || credit->epoch != bulk.creditEpoch ||
            credit->consumed <= bulk.credited || credit->consumed > bulk.handed) return;
        const auto mp = registry.currentMp(receiver.token);
        if (mp.status == Bus::Status::Ok && mp.session.aid == 1 && mp.session.epoch == credit->epoch)
            bulk.credited = credit->consumed;
    }
    bool downloadBulkReady(Handle receiver) const {
        const auto& bulk = downloadBulk;
        return receiver == bulk.receiver && !bulk.output.empty() && !deliveryHold &&
            bulk.output.front().due <= clock &&
            bulk.handed < std::numeric_limits<std::uint32_t>::max() &&
            bulk.handed - bulk.credited < abmp_bulk::ReceiveWindow &&
            (bulk.sent < DownloadBulk::WindowRecords || clock - bulk.window >= DownloadBulk::WindowUs);
    }
    void popDownloadBulk() {
        auto& bulk = downloadBulk;
        if (!bulk.sent || clock - bulk.window >= DownloadBulk::WindowUs) {
            bulk.window = clock;
            bulk.sent = 0;
        }
        ++bulk.sent;
        ++bulk.handed;
        bulk.output.pop_front();
    }
    struct Deferred {
        Handle handle;
        std::uint64_t queued, due;
        Bytes packet;
        std::uint64_t ageBase = 0;
        std::optional<SessionRegistry::RetainedRecipientFence> recipientFence;
        std::uint64_t ownedOrder = 0;
    };
    // As on the native broker, the medium is unclocked. Remote retains all
    // next-frame / initialized-port delivery eligibility in the player module.
    SessionRegistry registry;
    std::array<Client, 8> clients{};
    std::array<Handle, 8> restoredHandles{};
    std::deque<Deferred> deferred;
    std::map<std::pair<Token, Bus::SendId>, Bus::Message> originals;
    const unsigned capacity;
    unsigned delayUs;
    bool deliveryHold = false;
    std::uint64_t holdSince = 0;
    Handle nextHandle = 1;
    std::uint64_t clock = 0;
    bool failed = false;
#if defined(NIFI2_PRIVATE_BROKER_FAULT_TRACE)
    unsigned lastControl = 0;
#endif
    bool nativeMpCohort = false, rfCohort = false;
    enum class SourceLifecycle { Disabled, Dq9, Rof };
    const SourceLifecycle sourceLifecycle;
    bool nativeMpActive = false, rfActive = false;
    bool requireSharingWindow = false;
    unsigned sharingVersion=3,sharingLead=64;
    bool sharingNegotiated = false;
    std::array<bool,8> sharingClaims{};
    struct Drain {
        Token target=0,domain=0;Bus::Session session{};std::uint64_t id=0;
        std::array<Token,8> members{};std::array<Bus::Session,8> epochs{};
        std::uint16_t offered=0;bool ready=false;
    };
    std::array<Drain,8> drains{};
    std::uint64_t nextDrain=0,drainRevision=1;
    bool domainDraining(Token domain)const{
        for(const auto& d:drains)if(d.target&&d.domain==domain)return true;return false;
    }
    bool drainWireBusy(const Drain& d){
        for(const auto& entry:originals){const auto& m=entry.second;
            if(entry.first.first==d.target)return true;
            if(m.source.aid<8&&d.members[m.source.aid]==entry.first.first&&d.epochs[m.source.aid]==m.source&&(m.targets&(1u<<d.session.aid)))return true;
        }
        for(const auto& packet:deferred){Reader r(packet.packet);const auto code=r.u8();const auto token=r.u64();
            if(code==Send||code==SendTerminal||code==BlockSend){const auto m=r.message(code==BlockSend);
                if(token==d.target||(m.source.aid<8&&d.members[m.source.aid]==token&&d.epochs[m.source.aid]==m.source&&(m.targets&(1u<<d.session.aid))))return true;
            }else if(code==Ack){const auto domain=r.u64();const auto receipt=r.token();
                if(domain==d.domain&&(receipt.source==d.session||receipt.recipient==d.session))return true;
            }
        }
        return false;
    }
    void refreshDrains(){
        for(auto& d:drains)if(d.target){
            const auto target=registry.currentMpIdentity(d.target);
            if(registry.associationDomain(d.target)!=d.domain||(target&&target->session!=d.session)){
                d={};if(++drainRevision==0)throw Fault("sharing drain revision exhausted");continue;
            }
            std::array<Token,8> members{};std::array<Bus::Session,8> epochs{};std::uint16_t mask=0;
            for(const auto& c:clients)if(c.token){const auto current=registry.currentMpIdentity(c.token);
                if(current&&current->domain==d.domain){const auto aid=current->session.aid;members[aid]=c.token;epochs[aid]=current->session;mask|=std::uint16_t(1u<<aid);}}
            bool changed=false;
            for(unsigned aid=0;aid<8;++aid)if(members[aid]!=d.members[aid]||epochs[aid]!=d.epochs[aid]){
                changed=true;
                d.offered&=std::uint16_t(~(1u<<aid));if(members[aid])d.ready=false;
            }
            if(changed&&++drainRevision==0)throw Fault("sharing drain revision exhausted");
            d.members=members;d.epochs=epochs;
            if(!d.ready&&(d.offered&mask)==mask&&!drainWireBusy(d)){
                d.ready=true;if(++drainRevision==0)throw Fault("sharing drain revision exhausted");
            }
        }
    }
    DrainNotice drainView(const Client& observer){
        const auto identity=registry.currentMpIdentity(observer.token);
        if(!identity)throw Fault("sharing drain inactive observer");
        DrainNotice n;n.endpoint=observer.token;n.domain=identity->domain;n.session=identity->session;n.revision=drainRevision;
        for(const auto& c:clients)if(c.token){const auto current=registry.currentMpIdentity(c.token);
            if(current&&current->domain==n.domain)n.live[current->session.aid]=current->session.epoch;}
        for(const auto& d:drains)if(d.target&&d.domain==n.domain)n.targets[d.session.aid]={d.target,d.session,d.id,d.ready};
        return n;
    }
    void publishDrains(){
        if(!requireSharingWindow)return;
        bool any=false;for(const auto& d:drains)any=any||bool(d.target);
        for(const auto& c:clients)any=any||c.drainHadTargets;
        if(!any)return;
        refreshDrains();
        for(auto& c:clients)if(c.token&&registry.currentMpIdentity(c.token)){
            const auto n=drainView(c);bool targets=false;for(const auto& t:n.targets)targets=targets||bool(t.token);
            if(!targets&&!c.drainHadTargets)continue;
            Writer w;w.u8(SharingDrainStatus);encodeDrainNotice(w,n);
            if(w.bytes!=c.drainSent){emit(c,w);c.drainSent=w.bytes;}c.drainHadTargets=targets;
        }
    }
    void drainControl(Client& c,Reader& r,Writer& w){
        const auto expected=r.session();const bool begin=r.boolean();const auto offered=r.u16();
        std::array<std::uint64_t,8> ids{};for(auto& id:ids)id=r.u64();r.end();
        const auto identity=registry.currentMpIdentity(c.token);
        if(!requireSharingWindow||!sharingClaims[unsigned(&c-clients.data())]||!identity||identity->session!=expected||offered>255)
            throw Fault("sharing drain identity/capability");
        refreshDrains();
        if(begin){bool found=false;for(const auto& d:drains)if(d.target==c.token)found=true;
            if(!found){auto slot=std::find_if(drains.begin(),drains.end(),[](const auto& d){return !d.target;});
                if(slot==drains.end()||nextDrain==UINT64_MAX)throw Fault("sharing drain capacity/identity");
                slot->target=c.token;slot->domain=identity->domain;slot->session=identity->session;slot->id=++nextDrain;
                if(++drainRevision==0)throw Fault("sharing drain revision exhausted");refreshDrains();
            }
        }
        for(unsigned aid=0;aid<8;++aid){
            if(bool(offered&(1u<<aid))!=bool(ids[aid]))throw Fault("sharing drain offer mask");
            if(!ids[aid])continue;
            for(auto& d:drains)if(d.id==ids[aid]&&d.target){
                if(d.domain!=identity->domain||d.session.aid!=aid||d.members[expected.aid]!=c.token||d.epochs[expected.aid]!=expected)
                    throw Fault("sharing drain foreign offer");
                d.offered|=std::uint16_t(1u<<expected.aid);
            }
        }
        refreshDrains();encodeDrainNotice(w,drainView(c));
    }
    enum class Cut { Disabled, Running, Preparing, Frozen, Releasing, Restoring };
    Cut cut = Cut::Disabled;
    std::uint64_t operation = 0, lastOperation = 0, incarnation = 1, frozenAt = 0;

    bool parked() const { return cut == Cut::Frozen || cut == Cut::Releasing || cut == Cut::Restoring; }
    bool cohort() const {
        for (unsigned i = 0; i < capacity; ++i) {
            if (!clients[i].handle || !clients[i].token) return false;
            for (unsigned j = 0; j < i; ++j) if (clients[i].token == clients[j].token) return false;
        }
        return true;
    }
    bool sharingReady() const {
        if(!requireSharingWindow||!cohort())return false;
        for(unsigned i=0;i<capacity;++i)if(!sharingClaims[i])return false;
        return true;
    }
    void marker(Client& c, Code code) {
        Writer w; w.bytes = snapshotMarker(code, operation, incarnation, c.token); emit(c, w);
    }
    void freeze() {
        if (!cohort()) throw Fault("browser snapshot cohort incomplete");
        cut = Cut::Frozen; frozenAt = clock;
        for (auto& c : clients) if (c.handle) marker(c, SnapshotFrozen);
    }
    static std::uint64_t age(const Deferred& d, std::uint64_t at) {
        if (at < d.queued || at - d.queued > UINT64_MAX - d.ageBase) throw Fault("browser snapshot clock range");
        return d.ageBase + at - d.queued;
    }
    void cutControl(Client& c, Code code, Reader& r) {
        const auto control = decodeSnapshotControl(r);
        if (!operation || control.operation != operation || control.incarnation != incarnation || control.endpoint != c.token)
            throw Fault("browser snapshot identity");
        if (code == PrepareSnapshot) {
            if (cut != Cut::Preparing || c.prepared) throw Fault("browser snapshot prepare not admitted");
            c.prepared = true;
            bool all = cohort(); for (unsigned i = 0; i < capacity; ++i) all = all && clients[i].prepared;
            if (all) freeze();
        } else {
            if ((cut != Cut::Frozen && cut != Cut::Releasing) || !c.prepared || c.released)
                throw Fault("browser snapshot release not admitted");
            // Native writes the complete cohort's markers before accepting
            // release. Here pop() is the carrier-admission frontier; merely
            // enqueueing a marker cannot acknowledge delivery to an owner.
            for (const auto& peer : clients) if (!peer.output.empty())
                throw Fault("browser snapshot freeze output pending");
            c.released = true; cut = Cut::Releasing;
            bool all = cohort(); for (unsigned i = 0; i < capacity; ++i) all = all && clients[i].released;
            if (all) {
                for (auto& peer : clients) if (peer.handle) marker(peer, SnapshotReleased);
                for (auto& d : deferred) {
                    d.ageBase = age(d, frozenAt); d.queued = clock;
                    d.due = clock + (d.due > frozenAt ? d.due - frozenAt : 0);
                }
                lastOperation = operation; cut = Cut::Running;
                for (auto& peer : clients) { peer.prepared = false; peer.released = false; }
            }
        }
    }

    Impl(unsigned players,unsigned rtt,bool rf=false,bool native=false,
         SourceLifecycle lifecycle=SourceLifecycle::Disabled)
        : registry(false,rf,native,native_mp::lifecycle::Options{
                       lifecycle!=SourceLifecycle::Disabled,lifecycle==SourceLifecycle::Rof}),
          capacity(players),delayUs(rtt * 500),nativeMpCohort(native),rfCohort(rf),sourceLifecycle(lifecycle) {
        if(sourceLifecycle!=SourceLifecycle::Disabled&&(players!=2||!native||rf||rtt))
            throw Fault("source lifecycle requires two native owners at zero delay");
        if (players < 2 || players > 8 || rtt > 1000) throw Fault("browser broker configuration");
        if ((rf || native) && (players > 4 || rtt || (rf && native)))
            throw Fault("native campaign broker requires 2..4 owners and no artificial delay");
    }
    Client* find(Handle h) {
        for (auto& c : clients) if (h && c.handle == h) return &c;
        return nullptr;
    }
    void time(std::uint64_t now) {
        if (now > 9007199254740991ULL || now * 1000 < clock) throw Fault("browser broker clock");
        clock = now * 1000;
    }
    template<class F> bool attempt(F action) {
        if (failed) return false;
        try { action(); return true; }
        catch (...) {
#if defined(NIFI2_PRIVATE_BROKER_FAULT_TRACE)
            // Fixed internal reasons only; no packet bytes or endpoint secrets.
            try { throw; }
            catch (const std::exception& e) {
#ifdef __ANDROID__
                __android_log_print(ANDROID_LOG_ERROR, "EmufiiBroker", "control=%u reason=%.120s", lastControl, e.what());
#else
                std::fprintf(stderr, "[browser-broker-fault] reason=%s\n", e.what());
#endif
            }
            catch (...) { std::fprintf(stderr, "[browser-broker-fault] reason=unknown\n"); }
#endif
            // Never resume a partly applied exchange or silently drop output.
            // Destroying this disposable module is the only recovery boundary.
            failed = true;
            deferred.clear(); originals.clear();
            downloadBulk.retire();
            for (auto& c : clients) c.output.clear();
            return false;
        }
    }
    void emit(Client& c, const Writer& w) {
        const auto limit=nativeMpCohort?NativeMpMaxWire:rfCohort?tape::MaxValueBytes:std::size_t(1024);
        if (w.bytes.empty() || w.bytes.size() > limit || c.output.size() >= 2 * Bus::MaxInflight)
            throw Fault("browser broker output capacity");
        c.output.push_back(c.fenced ? incarnatedPacket(w.bytes, incarnation) : w.bytes);
    }
    void purgeTerminal(Client& c) {
        if (!c.terminal) return;
        deferred.erase(std::remove_if(deferred.begin(), deferred.end(), [&](const Deferred& d) {
            return d.handle == c.handle && d.packet[0] == SendTerminal;
        }), deferred.end());
        for (auto i = originals.begin(); i != originals.end();)
            if (i->first.first == c.token && i->second.send_id == c.terminal) i = originals.erase(i);
            else ++i;
        c.terminal = 0;
    }
    void purge(Client& c) {
        c.terminal = 0; c.watch = {};
        c.ownedFences.clear();
        deferred.erase(std::remove_if(deferred.begin(), deferred.end(), [&](const Deferred& d) {
            return d.handle == c.handle;
        }), deferred.end());
        for (auto i = originals.begin(); i != originals.end();)
            if (i->first.first == c.token) i = originals.erase(i); else ++i;
    }
    void refreshOwnedFences() {
        for (auto& c : clients) for (auto& item : c.ownedFences) {
            auto& fence = item.second;
            for (unsigned aid = 0; aid < fence.tokens.size(); ++aid) {
                const auto bit = Bus::Mask(1u << aid);
                if (!(fence.allowed & bit) || (fence.retired & bit)) continue;
                const auto association = registry.associationIdentity(fence.tokens[aid]);
                if (!association || association->domain != fence.domain || association->aid != aid) {
                    fence.retired |= bit;
                    continue;
                }
                const auto mp = registry.currentMpIdentity(fence.tokens[aid]);
                if (!mp || !mp->session.epoch) {
                    if (fence.targets[aid].epoch) fence.retired |= bit;
                } else if (mp->domain != fence.domain || (fence.targets[aid].epoch && fence.targets[aid] != mp->session)) {
                    fence.retired |= bit;
                } else {
                    fence.targets[aid] = mp->session;
                }
            }
        }
    }
    void beginOwnedAdmission(Client& c, Reader& r, const Bytes& bytes) {
        const auto rpc = r.u64(), token = r.u64(), order = r.u64();
        const auto message = r.message();
        const auto length = r.u16();
        const auto payload = r.array<Bus::MaxPayload>();
        r.end();
        if (!rpc || !token || token != c.token || !order || !length || length > payload.size() ||
            message.send_id <= c.lastSend || registry.pollSavedRoom(token).room)
            throw Fault("browser owned admission identity");
        if (deferred.size() >= Bus::MaxInflight * capacity ||
            std::any_of(deferred.begin(), deferred.end(), [&](const Deferred& packet) {
                return packet.handle == c.handle && packet.ownedOrder;
            }))
            throw Fault("browser owned admission capacity");
        auto existing = c.ownedFences.find(order);
        if (existing == c.ownedFences.end()) {
            if (c.ownedFences.size() >= 64) throw Fault("browser owned fence capacity");
            OwnedSendFence fence;
            fence.source = message.source;
            fence.allowed = message.targets;
            fence.port = message.port;
            fence.length = length;
            fence.payload = payload;
            if (const auto source = registry.associationIdentity(token)) {
                fence.domain = source->domain;
                for (const auto& peer : clients) {
                    const auto association = registry.associationIdentity(peer.token);
                    if (!association || association->domain != fence.domain ||
                        association->aid >= fence.tokens.size() || !(message.targets & (1u << association->aid))) continue;
                    const auto aid = association->aid;
                    fence.tokens[aid] = peer.token;
                    const auto mp = registry.currentMpIdentity(peer.token);
                    if (mp && mp->domain == fence.domain) fence.targets[aid] = mp->session;
                }
            }
            c.ownedFences.emplace(order, std::move(fence));
        } else {
            auto& fence = existing->second;
            if (fence.source != message.source || fence.port != message.port || fence.length != length ||
                fence.payload != payload || (message.targets & ~fence.allowed))
                throw Fault("browser owned descriptor changed");
            fence.allowed &= message.targets;
        }
        deferred.push_back({c.handle, clock, clock + delayUs, bytes, 0, std::nullopt, order});
    }
    void retireOwned(Client& c, Reader& r) {
        const auto token = r.u64();
        const auto source = r.session();
        const auto order = r.u64();
        r.end();
        const auto fence = c.ownedFences.find(order);
        if (!token || token != c.token || !order || fence == c.ownedFences.end() || fence->second.source != source ||
            std::any_of(deferred.begin(), deferred.end(), [&](const Deferred& packet) {
                return packet.handle == c.handle && packet.ownedOrder == order;
            }))
            throw Fault("browser owned retirement identity");
        c.ownedFences.erase(fence);
    }
    void admitOwned(Client& c, const Deferred& packet) {
        Reader r(packet.packet);
        if (r.u8() != TrySend) throw Fault("browser owned admission code");
        const auto rpc = r.u64(), token = r.u64(), order = r.u64();
        const auto message = r.message();
        const auto length = r.u16();
        const auto payload = r.array<Bus::MaxPayload>();
        r.end();
        const auto stored = c.ownedFences.find(order);
        if (token != c.token || order != packet.ownedOrder || stored == c.ownedFences.end())
            throw Fault("browser owned admission lost fence");
        const auto& fence = stored->second;
        const auto source = registry.currentMpIdentity(token);
        Bus::SendResult result{Bus::Status::StaleSession, {}};
        if (source && source->session == message.source && source->domain == fence.domain) {
            result.status = Bus::Status::MissingRecipient;
            if (!(message.targets & fence.retired)) {
                bool ready = true;
                for (unsigned aid = 0; aid < fence.tokens.size(); ++aid) {
                    if (!(message.targets & (1u << aid))) continue;
                    const auto mp = registry.currentMpIdentity(fence.tokens[aid]);
                    if (!mp || !mp->session.epoch || mp->session != fence.targets[aid]) {
                        ready = false;
                        break;
                    }
                }
                if (ready)
                    result = registry.send(token, message.targets, message.port, payload, length, message.wire_sequence);
            }
        }
        Writer response;
        response.u8(Reply); response.u64(rpc); response.u64(order); response.status(result.status);
        if (result.status == Bus::Status::Ok) {
            if (result.message.source != message.source || originals.size() >= Bus::MaxInflight ||
                !originals.emplace(std::make_pair(token, result.message.send_id), message).second)
                throw Fault("browser owned send mapping");
            c.lastSend = message.send_id;
            response.message(message);
        }
        if (result.status == Bus::Status::Ok || result.status == Bus::Status::StaleSession ||
            result.status == Bus::Status::SourceNotReady)
            c.ownedFences.erase(stored);
        emit(c, response);
    }
    void packet(Client& c, const Bytes& bytes) {
        Reader r(bytes,nullptr,nativeMpCohort&&!bytes.empty()&&bytes[0]==NativeMpControl?NativeMpMaxWire:tape::MaxValueBytes);
        const auto code = static_cast<Code>(r.u8());
#if defined(NIFI2_PRIVATE_BROKER_FAULT_TRACE)
        lastControl = code;
#endif
        const auto lifecycleOpenRpc=std::exchange(c.lifecycleOpenRpc,0);
        const auto index=static_cast<unsigned>(&c-clients.data());
        if(code==BlockSend&&(!requireSharingWindow||sharingVersion!=sharing_policy::BlockVersion||!sharingClaims[index]))
            throw Fault("block lane requires negotiated v5 cohort");
        const bool retiringData=(code==Send||code==SendTerminal||code==BlockSend)&&sharingNegotiated&&sharingClaims[index];
        // Idle scheduling, cleanup and genuine receipts remain possible after
        // a peer closes. A new association still requires the full cohort.
        const bool association=code==Advertise||code==AdvertiseQuietV1||code==Scan||code==ScanBeaconsV1||code==Connect||code==Start;
        const bool data=code==Send||code==SendTerminal||code==BlockSend;
        if(requireSharingWindow&&!sharingReady()&&data&&!retiringData)
            throw Fault("sharing window cohort incomplete");
        if (code == PrepareSnapshot || code == ReleaseSnapshot) { cutControl(c, code, r); return; }
        if (parked() || c.prepared) throw Fault("browser snapshot owner parked");
        if (code == abmp_bulk::SendCode) {
            handleDownloadBulk(c, bytes);
            return;
        }
        if (code == abmp_bulk::CreditCode) {
            creditDownloadBulk(c, bytes);
            return;
        }
        if (cut == Cut::Preparing && (code == SendTerminal || code == WatchMpReady))
            throw Fault("browser snapshot unsupported subscription/terminal");
        if (code == TrySend || code == RetireOwned) {
            if (cut != Cut::Disabled || requireSharingWindow || nativeMpCohort || rfCohort)
                throw Fault("browser owned admission requires ordinary legacy cohort");
            if (code == TrySend) beginOwnedAdmission(c, r, bytes);
            else retireOwned(c, r);
            return;
        }
        if (code == Send || code == SendTerminal || code == BlockSend || code == Ack) {
            if (!c.token || r.u64() != c.token) throw Fault("browser broker foreign token");
            Bus::SendId send = 0;
            std::optional<SessionRegistry::RetainedRecipientFence> recipientFence;
            if (code == Ack) {
                if (!r.u64()) throw Fault("browser broker ACK domain");
                (void)r.token();
            } else {
                const auto m = r.message(code==BlockSend);
                if((code==BlockSend)!=(m.port==Bus::BlockPort))throw Fault("block lane port/code binding");
                const auto n = r.u16();
                if (!n || n > 512 || m.send_id <= c.lastSend) throw Fault("browser broker send identity/size");
                (void)r.array<512>(); send = m.send_id;
                if(requireSharingWindow)for(const auto& d:drains)if(d.target&&m.source.aid<8&&d.members[m.source.aid]==c.token&&d.epochs[m.source.aid]==m.source&&
                    (d.offered&(1u<<m.source.aid))&&(c.token==d.target||(m.targets&(1u<<d.session.aid))))
                    throw Fault("sharing drain sender resumed after offer");
                if (code == SendTerminal && c.terminal) throw Fault("browser broker terminal reserved");
                if(code==Send&&cut==Cut::Disabled&&!requireSharingWindow&&!nativeMpCohort&&!rfCohort)
                    recipientFence=registry.captureRetainedRecipients(c.token,m);
            }
            r.end();
            if (deferred.size() >= Bus::MaxInflight * capacity) throw Fault("browser broker input capacity");
            deferred.push_back({c.handle, clock, clock + delayUs, bytes, 0, std::move(recipientFence)});
            if (send) c.lastSend = send;
            if (code == SendTerminal) c.terminal = send;
            return;
        }
        const auto id = r.u64();
        if (!id) throw Fault("browser broker RPC identity");
        Writer w; w.u8(Reply); w.u64(id);
        if (code == Open) {
            const auto mac = r.array<6>(); r.end();
            if (c.token) throw Fault("browser broker already open");
            c.token = registry.open(mac); w.u64(c.token);
            if(sourceLifecycle!=SourceLifecycle::Disabled&&c.token)c.lifecycleOpenRpc=id;
            if (c.token) {
                endpointOpened = true;
                c.mbSourceMac = mac; c.mbSourceMacKnown = true;
            }
        } else {
            const auto token = r.u64();
            if (!token || token != c.token) throw Fault("browser broker foreign token");
            if(requireSharingWindow&&association&&!sharingClaims[index])
                throw Fault("sharing association without owner capability");
            const bool admit=!requireSharingWindow||sharingReady();
            const auto pending=[&](){
                Writer notice;notice.u8(ReplyAssociationPending);notice.u64(id);
                notice.u16(3);notice.u8(code);notice.u64(token);emit(c,notice);
            };
            switch (code) {
            case SourceLifecycleV1: {
                if(sourceLifecycle==SourceLifecycle::Disabled)throw Fault("browser broker unsupported control");
                const bool first=lifecycleOpenRpc&&lifecycleOpenRpc<UINT64_MAX&&id==lifecycleOpenRpc+1;
                const bool pristine=first&&!rfActive&&!registry.currentMpIdentity(token)&&!registry.associationIdentity(token)
                    &&c.ownedFences.empty()&&!c.terminal&&!c.saved.room;
                const bool busy=cut!=Cut::Disabled||delayUs||deliveryHold||!deferred.empty();
                source_lifecycle::serve(r,w,c.lifecycle,token,incarnation,true,pristine,busy,registry,
                    sourceLifecycle==SourceLifecycle::Rof);
                break;
            }
            case NativeMpControl: {
                const auto q=decodeNativeMpRequest(r);
                native_mp::Response value;
                const bool claim=q.op==native_mp::Operation::Claim;
                const bool dq9WithoutAgreement=sourceLifecycle==SourceLifecycle::Dq9
                    &&(q.contract!=native_mp::Dq9ApplicationContract||!c.lifecycle.agreed);
                const bool rofWithoutAgreement=sourceLifecycle==SourceLifecycle::Rof
                    &&(q.contract!=native_mp::Sdk320Contract||!c.lifecycle.agreed
                        ||(claim&&q.parameters.policy!=native_mp::Policy::Sdk320Rof278));
                if(dq9WithoutAgreement||rofWithoutAgreement||(claim&&(delayUs||deliveryHold)))
                    value.status=native_mp::Status::Rejected;
                else value=registry.pollNativeMpControl(token,q,0);
                if(q.op==native_mp::Operation::Claim&&value.status==native_mp::Status::Ready)nativeMpActive=true;
                // Only actual native Bus admissions produce notices. Their
                // original sequence, ticket and endpoint identities survive.
                for(auto& peer:clients)if(peer.handle&&peer.token)
                    while(auto notice=registry.takeNativeMpAdmission(peer.token)) {
                        Writer n;n.u8(NativeMpAdmission);encodeNativeMpAdmission(n,*notice);emit(peer,n);
                    }
                encodeNativeMpResponse(w,value,q.contract);break;
            }
            case RfControl: {
                const auto q=decodeRfRequest(r);
                rf::Response value;
                if(q.op==rf::Operation::Retire&&std::any_of(deferred.begin(),deferred.end(),[&](const Deferred& d){return d.handle==c.handle&&!d.packet.empty()&&d.packet[0]==Ack;}))value.status=rf::Status::Busy;
                else if(q.op==rf::Operation::Claim&&(delayUs||deliveryHold))value.status=rf::Status::Rejected;
                else value=registry.pollRfControl(token,q,0);
                if(q.op==rf::Operation::Claim&&value.status==rf::Status::Ready)rfActive=true;
                for(auto& peer:clients)if(peer.handle&&peer.token)
                    while(auto notice=registry.takeRfAdmission(peer.token)) {
                        Writer n;n.u8(RfAdmission);encodeRfAdmission(n,*notice);emit(peer,n);
                    }
                encodeRfResponse(w,value);break;
            }
            case ClaimSharingWindow: {
                const auto version=r.u16(),depth=r.u16();r.end();
                if(!requireSharingWindow){w.u8(2);w.u16(3);w.u16(64);break;}
                if(version!=sharingVersion||depth!=sharingLead)throw Fault("sharing window capability mismatch");
                sharingClaims[index]=true;const bool ready=sharingReady()&&!domainDraining(registry.associationDomain(token));
                if(ready)sharingNegotiated=true;
                w.u8(ready?1:0);w.u16(sharingVersion);w.u16(sharingLead);break;
            }
            case SharingDrain: drainControl(c,r,w);break;
            case Close:
                r.end(); registry.close(token); purge(c); retireDeferredRecipients(); c.token = 0; c.saved = {};
                c.lifecycle.agreed.reset();
                c.drainSent.clear();c.drainHadTargets=false;
                sharingClaims[static_cast<unsigned>(&c-clients.data())]=false;break;
            case AdvertiseQuietV1: {
                const auto bss=r.array<192>();const auto count=r.u16();r.end();
                const auto applied=registry.tryAdvertise(token,bss,count,admit);
                if(!applied||!*applied)throw Fault("unaccepted beacon update");
                refreshOwnedFences(); return;
            }
            case Advertise: {
                const auto bss = r.array<192>(); const auto count = r.u16(); r.end();
                const auto result=registry.tryAdvertise(token,bss,count,admit);
                if(!result){pending();return;}w.boolean(*result);break;
            }
            case ScanBeaconsV1: {
                const auto discoveryReady=admit||(sharingVersion==sharing_policy::BlockVersion&&sharingNegotiated&&
                    std::all_of(clients.begin(),clients.begin()+capacity,[](const Client& peer){return peer.handle!=0;}));
                const auto channel = r.u16(); const auto filter = r.array<6>(); const auto after = r.u32(); r.end();
                const auto result=registry.tryScanBeacons(token,channel,filter,after,discoveryReady);
                if(!result){pending();return;}
                w.u64(result->parent);w.u32(result->first);w.u32(result->latest);w.u8(std::uint8_t(result->beacons.size()));
                for(const auto& beacon:result->beacons)w.array(beacon);
                break;
            }
            case Scan: {
                const auto channel = r.u16(); const auto filter = r.array<6>(); r.end();
                // With the Blocks window already negotiated, peers can close
                // WM while this still-claimed scanner reads live advertisements.
                // The carriers stay attached, and discovery acquires no MP state.
                const bool discoveryReady=admit||(sharingVersion==sharing_policy::BlockVersion&&sharingNegotiated&&
                    std::all_of(clients.begin(),clients.begin()+capacity,[](const Client& peer){return peer.handle!=0;}));
                const auto result=registry.tryScan(token,channel,filter,discoveryReady);
                if(!result){pending();return;}w.u64(result->parent);w.array(result->bss);break;
            }
            case Connect: {
                const auto parent = r.u64(); const auto bss = r.array<192>(); const auto data = r.array<24>(); r.end();
                const auto connected=registry.tryConnect(token,parent,bss,data,
                    admit&&!domainDraining(registry.associationDomain(parent)));
                if(!connected){pending();return;}
                if (*connected) { purgeTerminal(c); c.watch = {}; }
                w.boolean(*connected); break;
            }
            case Disconnect: {
                const auto mask = r.u16(); r.end(); const auto removed=registry.disconnect(token,mask);
                if(removed)retireDeferredRecipients();w.u16(removed);break;
            }
            case Start: {
                r.end();const auto result=registry.tryStartMp(token,
                    admit&&!domainDraining(registry.associationDomain(token)));
                if(!result){pending();return;}c.watch = {};w.status(result->status);
                if (result->status == Bus::Status::Ok) { purgeTerminal(c); w.session(result->session); }
                break;
            }
            case Stop: r.end(); registry.stopMp(token); purge(c);c.drainSent.clear();c.drainHadTargets=false;break;
            case RetainReceipts: r.end(); w.boolean(registry.enableReceiptRetention(token)); break;
            case StopReceipts: {
                const auto version=r.u16();r.end();
                if(version!=1 || registry.pollSavedRoom(token).room){w.u8(0);break;}
                // Retire accepted wire sends which never entered the bus. An
                // unready recipient cannot be allowed to prevent EndMP. These
                // exact-identity cancellations precede the Reply barrier; ACKs
                // are not accelerated and still drain through normal ticks.
                for(auto it=deferred.begin();it!=deferred.end();){
                    if(it->handle!=c.handle || (it->packet[0]!=Send && it->packet[0]!=SendTerminal && it->packet[0]!=BlockSend)){++it;continue;}
                    Reader pending(it->packet);pending.u8();
                    if(pending.u64()!=token)throw Fault("browser stop pending token");
                    Bus::Completion cancelled{};cancelled.message=pending.message(sharingVersion==sharing_policy::BlockVersion);
                    pending.u16();pending.array<512>();pending.end();
                    cancelled.outcome=Bus::Outcome::Cancelled;cancelled.reason=Bus::Reason::SenderLeft;
                    Writer notification;notification.u8(Complete);encodeCompletion(notification,cancelled);emit(c,notification);
                    if(c.terminal==cancelled.message.send_id)c.terminal=0;
                    it=deferred.erase(it);
                }
                if(std::any_of(deferred.begin(),deferred.end(),[&](const Deferred& d){return d.handle==c.handle;})){
                    w.u8(2);break;
                }
                auto receipts=registry.stopMpWithReceipts(token);
                if(!receipts){w.u8(0);break;}
                if(receipts->size()>Transport::MaxStopMpReceipts)throw Fault("browser stop receipt capacity");
                // Preserve1024-byte wire records: real terminal receipts use
                // existing Complete notifications before the final Reply barrier.
                // Remote already merges these exact identities with its inbox.
                const bool stream=receipts->size()>32;
                w.u8(1);w.u8(stream?0:static_cast<std::uint8_t>(receipts->size()));
                for(auto& receipt:*receipts){
                    auto i=originals.find({token,receipt.message.send_id});
                    if(i==originals.end())throw Fault("browser unknown stop receipt mapping");
                    receipt.message=i->second;originals.erase(i);
                    if(stream){Writer notification;notification.u8(Complete);encodeCompletion(notification,receipt);emit(c,notification);}
                    else encodeCompletion(w,receipt);
                }
                purge(c);break;
            }
            case MpReady: {
                const auto session = r.session(); r.end(); const auto mask = registry.mpReadyMask(token, session);
                w.boolean(bool(mask)); if (mask) w.u16(*mask); break;
            }
            case WatchMpReady: {
                const auto session = r.session(); const auto watch = r.u64(); r.end();
                if (!watch || watch <= c.lastWatch) throw Fault("browser broker watch identity");
                c.watch = {token, session, watch, 1, registry.mpReadyMask(token, session)};
                c.lastWatch = watch; encodeReadyWatch(w, c.watch); break;
            }
            case AdoptSaved: case PollSaved: case LookupSaved:
                savedControl(registry, code, token, r, w); break;
            default: throw Fault("browser broker unsupported control");
            }
        }
        r.end(); refreshOwnedFences(); emit(c, w);
    }
    void completions(Client& c) {
        for (unsigned budget = 0; budget < 8; ++budget) {
            auto result = registry.completion(c.token);
            if (result.status != Bus::Status::Ok) break;
            const auto i = originals.find({c.token, result.completion.message.send_id});
            if (i == originals.end()) throw Fault("browser broker unknown completion");
            downloadPending.erase({c.token,result.completion.message.send_id});
            result.completion.message = i->second; originals.erase(i);
            Writer w; w.u8(Complete); encodeCompletion(w, result.completion); emit(c, w);
            if (c.terminal == result.completion.message.send_id) c.terminal = 0;
        }
    }
    void retireDeferredRecipients(){
        for(auto& item:deferred)if(item.recipientFence)registry.retireDepartedRecipients(*item.recipientFence);
    }
    void pump() {
        if (parked()) return;
        refreshDownloadBulk();
        if(deliveryHold && clock-holdSince>60000000)throw Fault("broker delivery hold exceeded60 seconds");
        // Readiness is published before DATA, as in the native broker.
        for (auto& c : clients) if (c.handle && c.token) {
            const auto saved = registry.pollSavedRoom(c.token);
            if (saved.room && (saved.room != c.saved.room || saved.state != c.saved.state || saved.reason != c.saved.reason)) {
                Writer w; w.u8(SavedStatus); encodeSavedResult(w, saved); emit(c, w); c.saved = saved;
            }
            if (saved.room && saved.state == SavedRoomState::Rejected) purge(c);
        }
        std::array<bool, 8> blocked{};
        std::array<std::vector<Bus::Completion>, Bus::EndpointCount> retiredBeforeAdmission;
        for (auto i = deferred.begin(); !deliveryHold && i != deferred.end();) {
            auto* c = find(i->handle);
            if (!c || !c->token) { i = deferred.erase(i); continue; }
            const auto slot = static_cast<std::size_t>(c - clients.data());
            if (blocked[slot] || i->due > clock) { blocked[slot] = true; ++i; continue; }
            if (i->ownedOrder) {
                admitOwned(*c, *i);
                i = deferred.erase(i);
                continue;
            }
            Reader r(i->packet); const auto code = r.u8(); const auto token = r.u64();
            if (token != c->token) throw Fault("browser broker retired deferred token");
            if (code == Send || code == SendTerminal || code == BlockSend) {
                const auto m = r.message(code==BlockSend); const auto length = r.u16(); const auto bytes = r.array<512>(); r.end();
                const auto source = registry.currentMp(token);
                if (source.status == Bus::Status::SourceNotReady) {
                    if (code == SendTerminal) c->terminal = 0;
                    i = deferred.erase(i); continue;
                }
                if (source.status != Bus::Status::Ok || source.session != m.source) throw Fault("browser broker source epoch");
                const auto saved = registry.pollSavedRoom(token);
                if (saved.room && (saved.state != SavedRoomState::Ready || saved.session != m.source))
                    throw Fault("browser broker saved epoch");
                if(i->recipientFence&&i->recipientFence->retired){
                    retiredBeforeAdmission[slot].push_back({m,0,Bus::Outcome::Failed,Bus::Reason::RecipientLeft});
                    i=deferred.erase(i);continue;
                }
                const auto result = code == BlockSend
                    ? registry.sendBlock(token,m.targets,bytes,length)
                    : code == SendTerminal
                    ? registry.sendTerminal(token, m.targets, m.port, bytes, length, m.wire_sequence)
                    : registry.send(token, m.targets, m.port, bytes, length, m.wire_sequence);
                if (result.status == Bus::Status::Backpressure || result.status == Bus::Status::MissingRecipient ||
                    result.status == Bus::Status::RecipientNotReady) {
                    if (age(*i, clock) > 5000000) throw Fault("browser broker send admission timeout");
                    blocked[slot] = true; ++i; continue;
                }
                if (result.status != Bus::Status::Ok || result.message.source != m.source || originals.size() >= Bus::MaxInflight ||
                    !originals.emplace(std::make_pair(token, result.message.send_id), m).second)
                    throw Fault("browser broker send mapping");
                if (code == Send) downloadSourceAdmitted(*c,token,m,result.message,bytes,length);
            } else if (code == Ack) {
                const auto domain = r.u64(); const auto receipt = r.token(); r.end();
                if (registry.liveReceiptSessions(token, domain, receipt)) {
                    const auto status = registry.acknowledge(token, domain, receipt);
                    if (status == Bus::Status::Ok) downloadSourceAcked(*c,domain,receipt);
                    if (status != Bus::Status::Ok && status != Bus::Status::InvalidToken && status != Bus::Status::StaleSession)
                        throw Fault("browser broker receive ACK");
                }
                // Stale receipts get NO credit, including a retired multicast.
            } else throw Fault("browser broker deferred code");
            i = deferred.erase(i);
        }
        for (auto& c : clients) if (c.handle && c.token) {
            if (c.watch.id) {
                const auto mask = registry.mpReadyMask(c.token, c.watch.session);
                if (mask != c.watch.mask) {
                    if (c.watch.revision == UINT64_MAX) throw Fault("browser broker watch exhausted");
                    c.watch.mask = mask; ++c.watch.revision;
                    Writer w; w.u8(MpReadyStatus); encodeReadyWatch(w, c.watch); emit(c, w);
                }
            }
            // Opt-in terminal completion must precede the disconnect event.
            if (c.terminal) completions(c);
            for (unsigned n = 0; n < 16; ++n) {
                Event event; bool fault = false;
                if (!registry.pop(c.token, event, fault)) {
                    if (fault) throw Fault("browser broker member queue");
                    break;
                }
                Writer w; w.u8(Member); w.event(event); emit(c, w);
            }
            for(const auto& retired:retiredBeforeAdmission[&c-clients.data()]){
                Writer w;w.u8(Complete);encodeCompletion(w,retired);emit(c,w);
            }
            for (unsigned n = 0; n < 8; ++n) {
                Token domain = 0; const auto result = registry.take(c.token, domain);
                if (result.status != Bus::Status::Ok) break;
                Writer w; w.u8(Receive); encodeDelivery(w, domain, result.delivery); emit(c, w);
            }
            completions(c);
            // SessionRegistry discards nonterminal retired-source completions.
            // Retire their adapter mappings too, preventing reconnect leaks.
            const auto current = registry.currentMp(c.token);
            for (auto i = originals.begin(); i != originals.end();)
                if (i->first.first == c.token && i->second.send_id != c.terminal &&
                    (current.status != Bus::Status::Ok || i->second.source != current.session)) i = originals.erase(i);
                else ++i;
        }
        publishDrains();
    }
};

Broker::Broker(unsigned players, unsigned rtt) : impl(std::make_unique<Impl>(players, rtt)) {}
Broker::Broker(unsigned players, SharingWindow64, unsigned rtt) : Broker(players,rtt) {
    if(Bus::MaxCompletionsPerEndpoint!=64)throw Fault("private sharing64 requires64 real wire credits");
    impl->requireSharingWindow=true;
}
Broker::Broker(unsigned players, SharingPipeline policy, unsigned rtt) : Broker(players,SharingWindow64{},rtt) {
    if(!sharing_policy::validLead(policy.lead))throw Fault("sharing pipeline lead");
    impl->sharingVersion=sharing_policy::PipelineVersion;impl->sharingLead=policy.lead;
}
Broker::Broker(unsigned players,SharingBlocks policy,unsigned rtt):Broker(players,SharingPipeline{policy.lead},rtt){
    impl->sharingVersion=sharing_policy::BlockVersion;
}
Broker::Broker(unsigned players, CoordinatedSnapshots, unsigned rtt) : Broker(players, rtt) { impl->cut = Impl::Cut::Running; }
Broker::Broker(unsigned players,NativeMp,unsigned rtt) : impl(std::make_unique<Impl>(players,rtt,false,true)) {}
Broker::Broker(unsigned players,Dq9SourceLifecycle,unsigned rtt) : impl(std::make_unique<Impl>(players,rtt,false,true,Impl::SourceLifecycle::Dq9)) {}
Broker::Broker(unsigned players,RofSourceLifecycle,unsigned rtt) : impl(std::make_unique<Impl>(players,rtt,false,true,Impl::SourceLifecycle::Rof)) {}
Broker::Broker(unsigned players,CoordinatedRf,unsigned rtt) : impl(std::make_unique<Impl>(players,rtt,true,false)) {}
Broker::~Broker() = default;
Broker::Handle Broker::attach() {
    if (impl->failed || !impl->nextHandle || (impl->cut != Impl::Cut::Disabled && impl->cut != Impl::Cut::Running)) return 0;
    for (unsigned n = 0; n < impl->capacity; ++n) if (!impl->clients[n].handle) {
        auto& c = impl->clients[n]; c = {}; c.handle = impl->nextHandle++;
        c.fenced = impl->incarnation != 1; return c.handle;
    }
    return 0;
}
bool Broker::detach(Handle h) {
    auto* c = impl->find(h);
    if (!c || impl->failed) return false;
    return impl->attempt([&] {
        if (impl->cut != Impl::Cut::Disabled && impl->cut != Impl::Cut::Running)
            throw Fault("browser snapshot participant lost");
        if (c->token) impl->registry.close(c->token);
        impl->sharingClaims[static_cast<unsigned>(c-impl->clients.data())]=false;
        impl->purge(*c); impl->retireDeferredRecipients(); impl->refreshOwnedFences(); *c = {}; impl->pump();
    });
}
bool Broker::receive(Handle h, const Bytes& bytes, std::uint64_t now) {
    return impl->attempt([&] {
        impl->time(now); auto* c = impl->find(h);
        const auto limit=impl->nativeMpCohort&&!bytes.empty()&&bytes[0]==NativeMpControl?NativeMpMaxWire:
            impl->rfCohort&&!bytes.empty()&&bytes[0]==RfControl?tape::MaxValueBytes:std::size_t(1024);
        if (!c || bytes.empty() || bytes.size() > limit) throw Fault("browser broker input");
        auto body = bytes;
        if (c->fenced) consumeIncarnation(body, impl->incarnation);
        if (!impl->registry.dispatchInIncarnation(impl->incarnation, [&](SessionRegistry&) {
            impl->packet(*c, body); impl->pump();
        })) throw Fault("browser broker retired incarnation");
    });
}
bool Broker::tick(std::uint64_t now) { return impl->attempt([&] { impl->time(now); impl->pump(); }); }
bool Broker::setDeliveryTiming(unsigned rtt, bool hold, std::uint64_t now) {
    return impl->attempt([&] {
        impl->time(now);
        if((impl->nativeMpCohort||impl->rfCohort)&&(rtt||hold))
            throw Fault("native campaign artificial delay/hold unsupported");
        if(rtt>1000 || (impl->cut!=Impl::Cut::Disabled&&impl->cut!=Impl::Cut::Running))
            throw Fault("broker delivery timing configuration");
        // Releasing an expired hold cannot bypass the same limit as tick().
        if(impl->deliveryHold&&impl->clock-impl->holdSince>60000000)
            throw Fault("broker delivery hold exceeded60 seconds");
        impl->delayUs=rtt*500;
        if(hold&&!impl->deliveryHold)impl->holdSince=impl->clock;
        impl->deliveryHold=hold;
        impl->pump();
    });
}
std::size_t Broker::pendingRecords() const { return impl->deferred.size() + impl->downloadBulk.output.size(); }
const Broker::Bytes* Broker::peek(Handle h) const {
    const auto* c = impl->find(h);
    if (impl->failed || !c) return nullptr;
    if (!c->output.empty()) return &c->output.front();
    return impl->downloadBulkReady(h) ? &impl->downloadBulk.output.front().bytes : nullptr;
}
bool Broker::pop(Handle h) {
    auto* c = impl->find(h);
    if (!peek(h)) return false;
    if (c->output.empty()) impl->popDownloadBulk();
    else c->output.pop_front();
    return true;
}
bool Broker::failed() const { return impl->failed; }
bool Broker::bindAbmpDownloadBulk(Handle host, Handle guest, const std::array<std::uint8_t,32>& parentRomSha) {
    constexpr auto hex = [](char ch) { return ch <= '9' ? ch - '0' : ch - 'a' + 10; };
    std::array<std::uint8_t,32> expected{};
    const auto* rom = download_play::wfs_bulk::cache_plan::RomSha;
    for (unsigned i = 0; i < expected.size(); ++i)
        expected[i] = std::uint8_t((hex(rom[2*i]) << 4) | hex(rom[2*i+1]));
    if (impl->failed || impl->capacity != 2 || impl->cut != Impl::Cut::Disabled ||
        impl->incarnation != 1 || impl->requireSharingWindow || impl->nativeMpCohort || impl->rfCohort ||
        impl->endpointOpened || impl->downloadPublisher || impl->downloadBulk.receiver || host == guest ||
        parentRomSha != expected || !impl->find(host) || !impl->find(guest)) return false;
    impl->downloadPublisher = host;
    impl->downloadBulk.receiver = guest;
    return true;
}
std::size_t Broker::maximumRecordBytes() const {
    return impl->nativeMpCohort?NativeMpMaxWire:impl->rfCohort?tape::MaxValueBytes:std::size_t(1024);
}
snapshot::Status Broker::beginSnapshot(std::uint64_t op) {
    using S = snapshot::Status;
    if (impl->nativeMpCohort||impl->rfCohort||impl->nativeMpActive||impl->rfActive||impl->cut == Impl::Cut::Disabled) return S::Unsupported;
    if (impl->deliveryHold) return S::Unsupported;
    if (impl->failed || impl->cut != Impl::Cut::Running || !impl->cohort() || !op || op <= impl->lastOperation)
        return S::NotQuiescent;
    for (const auto& c : impl->clients) if (c.terminal) return S::Unsupported;
    impl->operation = op; impl->cut = Impl::Cut::Preparing; return S::Ok;
}
bool Broker::snapshotFrozen(std::uint64_t op) const {
    if (impl->failed || !op || impl->operation != op || impl->cut != Impl::Cut::Frozen || !impl->cohort()) return false;
    for (const auto& c : impl->clients) if (!c.output.empty()) return false;
    return true;
}
bool Broker::snapshotReleased(std::uint64_t op) const {
    return !impl->failed && op && impl->lastOperation == op && impl->cut == Impl::Cut::Running;
}
bool Broker::emptyPreparation(std::uint64_t op) {
    if (!snapshotFrozen(op) || !impl->deferred.empty() || !impl->originals.empty()) return false;
    for (const auto& c : impl->clients) if (c.terminal || c.watch.id) return false;
    try {
        // Export under the actual registry lock, including its terminal-state
        // rejection. Decoding uses our native codec, never a JS queue estimate.
        Bytes bytes;
        auto guard = impl->registry.quiesceForSnapshot();
        if (impl->registry.exportSnapshot(guard, bytes) != snapshot::Status::Ok) return false;
        const auto state = snapshot::RegistryCodec::decode(bytes);
        for (const auto& e : state->endpoints) if (e.token && (e.fault || e.count)) return false;
        for (const auto& medium : state->media) {
            for (const auto& send : medium.sends) if (send.used) return false;
            for (const auto& e : medium.endpoints) {
                if (e.inflight) return false;
                for (const auto& completion : e.completions)
                    if (completion.event.message.send_id || completion.ready) return false;
            }
        }
        return true;
    } catch (...) { return false; }
}
snapshot::Status Broker::exportSnapshot(std::uint64_t op, Bytes& output) {
    using S = snapshot::Status;
    if (!snapshotFrozen(op)) return S::NotQuiescent;
    for (const auto& c : impl->clients) {
        if (c.terminal) return S::Unsupported;
        if (!c.output.empty()) return S::NotQuiescent;
    }
    return checkpoint::attempt([&] {
        checkpoint::Image s;
        s.capacity = impl->capacity; s.rtt = impl->delayUs / 500; s.nextHandle = impl->nextHandle;
        s.incarnation = impl->incarnation; s.operation = op; s.originals = impl->originals;
        for (unsigned i = 0; i < s.capacity; ++i) {
            const auto& c = impl->clients[i]; s.peers.push_back({c.token, c.saved, c.lastSend, c.lastWatch,c.watch});
        }
        for (const auto& d : impl->deferred) {
            const auto* c = impl->find(d.handle); snapshot::require(c != nullptr);
            s.pending.push_back({static_cast<unsigned>(c - impl->clients.data()),
                d.due > impl->frozenAt ? d.due - impl->frozenAt : 0, Impl::age(d, impl->frozenAt), d.packet});
        }
        {
            auto guard = impl->registry.quiesceForSnapshot();
            const auto status = impl->registry.exportSnapshot(guard, s.registry);
            snapshot::require(status == S::Ok, status);
        }
        checkpoint::validate(s); auto bytes = checkpoint::encode(s); output.swap(bytes);
    });
}
snapshot::Status Broker::validateSnapshot(const Bytes& bytes) {
    return checkpoint::attempt([&] { (void)checkpoint::decode(bytes); });
}
snapshot::Status Broker::restoreSnapshot(const Bytes& bytes, std::uint64_t fresh, std::uint64_t op,
                                       std::unique_ptr<Broker>& output) {
    if (output) return snapshot::Status::NotQuiescent;
    return checkpoint::attempt([&] {
        auto s = checkpoint::decode(bytes);
        snapshot::require(fresh > s->incarnation, snapshot::Status::StaleIncarnation);
        snapshot::require(op != 0);
        auto b = std::make_unique<Broker>(s->capacity, CoordinatedSnapshots{}, s->rtt);
        auto& state = *b->impl;
        state.cut = Impl::Cut::Restoring; state.operation = op; state.incarnation = fresh;
        state.nextHandle = s->nextHandle;
        for (unsigned i = 0; i < s->capacity; ++i) {
            auto& c = state.clients[i]; const auto& p = s->peers[i];
            c.token = p.token; c.saved = p.saved; c.lastSend = p.lastSend; c.lastWatch = p.lastWatch;
            c.watch=p.watch;
            c.prepared = true; c.fenced = true;
            // Reserve fresh handles now, without making channels visible.
            snapshot::require(state.nextHandle != 0, snapshot::Status::ResourceLimit);
            const auto reserved = state.nextHandle++;
            state.restoredHandles[i] = reserved;
        }
        for (auto& d : s->pending)
            state.deferred.push_back({state.restoredHandles[d.peer], 0, d.remaining, std::move(d.packet), d.age});
        state.originals.swap(s->originals);
        {
            auto guard = state.registry.quiesceForSnapshot();
            const auto status = state.registry.importSnapshot(guard, s->registry, fresh);
            snapshot::require(status == snapshot::Status::Ok, status);
        }
        output.swap(b);
    });
}
Broker::Handle Broker::attachRestored(std::uint64_t endpoint) {
    if (impl->failed || impl->cut != Impl::Cut::Restoring || !endpoint) return 0;
    for (unsigned i = 0; i < impl->capacity; ++i) {
        auto& c = impl->clients[i];
        if (c.token != endpoint || c.handle) continue;
        const auto handle = impl->restoredHandles[i];
        if (!impl->attempt([&] {
            c.handle = handle;
            if (impl->cohort()) {
                const auto origin = impl->frozenAt;
                impl->freeze(); impl->frozenAt = origin;
            }
        })) return 0;
        return handle;
    }
    return 0;
}
} // namespace melonDS::wm_sdk::browser
