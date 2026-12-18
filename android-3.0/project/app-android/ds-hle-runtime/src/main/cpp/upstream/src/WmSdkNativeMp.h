#pragma once
// EXTERNAL draft: explicit native-MP carrier, separate from JUS274001/v2.
// No guest pointers, title codes, SDK callbacks or automatic capability claim.
#include "WmSdkMessageBus.h"
#include <array>
#include <cstdint>
#include <optional>
#include <memory>
namespace melonDS::wm_sdk::native_mp {
using Bus=wm_prototype::MessageBus;
inline constexpr uint16_t Version=4;
inline constexpr uint32_t Sdk402Contract=0x402001;
inline constexpr uint32_t EotApplicationContract=0xe07005; // independent CFIP DataSharing13 only
inline constexpr uint32_t EotLinkedMpContract=0xe07004; // independently owned EOT linked no-app-DATA subset
inline constexpr uint32_t Sm64NativeContract=0x640211; // independent ASMP2.11 / explicit Download211 wire owner
inline constexpr uint32_t EotParentCycleContract=0xe07003; // independent EOT parent no-app-DATA cycle
inline constexpr uint32_t EotMemberContract=0xe07002; // EOT first-member events only, MP DATA remains unsupported
inline constexpr uint32_t AcwwColdContract=0xac7701; // independent ADMP2.65 cold controls only
inline constexpr uint32_t EotEmptyContract=0xe07001; // independently pinned CFIP empty-host control/beacon only; no DATA/MP101/102
inline constexpr uint32_t Sdk320Contract=0x320001;
inline constexpr uint32_t Sdk400Contract=0x400001; // distinct owner/policy, never402 alias
inline constexpr uint32_t Dq9AssociationContract=0xd09003; // explicit virtual association from released native scan receipts; no MP
inline constexpr uint32_t Dq9MpSetupContract=0xd09004; // actual Registry MP setup only; no MP101/102/DATA/RX admission
inline constexpr uint32_t Dq9RawMpContract=0xd09005; // independently pinned DQ empty101/102 + actual Bank leases; no API0F/DATA
inline constexpr uint32_t Dq9ApplicationContract=0xd09006; // explicit YDQP normal DataSharing468/116 and true Bank/Tx leases
inline constexpr bool dqMpContract(uint32_t c){return c==Dq9MpSetupContract||c==Dq9RawMpContract||c==Dq9ApplicationContract;}
inline constexpr bool dqAssociationContract(uint32_t c){return c==Dq9AssociationContract||dqMpContract(c);}
inline constexpr bool dqColdContract(uint32_t c){return c==0xd09002||dqAssociationContract(c);}
inline constexpr uint32_t Dq9ManagementContract=0xd09002; // complete management/cold scan only, no association/MP
inline constexpr uint32_t Dq9BeaconContract=0xd09001; // distinct, beacon-only; no MP admission
inline constexpr unsigned MaxOwners=4,MaxDescriptors=32,MaxFrameBytes=516;
// Actual SDK402 boot: indication FIFO+28 has FOUR pending records (plus
// worker-owned active); mixed request/work FIFO+88 has32. Never conflate them.
inline constexpr unsigned MaxIndications=4,MaxWork=32;
inline constexpr bool ServiceReady=false;
enum class Status:uint8_t {Unsupported,Ready,Pending,Deferred,Busy,Stale,Rejected,Backpressure,Exhausted};
enum class Operation:uint8_t {Claim,BindMp,Enqueue,PrepareChild,PollParent,TakeIndication,ReleaseIndication,ReleaseDescriptor,Retire,BindBeacon,PublishBeacon,TakeBeacon,ReleaseBeacon,EndParent,BindScanReceiver,TakeScanFrame,ReleaseScanFrame,EndScanReceiver,PublishManagement,SealScanReceiver,TakeRound};
inline bool coldOperation(Operation op){return op>=Operation::BindScanReceiver&&op<=Operation::SealScanReceiver;}
enum class Policy:uint8_t {Sdk402283,Sdk400Contra283,Sdk400Phantom278,Sdk320Cra278,Sdk320Rof278,Dq9Beacon283,Dq9Management283,EotEmpty283,EotMember283,Dq9Association283,Dq9MpSetup283,AcwwCold265=11,EotParentCycle283=12,Dq9Raw283=13,EotLinkedMp283=14,EotApplication283=15,Sm64Native211=16,Dq9Application283=17};
struct Parameters {
 Policy policy=Policy::Sdk402283;
 uint16_t parentPayload=0,childPayload=0,parentCapacity=0,childCapacity=0;
 uint16_t parentCount=260,childCount=240,minimum=1,maximum=6;
 uint16_t effectiveMask=0,effectiveSingle=0,retry=0;
};
inline bool familyPolicy(uint32_t contract,Policy policy){
 return (contract==Sdk402Contract&&policy==Policy::Sdk402283)
  ||(contract==Sdk400Contract&&(policy==Policy::Sdk400Contra283||policy==Policy::Sdk400Phantom278))
  ||(contract==Sdk320Contract&&(policy==Policy::Sdk320Cra278||policy==Policy::Sdk320Rof278))
  ||(contract==Dq9BeaconContract&&policy==Policy::Dq9Beacon283)
  ||(contract==Dq9ManagementContract&&policy==Policy::Dq9Management283)
  ||(contract==AcwwColdContract&&policy==Policy::AcwwCold265)
  ||(contract==EotEmptyContract&&policy==Policy::EotEmpty283)
  ||(contract==EotMemberContract&&policy==Policy::EotMember283)
  ||(contract==Dq9AssociationContract&&policy==Policy::Dq9Association283)
  ||(contract==Dq9MpSetupContract&&policy==Policy::Dq9MpSetup283)
  ||(contract==EotParentCycleContract&&policy==Policy::EotParentCycle283)
  ||(contract==Dq9RawMpContract&&policy==Policy::Dq9Raw283)
  ||(contract==EotLinkedMpContract&&policy==Policy::EotLinkedMp283)
  ||(contract==EotApplicationContract&&policy==Policy::EotApplication283)
  ||(contract==Sm64NativeContract&&policy==Policy::Sm64Native211)
  ||(contract==Dq9ApplicationContract&&policy==Policy::Dq9Application283);
}
inline unsigned policyOwners(Policy policy){return policy==Policy::Sdk320Cra278||policy==Policy::Dq9Application283?2:MaxOwners;}
// A finite, explicit first controller subset. Unsupported modes/geometry must
// refuse before a native pack or network admission, never clamp/succeed.
inline bool supported(Parameters p,uint32_t contract=Sdk402Contract){
 if(contract==AcwwColdContract)return false; // no association/MP geometry admitted
 if(contract==Dq9BeaconContract||(dqColdContract(contract)&&contract!=Dq9RawMpContract&&contract!=Dq9ApplicationContract)||contract==EotEmptyContract||contract==EotMemberContract)return false; // MP ABI/geometry not yet qualified
 const bool family=familyPolicy(contract,p.policy);
 if(contract==Sm64NativeContract){
  const bool download=p.parentPayload==510&&p.childPayload==8&&p.minimum==16;
  const bool versus=p.parentPayload==512&&p.childPayload==32&&p.minimum>=1&&p.minimum<=16;
  return family&&(download||versus)&&p.parentCapacity==unsigned(p.parentPayload)+4
   &&p.childCapacity==unsigned(p.childPayload)+2&&p.parentCount==260&&p.childCount==240
   &&p.minimum==p.maximum&&!p.effectiveMask&&!p.effectiveSingle&&!p.retry;
 }
 if((contract==EotLinkedMpContract||contract==EotApplicationContract)&&p.minimum!=1)return false;
 if(contract==EotParentCycleContract||contract==EotLinkedMpContract||contract==EotApplicationContract)return family&&p.parentPayload==452&&p.childPayload==112&&p.parentCapacity==456&&p.childCapacity==114&&p.parentCount==260&&p.childCount==240&&(p.minimum==1||p.minimum==6)&&p.maximum==6&&!p.effectiveMask&&!p.effectiveSingle&&!p.retry;
 // For SDK402 the historical minimum field transports native7C2=current.
 const bool frequency=(p.policy==Policy::Sdk402283||(p.policy==Policy::Dq9Raw283||p.policy==Policy::Dq9Application283))?((p.minimum==1&&(p.maximum==1||p.maximum==6))||(p.minimum==6&&p.maximum==6))
  :p.policy==Policy::Sdk400Phantom278?(p.minimum==2&&p.maximum==2):(p.minimum==1&&p.maximum==6);
 const bool modes=contract==Sdk320Contract?(p.effectiveMask==0&&p.effectiveSingle==0&&p.retry==0):(p.policy==Policy::Sdk402283||(p.policy==Policy::Dq9Raw283||p.policy==Policy::Dq9Application283))?(p.effectiveMask==0&&p.effectiveSingle==0)
  :(p.effectiveMask<=1&&(p.effectiveSingle<=1||p.effectiveSingle==0xff));
 const bool window=contract!=Sdk320Contract||(p.policy==Policy::Sdk320Cra278?(p.parentPayload==512&&p.childPayload==252):(p.parentPayload==452&&p.childPayload==112));
 const bool dq=contract==Dq9RawMpContract||contract==Dq9ApplicationContract;const bool application=contract!=Dq9ApplicationContract||(p.parentPayload>=468&&p.childPayload>=116);return application&&family&&frequency&&modes&&window&&(dq||p.parentPayload)&&(dq||p.childPayload)&&p.parentPayload<=512&&p.childPayload<=512
  &&p.parentCapacity==unsigned(p.parentPayload)+4&&p.childCapacity==unsigned(p.childPayload)+2
  &&p.parentCapacity<=MaxFrameBytes&&p.childCapacity<=MaxFrameBytes
  &&(dq?(!(p.parentCapacity&1)&&!(p.childCapacity&1)&&p.parentCount==255&&p.childCount==235&&p.retry<=255):(p.parentCount==260&&p.childCount==240));
}
struct TargetFence {uint64_t endpoint=0,link=0,startOrdinal=0;Bus::Session mp{};};
// Association identity comes from the actual registry open/connect, never
// token-to-MAC/AID synthesis. Bind freezes it for this MP epoch. Channel changes
// or association replacement during a round are outside this first PHY model.
struct RadioIdentity {
 uint64_t endpoint=0,link=0,startOrdinal=0;Bus::Session mp{};
 std::array<uint8_t,6> mac{},bssid{};uint16_t channel=0;
};
struct EndpointView {uint64_t endpoint=0,parent=0,link=0,startOrdinal=0;uint16_t aid=0;Bus::Session mp{};std::array<uint8_t,6> mac{},bssid{};uint16_t channel=0;uint64_t advertisement=0;bool advertising=false;uint16_t beaconIntervalTu=0;};
inline bool sameRadio(const RadioIdentity&a,const RadioIdentity&b){return a.endpoint==b.endpoint&&a.link==b.link&&a.startOrdinal==b.startOrdinal&&a.mp==b.mp&&a.mac==b.mac&&a.bssid==b.bssid&&a.channel==b.channel;}
inline RadioIdentity radioIdentity(const EndpointView&v){return {v.endpoint,v.link,v.startOrdinal,v.mp,v.mac,v.bssid,v.channel};}
enum class PhyModel:uint8_t {Loopback0Rtt=1};
// Explicit virtual PHY input, not a reading of Wifi::USCounter/USTimestamp.
// timestampUs and counterUs remain distinct; reset/counter-control is excluded.
struct PhyObservation {PhyModel model=PhyModel::Loopback0Rtt;uint64_t timestampUs=0;uint32_t counterUs=0;uint16_t featureFlags=2,rate=20,rssi=0;};
// BEACON v4 is a separate physical event, never a side effect of MP102.
// The announcement identity survives StopMP; MP epoch is an observation at
// production and reception, not an invented prerequisite for a beacon.
struct BeaconIdentity {
 uint64_t endpoint=0,link=0,advertisement=0;
 std::array<uint8_t,6> mac{},bssid{};uint16_t channel=0;
};
inline bool sameBeaconIdentity(const BeaconIdentity&a,const BeaconIdentity&b){return a.endpoint==b.endpoint&&a.link==b.link&&a.advertisement==b.advertisement&&a.mac==b.mac&&a.bssid==b.bssid&&a.channel==b.channel;}
enum class BeaconModel:uint8_t {Tu1024Quantized0Rtt=1};
struct BeaconSchedule {
 BeaconModel model=BeaconModel::Tu1024Quantized0Rtt;BeaconIdentity parent{};
 uint64_t anchorFrame=0,anchorTick64=0;uint16_t intervalTu=0;
};
inline uint64_t beaconPeriodTick64(uint16_t tu){return (uint64_t(tu)*1024*33513982+63999999)/64000000;}
struct Beacon {
 uint64_t lease=0,ordinal=0,scheduledTick64=0,producedFrame=0,producedTick64=0;
 BeaconSchedule schedule{};Bus::Session sourceMp{};RadioIdentity receiver{};uint16_t receiverAid=0;
 // Native serializer reads these two words independently. This metadata is
 // NOT a fabricated complete DD08 IE: actual beacons may carry GameInfo.
 uint16_t nativeBeaconWord=0,vSyncReference=0;
 // Receive-side virtual PHY observation is assigned only by the copied
 // beacon producer, never from MP102. Counter and timestamp stay distinct.
 PhyObservation phy{};
};

// Separate cold receiver identity. No AID/MP epoch/association is invented.
// Actor Bind sends zero endpoint/link/mac; the coordinator fills the actual
// current endpoint identity in its binding receipt. serial is the real scan
// task token, not an application PC or a control-registry discovery token.
struct ScanWindow {
 uint64_t endpoint=0,link=0,serial=0,frame=0,tick64=0;
 std::array<uint8_t,6>mac{},filter{};uint16_t channel=0;
};
struct ManagementBeacon {Beacon beacon{};uint16_t length=0;std::array<uint8_t,512>bytes{};};
struct ScanReception {uint64_t lease=0;ScanWindow window{};ManagementBeacon emission{};PhyObservation phy{};};

struct Offer {
 Bus::Session source{};uint64_t order=0;uint16_t original=0,initialTargets=0,port=0,priority=0,length=0;
 // original is the native immutable16-bit node+4 (includingFFFF).
 // initialTargets is the actual node+6 at enqueue, NOT later membership.
 // METADATA ONLY. Native0F queues a pointer without reading its payload.
 // Actual owned bytes enter through Frame at EACH real native pack boundary.
};
// Original211 parent DATA may name no recipients. This is metadata only:
// all ordinary source/order/port/size checks remain mandatory, and it grants
// neither a DATA delivery nor an ACK. A child still forces destination1.
inline bool zeroSm64ParentDestination(uint32_t contract,const Offer& offer){
 return contract==Sm64NativeContract&&offer.source.epoch&&!offer.source.aid
  &&!offer.original&&!offer.initialTargets;
}
struct Selection {uint64_t order=0;uint16_t targets=0,sdkSequence=0xffff,before=0,after=0,offset=0,length=0;bool first=false;};
struct Frame {
 Bus::Session source{};uint64_t serial=0,frame=0,tick64=0;uint16_t line=0;
 uint16_t command=0,words=0,header=0,length=0,targets=0,selectionCount=0;
 uint16_t trigger=0,credit=0,budget=0; // actual owner work/counts, never clamped or accrued by carrier
 std::array<uint8_t,20> parameters{};
 std::array<uint8_t,MaxFrameBytes> bytes{};
 std::array<Selection,MaxDescriptors> selections{};
};
struct Admission {
 uint64_t endpoint=0,revision=0,frameSerial=0,order=0;Bus::Message message{};
 uint16_t sdkSequence=0xffff;
};
// A bank is built only for a real accepted native parent poll. responded
// records replies produced AFTER an addressed poll was copied into its
// epoch-owned receiver bank (including serialized actual default0),
// while prepared records101 slots2+. No-responseFFFF is neither. A prepared
// empty child slot has header+body length2; a missing/default slot is length0.
// Delivery objects are REAL Bus.take copies, not Enqueue/Offer data. Once
// copied to this epoch-owned radio bank, the carrier ACKs the actual tokens;
// its bank lease survives the independent SDK callbacks. Do not ACK twice.
struct Bank {
 uint64_t lease=0,round=0;Bus::Session recipient{};bool parent=false;
 Frame parentFrame{};std::array<Frame,MaxOwners> childFrames{};
 std::array<RadioIdentity,MaxOwners> radio{};PhyObservation phy{};
 uint16_t associated=0,responded=0,prepared=0,deliveryCount=0;
 std::array<Bus::Delivery,Bus::MaxBatch> deliveries{};
};
struct Tx {
 uint64_t lease=0,round=0,frameSerial=0;Bus::Session source{};
 uint16_t missing=0,prepared=0,recordWords=24;
 // frameSerial0 is the real MPAck of a default/unprepared child response;
 // Its real default PHY response clears HardwareMissing; native8E0 still
 // prevents an API81 receipt. A no-response bank entry remainsFFFF, distinct0.
 // Radio result is not ARM9 callback completion. Actual deliveries must first
 // be copied to an owned epoch-bound bank before ACK; the bank then survives
 // all SDK callback leases. Neither Offer nor a zero/default reply is ACK.
};
struct Request {
 uint16_t version=Version;uint32_t contract=Sdk402Contract;Operation op=Operation::Claim;
 Bus::Session source{};Parameters parameters{};std::array<uint16_t,8> seeds{};
 Offer offer{};Frame frame{};BeaconSchedule beaconSchedule{};Beacon beacon{};uint64_t lease=0,order=0,tick64=0;
 ScanWindow scanWindow{};ManagementBeacon management{};
};
// One atomic take of already produced child182/185 records, with distinct DQ contract validators.
// The leases remain separate; callback/native return does not release either.
struct RoundPair {Bank bank;Tx tx;};
inline bool validRoundPair(const RoundPair&p){const auto&b=p.bank;const auto&t=p.tx;const unsigned aid=b.recipient.aid;return b.lease&&t.lease&&b.lease!=t.lease&&b.round&&b.round==t.round&&!b.parent&&aid>0&&aid<4&&b.recipient==t.source&&t.recordWords==24&&t.prepared==b.prepared&&t.missing==uint16_t(b.parentFrame.targets&~b.responded)&&bool(t.frameSerial)==bool(b.prepared&(1u<<aid))&&!b.deliveryCount&&!b.parentFrame.length&&!b.parentFrame.selectionCount&&(b.parentFrame.header&~0x8000u)==0;}
// D09006 is a separate, finite title route. No other contract gains op20/kind7.
// Both native packers/port consumers are qualified independently on YDQP.
inline bool dqApplicationFrame(const Frame&f,bool child){
 if(!f.source.epoch||f.source.aid!=(child?1:0)||!f.serial||f.command!=(child?0x101:0x102)||f.words!=(child?4:10)||f.targets!=(child?1:2)||f.selectionCount>1)return false;
 const auto r16=[&](unsigned a){return uint16_t(f.parameters[a]|unsigned(f.parameters[a+1])<<8);};
 if(child){if(r16(0)!=f.length||r16(2)!=f.header)return false;for(unsigned i=4;i<20;++i)if(f.parameters[i])return false;}
 else{if(r16(4)<120||r16(4)>516||(r16(4)&1)||r16(0)||r16(2)||r16(6)!=2||r16(12)!=f.length||r16(14)!=f.header)return false;for(unsigned i=16;i<20;++i)if(f.parameters[i])return false;}
 if(!f.selectionCount)return !f.length&&(f.header&~0x8000u)==0;
 const auto&s=f.selections[0];const unsigned length=child?116:468;
 if(f.length!=length+(child?2:4)||uint16_t(f.header&~0x8000u)!=uint16_t((child?0xd00:0x1d00)|(length/2))||!s.order||s.targets!=(child?1:2)||s.offset||s.length!=length||(s.sdkSequence&1))return false;
 if(uint16_t(f.bytes[length]|unsigned(f.bytes[length+1])<<8)!=(s.sdkSequence>>1))return false;
 return child||uint16_t(f.bytes[length+2]|unsigned(f.bytes[length+3])<<8)==2;
}
// Original YDQP Main2B/WL102 shape with no associated child. Checking this
// shape alone does not authorize producing a Bank or sending to a peer.
inline bool dqApplicationEmptyParentFrame(const Frame& f){
 const auto word=[&](unsigned a){return uint16_t(f.parameters[a]|unsigned(f.parameters[a+1])<<8);};
 return f.source.epoch&&!f.source.aid&&f.serial&&f.command==0x102&&f.words==10&&f.trigger==0x2b
  &&!f.targets&&!f.selectionCount&&!f.length&&!(f.header&~0x8000u)
  &&!word(0)&&!word(2)&&word(4)==120&&!word(6)&&!word(12)&&word(14)==f.header
  &&!word(16)&&!word(18)
  &&std::none_of(f.bytes.begin(),f.bytes.end(),[](uint8_t x){return x!=0;});
}
inline bool dqApplicationDelivery(const Bank&b){
 const auto&f=b.parentFrame;if(b.deliveryCount!=f.selectionCount)return false;if(!f.selectionCount)return true;
 const auto&d=b.deliveries[0];const auto&s=f.selections[0];if(!d.token.send_id||d.token.source!=f.source||d.token.recipient!=b.recipient||d.port!=13||d.wire_sequence!=(s.sdkSequence>>1)||d.payload.size()!=468)return false;
 for(unsigned i=0;i<468;++i)if(d.payload.bytes()[i]!=f.bytes[s.offset+i])return false;return true;
}
inline bool validApplicationRoundPair(const RoundPair&p){
 const auto&b=p.bank;const auto&t=p.tx;
 return b.lease&&t.lease&&b.lease!=t.lease&&b.round&&b.round==t.round&&!b.parent&&b.recipient.aid==1&&b.recipient==t.source&&t.recordWords==24&&t.prepared==b.prepared&&t.missing==uint16_t(b.parentFrame.targets&~b.responded)&&bool(t.frameSerial)==bool(b.prepared&2)&&b.associated==2&&b.responded==2&&!(b.prepared&~2u)&&dqApplicationFrame(b.parentFrame,false)&&dqApplicationDelivery(b);
}
inline bool roundContract(uint32_t c){return c==Dq9RawMpContract||c==Dq9ApplicationContract;}
inline bool validRoundPair(const RoundPair&p,uint32_t c){return c==Dq9RawMpContract?validRoundPair(p):c==Dq9ApplicationContract&&validApplicationRoundPair(p);}
struct Response {
 Status status=Status::Unsupported;uint16_t driverError=0;
 // Unified native IND FIFO order. At most ONE of bank/tx in one take reply;
 // four pending records plus one active. Lease IDs bind release to that record.
 std::optional<Bank> bank{};std::optional<Tx> tx{};
 // Schedule is a binding receipt, not a received beacon. Beacon has its own
 // queue and lease; it never occupies WM IND+28 or creates a DATA ACK.
 std::optional<BeaconSchedule> beaconSchedule{};std::optional<Beacon> beacon{};
 std::optional<ScanWindow>scanWindow{};std::optional<ScanReception>scanReception{};
 std::shared_ptr<const RoundPair>round{}; // explicit kind7; never a synthesized ACK
};
inline bool same(Bus::Message a,Bus::Message b){return a.source==b.source&&a.send_id==b.send_id&&a.sequence==b.sequence&&a.port==b.port&&a.targets==b.targets&&a.wire_sequence==b.wire_sequence;}
} // namespace melonDS::wm_sdk::native_mp
