#pragma once
// Private explicit native-MP carrier. Owners supply the qualified native clocks,
// work credits, packet bytes and records. No SDK callback or guest pointer here.
#include "WmSdkNativeMp.h"
#include "WmSdkNativeMpLifecycle.h"
#include "WmSdkNativeMpPhy.h"
#include "WmDq9Management.h"
#include <algorithm>
#include <cstdio>
#include <memory>
#include <vector>
namespace melonDS::wm_sdk::native_mp {
class Coordinator {
 using TargetFences=std::array<TargetFence,MaxOwners>;
 struct Descriptor {
  bool used=false,sequenceBound=false;
  uint16_t sdkSequence=0xffff;
  Offer offer{};
  TargetFences targets{};
  std::optional<uint16_t> firstBroadcastTargets;
 };
 struct Sm64VsWithdrawal {
  Bus::Session parent{};
  TargetFence child{};
  uint64_t serial=0;
 };
 struct RofGuestWithdrawal {
  Bus::Session parent{};
  TargetFence child{};
  uint64_t nextPoll=0;
 };
 struct Sm64PollTargets {
  uint16_t receivers=0,withdrawn=0;
  std::array<TargetFences,MaxDescriptors> fences{};
 };
 struct Event {bool used=false,leased=false;uint64_t ordinal=0;Response value{};};
 struct ScanEvent {bool used=false,leased=false;uint64_t ordinal=0;ScanReception value{};};
 struct Owner {
  uint64_t endpoint=0,link=1,startOrdinal=0,lastOrder=0,lastSerial=0,lastFrame=0,lastTick=0,revision=0;
  uint32_t contract=0;Parameters parameters{};Bus::Session mp{},explicitRetired{},finishingSm64{};
  uint64_t finishingSm64Link=0;RadioIdentity radio{};bool bound=false,poisoned=false;
  std::optional<lifecycle::BindingReceipt>lifecycleBinding;
  std::optional<lifecycle::StopIngressReceipt>stopIngress;
  std::optional<lifecycle::ChildPreparationResetReceipt>childPreparationReset;
  std::optional<lifecycle::QuiescenceReceipt>quiescence;
  std::optional<lifecycle::SendRetireReceipt>sendRetired;
  Bus::Session emptyDqParentAfterDeparture{},parentAtDqChildRetire{};
  TargetFence dqDepartedChild{}; // old AID1 after the real self-Disconnect
  Bus::Session parentAtRofGuestRetire{};
  std::array<RofGuestWithdrawal,MaxOwners> rofGuestWithdrawals{};
  std::array<uint16_t,8> seeds{};std::array<Descriptor,MaxDescriptors> descriptors{};
  std::optional<Frame> prepared;std::array<Event,MaxIndications+1> indications{};
  std::array<Admission,MaxDescriptors> notices{};unsigned noticeCount=0;
  std::optional<BeaconSchedule> beaconSchedule;uint64_t beaconOrdinal=0,beaconFrame=0,beaconTick=0;
  std::optional<ScanWindow>scanWindow;bool scanAccepting=false;uint64_t scanSerial=0;std::array<ScanEvent,5>scanFrames{};
  std::array<ScanReception,16> releasedAssociationFrames{}; // D09003/04 only, bounded unique actual released observations
  std::array<Event,5> beacons{}; // separate virtual queue; never native IND+28
  std::array<Sm64VsWithdrawal,4> sm64VsWithdrawals{};
 };
 std::array<Owner,8> owners{};uint64_t nextLease=1,nextRound=1,nextEvent=1;bool used=false;const lifecycle::Options lifecycleOptions;uint64_t nextLifecycle=1;
 static uint64_t room(const EndpointView& v){return v.parent?v.parent:v.endpoint;}
 Owner* find(uint64_t token){for(auto& x:owners)if(token&&x.endpoint==token)return &x;return nullptr;}
 const Owner* find(uint64_t token)const{for(const auto& x:owners)if(token&&x.endpoint==token)return &x;return nullptr;}
 static const EndpointView* view(uint64_t token,const std::array<EndpointView,8>& views){for(const auto& x:views)if(token&&x.endpoint==token)return &x;return nullptr;}
 static uint16_t word(const Frame& f,unsigned o){return uint16_t(f.bytes[o]|unsigned(f.bytes[o+1])<<8);}
 static uint16_t param(const Frame& f,unsigned o){return uint16_t(f.parameters[o]|unsigned(f.parameters[o+1])<<8);}
 Descriptor* descriptor(Owner& o,uint64_t order){for(auto& d:o.descriptors)if(d.used&&d.offer.order==order)return &d;return nullptr;}
 static unsigned occupied(const Owner& o){unsigned n=0;for(const auto& e:o.indications)n+=e.used;return n;}
 static bool sm64Child(const Owner& o,Bus::Session mp){
  return o.contract==Sm64NativeContract&&o.parameters.policy==Policy::Sm64Native211&&mp.epoch
   &&mp.aid>0&&mp.aid<policyOwners(o.parameters.policy)&&supported(o.parameters,o.contract);
 }
 static unsigned pending(const Owner& o){unsigned n=0;for(const auto& e:o.indications)n+=e.used&&!e.leased;return n;}
 static bool space(const Owner& o,unsigned n){return occupied(o)+n<=MaxIndications+1&&pending(o)+n<=MaxIndications;}
 bool push(Owner& o,Response response){
  if(!space(o,1)||nextEvent==UINT64_MAX||nextLease==UINT64_MAX)return false;
  const auto lease=nextLease++;if(response.bank)response.bank->lease=lease;else if(response.tx)response.tx->lease=lease;else return false;
  for(auto& e:o.indications)if(!e.used){e.used=true;e.ordinal=nextEvent++;e.value=std::move(response);return true;}return false;
 }
 static BeaconIdentity beaconIdentity(const EndpointView&v){return {v.endpoint,v.link,v.advertisement,v.mac,v.bssid,v.channel};}
 static bool sameSchedule(const BeaconSchedule&a,const BeaconSchedule&b){return a.model==b.model&&sameBeaconIdentity(a.parent,b.parent)&&a.anchorFrame==b.anchorFrame&&a.anchorTick64==b.anchorTick64&&a.intervalTu==b.intervalTu;}
 static bool validBeaconParent(const EndpointView&e){return e.endpoint&&e.link&&e.advertisement&&e.advertising&&!e.parent&&!e.aid&&e.mac==e.bssid&&phy::unicast(e.mac)&&e.channel>=1&&e.channel<=13&&e.beaconIntervalTu>=10&&e.beaconIntervalTu<=1000;}
 static bool beaconSpace(const Owner&o){unsigned pending=0,total=0;for(const auto&x:o.beacons)if(x.used){++total;pending+=!x.leased;}return total<5&&pending<4;}
 Response beaconControl(Owner&o,const EndpointView&e,const Request&q,const std::array<EndpointView,8>&views){
  if(q.op==Operation::ReleaseBeacon){for(auto&x:o.beacons)if(x.used&&x.leased&&x.value.beacon&&x.value.beacon->lease==q.lease){x={};return {Status::Ready};}return {Status::Stale};}
  if(q.op==Operation::TakeBeacon){
   Event*oldest=nullptr;for(auto&x:o.beacons)if(x.used&&!x.leased&&(!oldest||x.ordinal<oldest->ordinal))oldest=&x;
   if(!oldest)return {o.poisoned?Status::Rejected:Status::Ready};const auto&b=*oldest->value.beacon;
   // No rebind on AID reuse, MP start or a new association. A held beacon may
   // still be released after departure, but stale metadata cannot be adopted.
   const auto*p=view(b.schedule.parent.endpoint,views);
   if(!e.parent||e.parent!=b.schedule.parent.endpoint||e.endpoint!=b.receiver.endpoint||e.link!=b.receiver.link||e.aid!=b.receiverAid||e.mac!=b.receiver.mac||e.bssid!=b.receiver.bssid||e.channel!=b.receiver.channel
    ||!p||!validBeaconParent(*p)||!sameBeaconIdentity(beaconIdentity(*p),b.schedule.parent))return {Status::Stale};
   oldest->leased=true;return oldest->value;
  }
  if(!validBeaconParent(e)||o.poisoned)return {Status::Rejected};
  if(q.op==Operation::BindBeacon){const auto&in=q.beaconSchedule;
   if(in.model!=BeaconModel::Tu1024Quantized0Rtt||in.parent.endpoint||in.parent.link||in.parent.advertisement||in.parent.channel||in.parent.mac!=std::array<uint8_t,6>{}||in.parent.bssid!=std::array<uint8_t,6>{}
    ||in.intervalTu!=e.beaconIntervalTu||in.anchorTick64>UINT64_MAX/64)return {Status::Rejected};
   auto next=in;next.parent=beaconIdentity(e);
   if(o.beaconSchedule&&sameBeaconIdentity(o.beaconSchedule->parent,next.parent)){
    if(!sameSchedule(*o.beaconSchedule,next))return {Status::Rejected};Response r;r.status=Status::Ready;r.beaconSchedule=*o.beaconSchedule;return r;
   }
   o.beaconSchedule=next;o.beaconOrdinal=o.beaconFrame=o.beaconTick=0;Response r;r.status=Status::Ready;r.beaconSchedule=next;return r;
  }
  if(q.op!=Operation::PublishBeacon)return {Status::Rejected};const auto&b=q.beacon;
  if(!o.beaconSchedule||!sameSchedule(b.schedule,*o.beaconSchedule)||!sameBeaconIdentity(beaconIdentity(e),b.schedule.parent)||b.sourceMp!=e.mp||b.phy.model!=PhyModel::Loopback0Rtt||b.phy.timestampUs||b.phy.counterUs||b.phy.featureFlags!=2||b.phy.rate!=20||b.phy.rssi||b.lease||b.receiverAid||b.receiver.endpoint||b.receiver.link||b.receiver.startOrdinal||b.receiver.mp!=Bus::Session{}||b.receiver.channel||b.receiver.mac!=std::array<uint8_t,6>{}||b.receiver.bssid!=std::array<uint8_t,6>{}
   ||o.beaconOrdinal==UINT64_MAX||b.ordinal!=o.beaconOrdinal+1||b.producedFrame<b.schedule.anchorFrame||b.producedFrame<o.beaconFrame||b.producedTick64<b.schedule.anchorTick64||b.producedTick64<o.beaconTick||b.producedTick64>UINT64_MAX/64)return {Status::Rejected};
  const uint64_t period=beaconPeriodTick64(b.schedule.intervalTu),base=o.beaconOrdinal?o.beaconTick:b.schedule.anchorTick64;
  const uint64_t step=(base-b.schedule.anchorTick64)/period+1;
  if(step>(UINT64_MAX-b.schedule.anchorTick64)/period||b.scheduledTick64!=b.schedule.anchorTick64+step*period||b.producedTick64<b.scheduledTick64)return {Status::Rejected};
  std::array<Owner*,MaxOwners> recipients{};std::array<const EndpointView*,MaxOwners> peers{};unsigned count=0;
  for(const auto&v:views)if(v.parent==e.endpoint){
   auto*peer=find(v.endpoint);if(!peer||!compatible(o.endpoint,v.endpoint)||!v.aid||v.aid>=policyOwners(o.parameters.policy)||!v.link||!phy::unicast(v.mac)||v.mac==e.mac||v.bssid!=e.bssid||v.channel!=e.channel)return {Status::Stale};
   if(!beaconSpace(*peer))return {Status::Busy};recipients[count]=peer;peers[count]=&v;++count;
  }
  if(nextLease>UINT64_MAX-count||nextEvent>UINT64_MAX-count)return {Status::Exhausted};
  // These are actual deep copies of ONE explicitly produced beacon. No Bus
  // send/token/ACK, SDK callback or MP indication is created by this event.
  for(unsigned i=0;i<count;++i){auto copy=b;copy.phy=phy::observe(b.producedTick64);copy.lease=nextLease++;copy.receiver=radioIdentity(*peers[i]);copy.receiverAid=peers[i]->aid;
   auto&peer=*recipients[i];for(auto&x:peer.beacons)if(!x.used){x.used=true;x.ordinal=nextEvent++;x.value.status=Status::Ready;x.value.beacon=copy;break;}
  }
  o.beaconOrdinal=b.ordinal;o.beaconFrame=b.producedFrame;o.beaconTick=b.producedTick64;return {Status::Ready};
 }
 static bool sameScanWindow(const ScanWindow&a,const ScanWindow&b){return a.endpoint==b.endpoint&&a.link==b.link&&a.serial==b.serial&&a.frame==b.frame&&a.tick64==b.tick64&&a.mac==b.mac&&a.filter==b.filter&&a.channel==b.channel;}
 static bool currentScanView(const Owner&o,const EndpointView&e){return o.scanWindow&&e.endpoint==o.scanWindow->endpoint&&e.link==o.scanWindow->link&&e.mac==o.scanWindow->mac&&!e.parent&&!e.aid&&!e.advertising&&!e.mp.epoch;}
 static bool scanSpace(const Owner&o){unsigned total=0,pending=0;for(const auto&x:o.scanFrames)if(x.used){++total;pending+=!x.leased;}return total<5&&pending<4;}
 // Only an owned, player-side Main10 stop may fence future copies on
 // this exact association. Retire changes local MP to empty, not the link.
 bool stoppedDqManagementReceiver(const Owner& child,const EndpointView& current,uint64_t incarnation)const {
  if(!lifecycleOptions.enabled||child.contract!=Dq9ApplicationContract||!child.stopIngress
   ||!lifecycle::valid(*child.stopIngress)||!child.lifecycleBinding)return false;
  const auto& stop=*child.stopIngress;
  const auto& binding=stop.invocation.binding;
  if(stop.invocation.api!=16||binding.incarnation!=incarnation||binding.contract!=child.contract
   ||!lifecycle::same(*child.lifecycleBinding,binding)||!binding.before.parent||!binding.before.aid
   ||binding.before.mp.aid!=binding.before.aid)return false;
  auto before=binding.before;
  if(!current.mp.epoch){
   if(child.bound||child.mp.epoch||child.explicitRetired!=before.mp||!child.sendRetired
    ||!lifecycle::valid(*child.sendRetired)||!lifecycle::same(child.sendRetired->quiet.stopped,stop))return false;
   before.mp={};
  }else if(!child.bound||child.mp!=before.mp)return false;
  return lifecycle::sameView(before,current);
 }
 Response coldControl(Owner&o,const EndpointView&e,const Request&q,const std::array<EndpointView,8>&views,uint64_t incarnation){
  if(q.op==Operation::ReleaseScanFrame){for(auto&x:o.scanFrames)if(x.used&&x.leased&&x.value.lease==q.lease&&x.value.window.serial==q.scanWindow.serial){
   if(dqAssociationContract(o.contract)){
    const auto decode=[](const ScanReception&r){return wmguest::dq9management::fromManagement(std::vector<uint8_t>(r.emission.bytes.begin(),r.emission.bytes.begin()+r.emission.length),r.emission.beacon.schedule.parent.mac,r.phy.rssi);};
    const auto parsed=decode(x.value);if(parsed.result==wmguest::dq9management::Decode::Ok){bool duplicate=false;
     const bool dq9=o.contract==Dq9ApplicationContract;
     for(const auto& released:o.releasedAssociationFrames){
      if(released.lease&&(!dq9||released.window.link==x.value.window.link)
       &&sameBeaconIdentity(released.emission.beacon.schedule.parent,x.value.emission.beacon.schedule.parent)
       &&decode(released).bss==parsed.bss)duplicate=true;
     }
     if(!duplicate){
      ScanReception* slot=nullptr;
      for(auto& released:o.releasedAssociationFrames)if(!released.lease){slot=&released;break;}
      if(!slot&&dq9){
       slot=&o.releasedAssociationFrames[0];
       for(auto& released:o.releasedAssociationFrames)if(released.lease<slot->lease)slot=&released;
      }
      if(slot)*slot=x.value;
     }
    }
   }
   x={};return{Status::Ready};}return{Status::Stale};}
  if(q.op==Operation::BindScanReceiver){
   const auto&in=q.scanWindow;
   if(e.parent||e.aid||e.mp.epoch||e.advertising||!e.link||!phy::unicast(e.mac)||in.endpoint||in.link||in.mac!=std::array<uint8_t,6>{}||!in.serial||in.channel<1||in.channel>13||in.tick64>UINT64_MAX/64)return{Status::Rejected};
   auto next=in;next.endpoint=e.endpoint;next.link=e.link;next.mac=e.mac;
   if(o.scanWindow){if(!o.scanAccepting)return{Status::Stale};if(!sameScanWindow(*o.scanWindow,next))return{Status::Busy};Response r;r.status=Status::Ready;r.scanWindow=*o.scanWindow;return r;}
   if(in.serial<=o.scanSerial)return{Status::Stale};
   for(const auto&x:o.scanFrames)if(x.used)return{Status::Busy};
   if(dqAssociationContract(o.contract)&&o.contract!=Dq9ApplicationContract)o.releasedAssociationFrames={};
   o.scanWindow=next;o.scanAccepting=true;o.scanSerial=in.serial;Response r;r.status=Status::Ready;r.scanWindow=next;return r;
  }
  if(q.op==Operation::TakeScanFrame||q.op==Operation::EndScanReceiver||q.op==Operation::SealScanReceiver){
   if(!currentScanView(o,e)||q.scanWindow.serial!=o.scanWindow->serial)return{Status::Stale};
   if(q.op==Operation::SealScanReceiver){o.scanAccepting=false;return{Status::Ready};}
   if(q.op==Operation::EndScanReceiver){for(const auto&x:o.scanFrames)if(x.used&&x.leased)return{Status::Busy};o.scanFrames={};o.scanAccepting=false;o.scanWindow.reset();return{Status::Ready};}
   ScanEvent*oldest=nullptr;for(auto&x:o.scanFrames)if(x.used&&!x.leased&&(!oldest||x.ordinal<oldest->ordinal))oldest=&x;
   if(!oldest)return{Status::Ready};const auto&s=oldest->value;const auto*p=view(s.emission.beacon.schedule.parent.endpoint,views);
   if(!sameScanWindow(s.window,*o.scanWindow)||!p||!validBeaconParent(*p)||!sameBeaconIdentity(beaconIdentity(*p),s.emission.beacon.schedule.parent))return{Status::Stale};
   oldest->leased=true;Response r;r.status=Status::Ready;r.scanReception=oldest->value;return r;
  }
  if(q.op!=Operation::PublishManagement)return{Status::Unsupported};
  const auto&f=q.management;const auto&b=f.beacon;
  if(!validBeaconParent(e)||o.poisoned||f.length<36||f.length>512||uint16_t(f.bytes[0]|(uint16_t(f.bytes[1])<<8))!=0x80
   ||!std::all_of(f.bytes.begin()+4,f.bytes.begin()+10,[](uint8_t v){return v==0xff;})
   ||!std::equal(e.mac.begin(),e.mac.end(),f.bytes.begin()+10)||!std::equal(e.mac.begin(),e.mac.end(),f.bytes.begin()+16))return{Status::Rejected};
  if(!o.beaconSchedule||!sameSchedule(b.schedule,*o.beaconSchedule)||!sameBeaconIdentity(beaconIdentity(e),b.schedule.parent)||b.sourceMp!=e.mp||b.phy.model!=PhyModel::Loopback0Rtt||b.phy.timestampUs||b.phy.counterUs||b.phy.featureFlags!=2||b.phy.rate!=20||b.phy.rssi||b.lease||b.receiverAid||b.receiver.endpoint||b.receiver.link||b.receiver.startOrdinal||b.receiver.mp!=Bus::Session{}||b.receiver.channel||b.receiver.mac!=std::array<uint8_t,6>{}||b.receiver.bssid!=std::array<uint8_t,6>{}
   ||o.beaconOrdinal==UINT64_MAX||b.ordinal!=o.beaconOrdinal+1||b.producedFrame<b.schedule.anchorFrame||b.producedFrame<o.beaconFrame||b.producedTick64<b.schedule.anchorTick64||b.producedTick64<o.beaconTick||b.producedTick64>UINT64_MAX/64)return{Status::Rejected};
  const uint64_t period=beaconPeriodTick64(b.schedule.intervalTu),base=o.beaconOrdinal?o.beaconTick:b.schedule.anchorTick64;
  const uint64_t step=(base-b.schedule.anchorTick64)/period+1;
  if(step>(UINT64_MAX-b.schedule.anchorTick64)/period||b.scheduledTick64!=b.schedule.anchorTick64+step*period||b.producedTick64<b.scheduledTick64)return{Status::Rejected};
  if(dqMpContract(o.contract)){const auto native=wmguest::dq9management::fromManagement(std::vector<uint8_t>(f.bytes.begin(),f.bytes.begin()+f.length),e.mac,0);if(native.result!=wmguest::dq9management::Decode::Ok)return{Status::Rejected};bool matched=false;for(unsigned at=36;at<f.length;){const unsigned size=f.bytes[at+1];if(f.bytes[at]==0xdd){if(size<8||phy::r16(f.bytes.data()+at+6)!=b.nativeBeaconWord||phy::r16(f.bytes.data()+at+8)!=b.vSyncReference)return{Status::Rejected};matched=true;}at+=2+size;}if(!matched||(b.nativeBeaconWord!=10&&b.nativeBeaconWord!=0xffff))return{Status::Rejected};}
  std::array<Owner*,8>receivers{};unsigned count=0;
  for(const auto&v:views){auto*peer=find(v.endpoint);if(!peer||peer==&o||peer->contract!=o.contract||peer->parameters.policy!=o.parameters.policy||!currentScanView(*peer,v)||!peer->scanAccepting||peer->scanWindow->channel!=e.channel)continue;
   const auto&filter=peer->scanWindow->filter;const bool broadcast=std::all_of(filter.begin(),filter.end(),[](uint8_t x){return x==0xff;});
   if(!broadcast&&filter!=e.mac)continue;if(!scanSpace(*peer))return{Status::Busy};receivers[count++]=peer;
  }
  std::array<Owner*,8>associated{};std::array<const EndpointView*,8>associatedViews{};unsigned associatedCount=0;
  if(dqMpContract(o.contract))for(const auto&v:views)if(v.parent==e.endpoint){auto*peer=find(v.endpoint);
   if(!peer||peer->contract!=o.contract||peer->parameters.policy!=o.parameters.policy||!compatible(o.endpoint,v.endpoint)||!v.aid||v.aid>=4||!v.link||!phy::unicast(v.mac)||v.mac==e.mac||v.bssid!=e.bssid||v.channel!=e.channel)return{Status::Stale};
   if(stoppedDqManagementReceiver(*peer,v,incarnation))continue;
   if(!beaconSpace(*peer))return{Status::Busy};associated[associatedCount]=peer;associatedViews[associatedCount++]=&v;
  }
  if(nextLease>UINT64_MAX-count-associatedCount||nextEvent>UINT64_MAX-count-associatedCount)return{Status::Exhausted};
  // One actual complete publication is copied only to already-active cold
  // receivers. No Registry.scan/connect, history replay, Bus send/ACK, AID,
  // SDK callback, clock or inferred empty/found result exists at this boundary.
  for(unsigned i=0;i<count;++i){auto&peer=*receivers[i];ScanReception copy;copy.lease=nextLease++;copy.window=*peer.scanWindow;copy.emission=f;copy.phy=phy::observe(b.producedTick64);
   for(auto&x:peer.scanFrames)if(!x.used){x.used=true;x.ordinal=nextEvent++;x.value=std::move(copy);break;}
  }
  // The same accepted management emission also reaches current associated
  // D09004 children. These are separate real beacon copies/leases, not MP data.
  for(unsigned i=0;i<associatedCount;++i){auto copy=b;copy.phy=phy::observe(b.producedTick64);copy.lease=nextLease++;copy.receiver=radioIdentity(*associatedViews[i]);copy.receiverAid=associatedViews[i]->aid;for(auto&x:associated[i]->beacons)if(!x.used){x.used=true;x.ordinal=nextEvent++;x.value.status=Status::Ready;x.value.beacon=copy;break;}}
  o.beaconOrdinal=b.ordinal;o.beaconFrame=b.producedFrame;o.beaconTick=b.producedTick64;return{Status::Ready};
 }
 bool samePolicy(const Owner& a,const Owner& b)const {
  return a.contract==b.contract&&a.parameters.policy==b.parameters.policy
   &&a.parameters.parentPayload==b.parameters.parentPayload&&a.parameters.childPayload==b.parameters.childPayload
   &&a.parameters.parentCapacity==b.parameters.parentCapacity&&a.parameters.childCapacity==b.parameters.childCapacity;
 }
 static bool sm64VsParent(const Owner& parent){
  return parent.bound&&parent.contract==Sm64NativeContract&&parent.parameters.policy==Policy::Sm64Native211
   &&parent.parameters.parentPayload==512&&parent.parameters.childPayload==32&&parent.mp.epoch&&!parent.mp.aid;
 }
 static bool sm64WithdrawnOffer(const TargetFence& offer,const TargetFence& child,unsigned aid){
  if(offer.endpoint!=child.endpoint||offer.link!=child.link)return false;
  if(offer.mp.epoch)return offer.startOrdinal==child.startOrdinal&&offer.mp.aid==aid
   &&(!child.mp.epoch||offer.mp==child.mp);
  return offer.startOrdinal==child.startOrdinal
   ||(!child.mp.epoch&&offer.startOrdinal>child.startOrdinal&&offer.startOrdinal-child.startOrdinal==1);
 }
 bool target(TargetFence& f,unsigned aid,const std::array<EndpointView,8>& views,bool& active){
  active=false;const auto* v=view(f.endpoint,views);const auto* o=find(f.endpoint);
  if(!v||!o||o->link!=f.link||v->aid!=aid)return false;
  if(!f.mp.epoch){
   if(o->startOrdinal>f.startOrdinal)return false;
   if(v->mp.epoch){if(o->startOrdinal!=f.startOrdinal)return false;f.mp=v->mp;}
  }else if(v->mp.epoch&&v->mp!=f.mp)return false;
  // StopMP is not an association withdrawal. It does not create a fresh fence.
  active=v->mp.epoch&&v->mp==f.mp&&o->startOrdinal==f.startOrdinal;return true;
 }
 bool validate(Owner& o,const EndpointView& own,const Frame& f,const std::array<EndpointView,8>& views,
               std::array<uint16_t,MaxDescriptors>& live,std::array<uint16_t,8>& nextSeeds,
               Sm64PollTargets* sm64=nullptr,const TargetFence* departedDq=nullptr,const TargetFences* departedRof=nullptr){
  const bool child=own.aid!=0;const auto cap=child?o.parameters.childCapacity:o.parameters.parentCapacity;
  if(!o.bound||f.source!=own.mp||!f.serial||f.serial<=o.lastSerial||f.command!=(child?0x101:0x102)
   ||f.words!=(child?4:10)||f.frame<o.lastFrame||f.tick64<o.lastTick||f.tick64>UINT64_MAX/64||(f.header&0x6000)||f.length>cap||f.length>MaxFrameBytes||(f.length&1)||f.selectionCount>MaxDescriptors
   ||(f.targets&~uint16_t((1u<<policyOwners(o.parameters.policy))-1))||f.line>262||(o.contract==Sm64NativeContract?(f.trigger!=0x1c&&(child||f.trigger!=0x25)):(f.trigger!=0x1c&&f.trigger!=(child?0x2c:0x2b))))return false;
  // Buffer pointers stay solely in the native owner. Only canonical command
  // metadata crosses this boundary; opaque application bytes remain payload.
  if(child){for(unsigned i=4;i<20;++i)if(f.parameters[i])return false;}
  else if(param(f,0)||param(f,2)||param(f,16)||param(f,18))return false;
  if(child){if(f.targets!=1||param(f,0)!=f.length||param(f,2)!=f.header)return false;}
  else if((f.targets&1)||f.targets>14||param(f,4)!=unsigned(o.parameters.childCapacity)+2||param(f,6)!=f.targets
           ||param(f,12)!=f.length||param(f,14)!=f.header)return false;
  nextSeeds=o.seeds;unsigned pos=0;uint16_t header=f.header;
  for(unsigned i=0;i<f.selectionCount;++i){const auto& s=f.selections[i];auto* d=descriptor(o,s.order);
   if(!d||d->offer.source!=own.mp||s.offset!=pos||s.length!=((d->offer.length+1)&~1u)||!s.length||s.length>512
    ||s.length!=((header&255)?unsigned(header&255)*2:512u)||d->offer.port!=((header>>8)&15)||s.targets>14+(child?1:0)
    ||(child&&s.targets!=1)||(!child&&(s.targets&1)))return false;
   const bool masked=header&0x1000;
   const bool broadcast=sm64&&(d->offer.original==0xfffe||d->offer.original==0xffff);
   // The stock VS packer treats both broadcast encodings as unmasked.
   const bool mayExpand=broadcast&&!d->firstBroadcastTargets
    &&o.parameters.parentPayload==512&&o.parameters.childPayload==32;
   const auto allowed=d->firstBroadcastTargets.value_or(d->offer.initialTargets);
   const auto added=uint16_t(s.targets&~allowed);
   if(added&&(!mayExpand||masked||(added&~f.targets)||(sm64&&(added&sm64->withdrawn))))return false;
   for(unsigned j=0;j<i;++j)if(f.selections[j].order==s.order)return false;
   if(pos+s.length>f.length)return false;pos+=s.length;
   if(d->offer.port&8){
    if(pos+2>f.length||word(f,pos)!=(s.sdkSequence>>1)||s.sdkSequence&1)return false;
    if(s.first){if(d->sequenceBound)return false;const unsigned n=d->offer.port&7;if(s.before!=nextSeeds[n]||s.after!=uint16_t(s.before+1)||s.sdkSequence!=uint16_t(s.before<<1))return false;nextSeeds[n]=s.after;}
    else if(!d->sequenceBound||s.sdkSequence!=d->sdkSequence||s.before||s.after)return false;
    pos+=2;
   }else if(s.sdkSequence!=0xffff||s.before||s.after||s.first)return false;
   if(masked){if(child||pos+2>f.length||word(f,pos)!=s.targets)return false;pos+=2;}
   else if(!child){
    if(o.contract==Sm64NativeContract){if(!broadcast&&s.targets!=allowed)return false;}
    else if(s.targets!=0xfffe)return false;
   }
   // ASMP resolves an unmasked broadcast at pack time. Keep the earlier
   // identities and tentatively capture new ones until the real poll succeeds.
   auto& fences=sm64?sm64->fences[i]:d->targets;
   if(sm64)fences=d->targets;
   uint16_t mask=0;
   for(unsigned aid=0;aid<MaxOwners;++aid){
    const auto bit=uint16_t(1u<<aid);
    if(!(s.targets&bit))continue;
    auto& fence=fences[aid];
    if(added&bit){
     const auto member=std::find_if(views.begin(),views.end(),[&](const EndpointView& v){return v.endpoint&&v.parent==own.endpoint&&v.aid==aid;});
     const auto* peer=member==views.end()?nullptr:find(member->endpoint);
     if(fence.endpoint||!peer||!compatible(own.endpoint,member->endpoint)||(!member->mp.epoch&&peer->startOrdinal==UINT64_MAX))return false;
     fence={member->endpoint,peer->link,peer->startOrdinal+uint64_t(!member->mp.epoch),member->mp};
    }
    bool active=false;
    if(departedDq&&aid==1){
     if(fence.endpoint!=departedDq->endpoint||fence.link!=departedDq->link||
        fence.startOrdinal!=departedDq->startOrdinal||fence.mp!=departedDq->mp)return false;
     continue;
    }
    if(departedRof&&(*departedRof)[aid].endpoint){
     const auto& old=(*departedRof)[aid];
     if(fence.endpoint!=old.endpoint||fence.link!=old.link||fence.startOrdinal!=old.startOrdinal||fence.mp!=old.mp)return false;
     continue;
    }
    if(sm64&&(sm64->withdrawn&bit)){
     if(!sm64WithdrawnOffer(fence,o.sm64VsWithdrawals[aid].child,aid))return false;
     continue;
    }
    if(sm64&&!(f.targets&bit)){
     // An explicit destination whose old link really left can remain in
     // the encoded node mask. No physical Bank reaches that AID.
     auto oldFence=fence;
     if(target(oldFence,aid,views,active))continue;
     const auto* oldView=view(fence.endpoint,views);
     const auto* oldOwner=find(fence.endpoint);
     const bool withdrawn=fence.endpoint&&((!oldView&&!oldOwner)
      ||(oldOwner&&oldOwner->link>fence.link&&(!oldView||oldView->parent!=own.endpoint||oldView->aid!=aid)));
     if(!withdrawn||std::any_of(views.begin(),views.end(),[&](const EndpointView& v){
      return v.endpoint&&v.parent==own.endpoint&&v.aid==aid;
     }))return false;
     continue;
    }
    if(!target(fence,aid,views,active))return false;
    if(active){const auto* destination=find(fence.endpoint);if(destination&&destination->stopIngress)return false;mask|=bit;}
   }
   // A child parses the copied native bytes independently of Bus delivery.
   if(sm64&&mask!=(masked?uint16_t(s.targets&sm64->receivers):sm64->receivers))return false;
   live[i]=mask;
   if(i+1<f.selectionCount){if(pos+2>f.length)return false;header=word(f,pos);if(header&0xe000)return false;pos+=2;}
  }
  return pos==f.length&&(f.selectionCount||f.length==0);
 }
 // One actual poll transaction. Every application message is admitted by the
 // genuine Bus, then taken/copied into an epoch-owned bank and ACKed there.
 // No Offer, default reply or ARM9 callback can produce a radio receipt.
 Response poll(Owner& parent,const EndpointView& own,const Frame& frame,const std::array<EndpointView,8>& views,Bus& bus){
  std::array<const EndpointView*,MaxOwners> recipients{};std::array<Owner*,MaxOwners> os{};
  std::array<Frame,MaxOwners> frames{};std::array<std::array<uint16_t,MaxDescriptors>,MaxOwners> live{};
  std::array<std::array<uint16_t,8>,MaxOwners> seeds{};uint16_t associated=0,responded=0,prepared=0;
  recipients[0]=&own;os[0]=&parent;frames[0]=frame;
  // Member is delivered before the owner may process IRQ85. Its original
  // WL102 can still address the departed AID while its local bitmap is old.
  const auto& old=parent.dqDepartedChild;
  const TargetFence* departedDq=nullptr;
  if(parent.contract==Dq9ApplicationContract&&old.endpoint&&frame.targets==2&&
     frame.source==parent.emptyDqParentAfterDeparture&&
     std::none_of(views.begin(),views.end(),[&](const EndpointView& e){return e.parent==own.endpoint;})){
   const auto* former=view(old.endpoint,views);
   if(!former||(!former->parent&&!former->aid&&!former->mp.epoch&&
                former->link==old.link+1&&former->startOrdinal==old.startOrdinal))departedDq=&old;
  }
  uint16_t withdrawn=departedDq?2:0,rofMissing=0;
  TargetFences departedRof{};
  if(rof(parent)&&lifecycleOptions.enabled&&lifecycleOptions.rofGuestEndMp&&frame.source==parent.mp&&frame.selectionCount<=MaxDescriptors){
   for(unsigned aid=1;aid<MaxOwners;++aid){
    const auto bit=uint16_t(1u<<aid);
    const auto& cut=parent.rofGuestWithdrawals[aid];
    if(!cut.nextPoll||cut.parent!=parent.mp||cut.nextPoll!=frame.serial)continue;
    bool touched=frame.targets&bit,freshIntent=false;
    for(unsigned i=0;i<frame.selectionCount;++i){
     const auto& s=frame.selections[i];
     if(!(s.targets&bit))continue;
     touched=true;
     const auto* d=descriptor(parent,s.order);
     if(!d)continue;
     auto fence=d->targets[aid];
     bool active=false;
     if(fence.endpoint&&target(fence,aid,views,active)&&active)freshIntent=true;
    }
    // With no selected descriptor pinned to the current link, the first
    // retained command can still address the old physical slot. Never copy
    // that command to a reused AID or rebind an old descriptor to the new link.
    if(touched&&!freshIntent){
     departedRof[aid]=cut.child;
     withdrawn|=bit;
     rofMissing|=uint16_t(frame.targets&bit);
    }
   }
  }
  if(sm64VsParent(parent)&&frame.source==parent.mp){
   for(unsigned aid=1;aid<parent.sm64VsWithdrawals.size();++aid){
    const auto bit=uint16_t(1u<<aid);
    const auto& cut=parent.sm64VsWithdrawals[aid];
    if(!(frame.targets&bit)||cut.parent!=parent.mp||cut.serial!=frame.serial)continue;
    const auto member=std::find_if(views.begin(),views.end(),[&](const EndpointView& v){
     return v.endpoint&&v.parent==own.endpoint&&v.aid==aid;
    });
    bool selectedNewLink=false;
    // The AID can be reused before this held WL102 reaches the broker.
    // Only a real selected offer pinned to that new link proves new intent.
    if(member!=views.end()&&frame.selectionCount<=MaxDescriptors){
     for(unsigned i=0;i<frame.selectionCount;++i){
      const auto& s=frame.selections[i];
      const auto* d=descriptor(parent,s.order);
      if(!(s.targets&bit)||!d)continue;
      auto fence=d->targets[aid];
      bool active=false;
      const bool freshBroadcast=(d->offer.original==0xfffe||d->offer.original==0xffff)
       &&!d->firstBroadcastTargets&&!(d->offer.initialTargets&bit)&&!fence.endpoint;
      if(freshBroadcast||(fence.endpoint==member->endpoint&&target(fence,aid,views,active))){
       selectedNewLink=true;break;
      }
     }
    }
    if(!selectedNewLink)withdrawn|=bit;
   }
  }
  for(const auto& v:views)if(v.parent==own.endpoint){if(v.aid==0||v.aid>=MaxOwners)return {Status::Rejected};associated|=uint16_t(1u<<v.aid);
   auto* o=find(v.endpoint);if(!o||!compatible(parent.endpoint,o->endpoint))return {Status::Rejected};
   // A stopped destination cannot acquire a NEW bank. Its existing Bank/TX
   // and prepared frame remain owned; no ACK or retirement is synthesized.
   if(o->stopIngress&&v.mp.epoch&&v.mp==o->stopIngress->invocation.binding.before.mp
      &&(frame.targets&~withdrawn&(1u<<v.aid)))return {Status::Busy};
   if(v.mp.epoch&&(frame.targets&(1u<<v.aid))&&!(withdrawn&(1u<<v.aid))){
    // Association, first MP-start and actual BindMp are separate frontiers.
    // A genuinely started child may still be draining its Bind RPC. The
    // parent's retained command must yield while that control lane proceeds.
    if(o->poisoned)return {Status::Rejected};if(!o->bound)return {Status::Busy};
    if(!samePolicy(parent,*o))return {Status::Rejected};
    recipients[v.aid]=&v;os[v.aid]=o;
    if(o->prepared){frames[v.aid]=*o->prepared;prepared|=uint16_t(1u<<v.aid);}
   }
  }
  if(frame.targets&~uint16_t(associated|withdrawn))return {Status::Rejected};
  if(!space(parent,1))return {Status::Busy};
  for(unsigned aid=1;aid<MaxOwners;++aid)if(os[aid]&&!space(*os[aid],2))return {Status::Busy};
  if(nextRound==UINT64_MAX||nextLease>UINT64_MAX-8||nextEvent>UINT64_MAX-8)return {Status::Exhausted};
  // Parent is newly packed; child prepared frames were validated/committed at
  // command101 and must remain immutable. Revalidate fences without reapplying
  // their already committed native sequence increment.
  std::optional<Sm64PollTargets> sm64;
  if(parent.contract==Sm64NativeContract){
   sm64.emplace();
   sm64->withdrawn=withdrawn;
   for(unsigned aid=1;aid<MaxOwners;++aid)if(os[aid])sm64->receivers|=uint16_t(1u<<aid);
  }
  if(!validate(parent,own,frame,views,live[0],seeds[0],sm64?&*sm64:nullptr,departedDq,&departedRof))return {Status::Rejected};
  // 640211 models simultaneous WM-sync / MA102 counter sampling (zero
  // virtual command latency). It never changes the NDS clock or Timer/IRQ.
  const auto programmed=phy::commandCount(frame,parent.contract==Sm64NativeContract?param(frame,10):phy::observe(frame.tick64).counterUs);
  if(!programmed)return {Status::Rejected};
  if(programmed->error){
   // Actual modeled WL102 deadline failure, before DATA/Bank/ACK. Recovery
   // through native2D is not qualified by this initial owner and fails closed.
   parent.poisoned=true;return {Status::Ready,programmed->error};
  }
  if(!sameRadio(parent.radio,radioIdentity(own))||!phy::valid(parent.radio,true))return {Status::Stale};
  for(unsigned aid=1;aid<MaxOwners;++aid)if(os[aid]){
   if(!sameRadio(os[aid]->radio,radioIdentity(*recipients[aid]))||!phy::pair(parent.radio,os[aid]->radio))return {Status::Stale};
  }
  for(unsigned aid=1;aid<MaxOwners;++aid)if(prepared&(1u<<aid)){
   const auto& f=frames[aid];if(f.source!=recipients[aid]->mp)return {Status::Stale};
   for(unsigned i=0;i<f.selectionCount;++i){auto* d=descriptor(*os[aid],f.selections[i].order);bool active=false;if(!d||!target(d->targets[0],0,views,active)||!active)return {Status::Stale};live[aid][i]=1;}
  }
  struct Pick {unsigned aid,index;Bus::BatchSend send;};std::vector<Pick> picks;
  std::array<unsigned,MaxOwners> perSource{};
  for(unsigned aid=0;aid<MaxOwners;++aid)if(aid==0||(prepared&(1u<<aid))){const auto& f=frames[aid];auto& o=*os[aid];
   for(unsigned i=0;i<f.selectionCount;++i){const auto& s=f.selections[i];if(!live[aid][i])continue;auto* d=descriptor(o,s.order);if(!d)return {Status::Rejected};
    Bus::BatchSend item;item.source=f.source;item.targets=live[aid][i];item.port=d->offer.port;item.length=s.length;item.wire_sequence=(d->offer.port&8)?s.sdkSequence>>1:0xffff;
    std::copy_n(f.bytes.begin()+s.offset,s.length,item.bytes.begin());picks.push_back({aid,i,item});++perSource[aid];
   }
  }
  if(picks.size()>Bus::MaxBatch)return {Status::Rejected};
  for(unsigned aid=0;aid<MaxOwners;++aid)if(os[aid]&&(perSource[aid]>Bus::MaxCompletionsPerEndpoint||os[aid]->noticeCount+perSource[aid]>MaxDescriptors||os[aid]->revision>UINT64_MAX-perSource[aid]))return {Status::Backpressure};
  // Preallocate all destination-owned copies and result records BEFORE admission.
  std::array<std::unique_ptr<Bank>,MaxOwners> banks{};
  for(unsigned aid=0;aid<MaxOwners;++aid)if(os[aid]){banks[aid]=std::make_unique<Bank>();auto& b=*banks[aid];b.round=nextRound;b.recipient=recipients[aid]->mp;b.parent=aid==0;b.associated=uint16_t(associated|rofMissing);b.prepared=prepared;b.parentFrame=frame;b.phy=phy::observe(frame.tick64);b.radio[0]=parent.radio;
   for(unsigned child=1;child<MaxOwners;++child)if(os[child])b.radio[child]=os[child]->radio;
   if(!aid){
    b.childFrames=frames;
    // Preserve the original addressed bitmap in the parent no-response bank.
    // No child receiver exists here, so no delivery, default reply or TX is generated.
    if(departedDq)b.associated=2;
   }
  }
  // Materialize the parent poll in each destination-owned bank first. Then
  // run the explicit addressed PHY receive/slot/default producer on THAT copy.
  // No response is inferred by enumerating a live MP endpoint or Enqueue.
  for(unsigned aid=1;aid<MaxOwners;++aid)if(banks[aid]){
   const auto response=phy::receiveCopiedPoll(*banks[aid],parent.radio,os[aid]->radio,
     prepared&(1u<<aid)?&frames[aid]:nullptr);
   if(!response)return {Status::Rejected};
   responded|=uint16_t(1u<<aid);
  }
  for(auto& b:banks)if(b)b->responded=responded;
  std::array<Bus::BatchSend,Bus::MaxBatch> batch{};for(unsigned i=0;i<picks.size();++i)batch[i]=picks[i].send;
  Bus::BatchResult admitted;admitted.status=Bus::Status::Ok;
  if(!picks.empty()){admitted=bus.sendBatch(batch,picks.size());if(admitted.status!=Bus::Status::Ok)return {Status::Backpressure};}
  // From here any contradiction poisons the owner, retaining all real receipts.
  // Registry serialization excludes concurrent unclaimed consumers/teardown.
  for(unsigned aid=0;aid<MaxOwners;++aid)if(banks[aid]){
   auto& b=*banks[aid];unsigned expected=0;for(const auto& p:picks)expected+=(p.send.targets&(1u<<aid))!=0;
   if(expected>Bus::MaxBatch){parent.poisoned=true;return {Status::Rejected};}
   for(unsigned n=0;n<expected;++n){auto got=bus.take_delivery(b.recipient);if(got.status!=Bus::Status::Ok){parent.poisoned=true;return {Status::Rejected};}
    bool matched=false;for(unsigned j=0;j<picks.size();++j)if(got.delivery.token.send_id==admitted.messages[j].send_id&&got.delivery.token.source==admitted.messages[j].source){
     const auto& sent=picks[j].send;matched=sent.targets&(1u<<aid);matched=matched&&got.delivery.payload.size()==sent.length&&got.delivery.port==sent.port
       &&std::equal(sent.bytes.begin(),sent.bytes.begin()+sent.length,got.delivery.payload.bytes().begin());break;}
    if(!matched){parent.poisoned=true;return {Status::Rejected};}
    b.deliveries[b.deliveryCount++]=got.delivery; // owned immutable radio bank copy
    if(bus.acknowledge(b.recipient,got.delivery.token)!=Bus::Status::Ok){parent.poisoned=true;return {Status::Rejected};}
   }
  }
  for(unsigned i=0;i<picks.size();++i){auto& p=picks[i];auto& o=*os[p.aid];const auto& s=frames[p.aid].selections[p.index];
   o.notices[o.noticeCount++]={o.endpoint,++o.revision,frames[p.aid].serial,s.order,admitted.messages[i],s.sdkSequence};}
  // Drain genuine final receipts only after every owned bank copy has ACKed.
  for(unsigned aid=0;aid<MaxOwners;++aid)if(perSource[aid])for(unsigned n=0;n<perSource[aid];++n){auto c=bus.poll_completion(recipients[aid]->mp);
   if(c.status!=Bus::Status::Ok||c.completion.outcome!=Bus::Outcome::Delivered||c.completion.acknowledged!=c.completion.message.targets){parent.poisoned=true;return {Status::Rejected};}
   bool matched=false;for(unsigned j=0;j<picks.size();++j)matched|=same(c.completion.message,admitted.messages[j]);if(!matched){parent.poisoned=true;return {Status::Rejected};}
  }
  for(unsigned i=0;i<frame.selectionCount;++i){auto* d=descriptor(parent,frame.selections[i].order);if(d&&(d->offer.port&8)){d->sequenceBound=true;d->sdkSequence=frame.selections[i].sdkSequence;}}
  parent.seeds=seeds[0];parent.lastSerial=frame.serial;parent.lastFrame=frame.frame;parent.lastTick=frame.tick64;const auto round=nextRound++;
  for(unsigned aid=0;aid<MaxOwners;++aid)if(banks[aid]){Response b;b.status=Status::Ready;b.bank=std::move(*banks[aid]);if(!push(*os[aid],std::move(b))){parent.poisoned=true;return {Status::Rejected};}
   if(aid){Response tx;tx.status=Status::Ready;tx.tx=Tx{0,round,frames[aid].serial,recipients[aid]->mp,uint16_t(frame.targets&~responded),prepared,24};if(!push(*os[aid],std::move(tx))){parent.poisoned=true;return {Status::Rejected};}os[aid]->prepared.reset();}
  }
  for(auto& cut:parent.sm64VsWithdrawals)
   if(cut.serial&&cut.serial<=frame.serial)cut={};
  if(sm64)for(unsigned i=0;i<frame.selectionCount;++i){
   const auto& selection=frame.selections[i];
   auto& d=*descriptor(parent,selection.order);
   d.targets=sm64->fences[i];
   if((d.offer.original==0xfffe||d.offer.original==0xffff)&&!d.firstBroadcastTargets)
    d.firstBroadcastTargets=selection.targets;
  }
  // The first committed zero-target parent command carries the qualified
  // post-Member empty frontier. Eager server Member delivery cannot clear it.
  if(parent.dqDepartedChild.endpoint&&dqApplicationEmptyParentFrame(frame))parent.dqDepartedChild={};
  for(auto& cut:parent.rofGuestWithdrawals)
   if(cut.nextPoll&&cut.nextPoll<=frame.serial)cut={};
  if(withdrawn&&!departedDq&&!rofMissing)std::fprintf(stderr,"[wmsdk-sm64-physical-withdrawal] frame=%llu serial=%llu withdrawn=%04X responded=%04X\n",
    (unsigned long long)frame.frame,(unsigned long long)frame.serial,unsigned(withdrawn),unsigned(responded));
  return {Status::Ready};
 }
public:
 explicit Coordinator(lifecycle::Options scope={}):lifecycleOptions(scope){}
 bool everUsed()const{return used;}
 bool claimed(uint64_t t)const{return find(t)!=nullptr;}
 uint64_t link(uint64_t t)const{auto* o=find(t);return o?o->link:0;}
 uint64_t startOrdinal(uint64_t t)const{auto* o=find(t);return o?o->startOrdinal:0;}
 bool compatible(uint64_t a,uint64_t b)const{const auto* x=find(a);const auto* y=find(b);if((x&&x->contract==AcwwColdContract)||(y&&y->contract==AcwwColdContract))return false;if((x&&x->contract==EotEmptyContract)||(y&&y->contract==EotEmptyContract))return false;return bool(x)==bool(y)&&(!x||(x->contract==y->contract&&x->parameters.policy==y->parameters.policy));}
 bool clearToStart(uint64_t t)const{const auto* o=find(t);if(!o)return true;if(o->contract==AcwwColdContract)return false;const bool quiet=!o->mp.epoch&&!o->bound&&!o->prepared&&occupied(*o)==0&&o->startOrdinal<UINT64_MAX;if(dqMpContract(o->contract))return quiet&&!o->scanWindow&&!o->scanAccepting;return o->contract!=Dq9BeaconContract&&!dqColdContract(o->contract)&&quiet;}
 // Atomic Registry-connect precondition for the explicit D09003/04 models.
 // Source is an ACTUALLY taken and released management receive, not a token.
 bool associationAllowed(uint64_t child,uint64_t parent,const std::array<uint8_t,192>&observed,const std::array<EndpointView,8>&views,const std::array<uint8_t,192>&currentParentBss)const {
  const auto*c=find(child);const auto*p=find(parent);
  if((c&&(c->contract==EotLinkedMpContract||c->contract==EotApplicationContract))||(p&&(p->contract==EotLinkedMpContract||p->contract==EotApplicationContract))){
   // E07005 only: native0086 and real CFIP Invite allow a first AID1
   // member in state7 before MP. Actual valid advertisement and both claims
   // remain mandatory; p14 and every DATA/MP epoch check remain unchanged.
   const auto*cv=view(child,views);const auto*pv=view(parent,views);
   if(!c||!p||c->contract!=p->contract||!((c->contract==EotLinkedMpContract&&c->parameters.policy==Policy::EotLinkedMp283&&p->parameters.policy==Policy::EotLinkedMp283)||(c->contract==EotApplicationContract&&c->parameters.policy==Policy::EotApplication283&&p->parameters.policy==Policy::EotApplication283))||!cv||!pv||cv->parent||cv->aid||cv->advertising||cv->mp.epoch||!validBeaconParent(*pv)||(!pv->mp.epoch&&c->contract!=EotApplicationContract))return false;
   // This staged EOT provider qualifies exactly one real AID1 association.
   // Reject a second child atomically before Registry creates events/members.
   for(const auto&v:views)if(v.parent==parent)return false;return true;
  }
  if((!c||!dqAssociationContract(c->contract))&&(!p||!dqAssociationContract(p->contract)))return true;
  const auto*cv=view(child,views);const auto*pv=view(parent,views);
  if(!c||!p||!dqAssociationContract(c->contract)||p->contract!=c->contract||c->parameters.policy!=p->parameters.policy||!familyPolicy(c->contract,c->parameters.policy)
    ||!cv||!pv||cv->parent||cv->aid||cv->advertising||cv->mp.epoch||!validBeaconParent(*pv)||c->scanWindow||c->scanAccepting)return false;
  for(const auto&r:c->releasedAssociationFrames)if(r.lease&&r.window.endpoint==child&&r.window.link==cv->link&&r.window.mac==cv->mac
    &&sameBeaconIdentity(r.emission.beacon.schedule.parent,beaconIdentity(*pv))){
   const auto b=wmguest::dq9management::fromManagement(std::vector<uint8_t>(r.emission.bytes.begin(),r.emission.bytes.begin()+r.emission.length),pv->mac,r.phy.rssi);
   if(b.result==wmguest::dq9management::Decode::Ok&&b.bss.size()<=observed.size()&&std::equal(b.bss.begin(),b.bss.end(),observed.begin())&&std::equal(b.bss.begin(),b.bss.end(),currentParentBss.begin()))return true;
  }
  return false;
 }
 bool connected(uint64_t t){auto* o=find(t);if(!o)return true;if(o->link==UINT64_MAX)return false;++o->link;return true;}
 void started(uint64_t t,Bus::Session mp){if(auto* o=find(t)){++o->startOrdinal;o->mp=mp;o->lastOrder=o->lastSerial=o->lastFrame=o->lastTick=0;o->bound=false;o->explicitRetired={};o->sm64VsWithdrawals={};o->finishingSm64={};o->finishingSm64Link=0;o->descriptors={};o->seeds={};o->lifecycleBinding.reset();o->stopIngress.reset();o->childPreparationReset.reset();o->quiescence.reset();o->sendRetired.reset();o->emptyDqParentAfterDeparture={};o->parentAtDqChildRetire={};o->dqDepartedChild={};o->parentAtRofGuestRetire={};o->rofGuestWithdrawals={};}}
 // Registry calls this only for a real child unlink that queues the
 // old link's Disconnected indication to its already-notified parent.
 void recordSm64VsWithdrawal(uint64_t parentToken,Bus::Session parentMp,uint64_t childToken,
                             Bus::Session childMp,unsigned aid){
  auto* parent=find(parentToken);
  const auto* child=find(childToken);
  if(!parent||!child||!sm64VsParent(*parent)||parent->mp!=parentMp||child->mp!=childMp
   ||!compatible(parentToken,childToken)||!aid||aid>=parent->sm64VsWithdrawals.size()
   ||child->link==UINT64_MAX||parent->lastSerial==UINT64_MAX)return;
  const auto retired=child->explicitRetired.aid==aid?child->explicitRetired:Bus::Session{};
  auto& cut=parent->sm64VsWithdrawals[aid];
  // A second link can come and go before the held old command lands.
  // Its departure cannot replace the first authenticated physical target.
  if(cut.serial)return;
  cut={parentMp,{childToken,child->link,child->startOrdinal,childMp.epoch?childMp:retired},
       parent->lastSerial+1};
 }
 void retireDqManagementOnUnlink(uint64_t token,const std::array<EndpointView,8>& views,uint64_t incarnation){
  auto* child=find(token);const auto* old=view(token,views);
  if(!child||!old||!stoppedDqManagementReceiver(*child,*old,incarnation))return;
  for(auto& slot:child->beacons)if(slot.used&&!slot.leased&&slot.value.beacon){
   const auto& b=*slot.value.beacon;
   if(b.schedule.parent.endpoint==old->parent&&b.receiver.endpoint==token&&b.receiver.link==old->link
    &&b.receiverAid==old->aid&&b.receiver.mac==old->mac)slot={};
  }
 }
 // Only Registry's acknowledged explicit last-child Disconnect can reach
 // this boundary. CLOSE and parent-initiated removal cannot mint the proof.
 void recordDqParentLastDeparture(uint64_t parentToken,Bus::Session parentMp,uint64_t childToken,unsigned aid){
  auto* p=find(parentToken);const auto* c=find(childToken);
  if(!lifecycleOptions.enabled||aid!=1||!p||!c||p->contract!=Dq9ApplicationContract||
     c->contract!=p->contract||p->parameters.policy!=Policy::Dq9Application283||
     !p->bound||!parentMp.epoch||parentMp.aid||p->mp!=parentMp||p->poisoned||p->stopIngress||
     c->mp.epoch||c->bound||c->poisoned||c->parentAtDqChildRetire!=parentMp||!c->sendRetired||!lifecycle::valid(*c->sendRetired))return;
  const auto& binding=c->sendRetired->quiet.stopped.invocation.binding;
  const auto& old=binding.before;
  if(binding.contract==Dq9ApplicationContract&&old.parent==parentToken&&old.endpoint==childToken
     &&old.aid==aid&&old.mp.aid==aid&&old.mp.epoch&&old.mp==c->explicitRetired
     &&old.link==c->link&&old.startOrdinal==c->startOrdinal){
   p->emptyDqParentAfterDeparture=parentMp;
   if(c->sendRetired->quiet.stopped.invocation.api==16&&old.link!=UINT64_MAX)
    p->dqDepartedChild={old.endpoint,old.link,old.startOrdinal,old.mp};
  }
 }
 // Called by the authentic, queueable self-Disconnect while its old link
 // is still available. Neither a bare Retire nor terminal CLOSE can mint it.
 void recordRofGuestDeparture(uint64_t parentToken,Bus::Session parentMp,uint64_t childToken,unsigned aid,uint64_t incarnation){
  auto* p=find(parentToken);auto* c=find(childToken);
  if(!lifecycleOptions.enabled||!lifecycleOptions.rofGuestEndMp||!aid||aid>=MaxOwners||!p||!c||!rof(*p)||!rof(*c)||
     !p->bound||!parentMp.epoch||parentMp.aid||p->mp!=parentMp||p->poisoned||p->stopIngress||p->lastSerial==UINT64_MAX||
     c->mp.epoch||c->bound||c->poisoned||c->parentAtRofGuestRetire!=parentMp||!c->sendRetired||!lifecycle::valid(*c->sendRetired))return;
  const auto& invocation=c->sendRetired->quiet.stopped.invocation;
  const auto& binding=invocation.binding;
  const auto& old=binding.before;
  if(!lifecycle::rofGuestInvocation(invocation)||binding.incarnation!=incarnation||old.parent!=parentToken||
     old.endpoint!=childToken||old.aid!=aid||old.mp.aid!=aid||!old.mp.epoch||old.mp!=c->explicitRetired||
     old.link!=c->link||old.startOrdinal!=c->startOrdinal)return;
  // Unleased copies belong to the detached association, including copies
  // received before its MP bind. Keep any handed-out lease for exact Release.
  for(auto& slot:c->beacons)if(slot.used&&!slot.leased&&slot.value.beacon){
   const auto& b=*slot.value.beacon;
   if(b.schedule.parent.endpoint==old.parent&&b.receiver.endpoint==old.endpoint&&
      b.receiver.link==old.link&&b.receiverAid==old.aid&&b.receiver.mac==old.mac&&
      b.receiver.bssid==old.bssid&&b.receiver.channel==old.channel)slot={};
  }
  auto& cut=p->rofGuestWithdrawals[aid];
  if(!cut.nextPoll)cut={parentMp,{old.endpoint,old.link,old.startOrdinal,old.mp},p->lastSerial+1};
 }
 void forgetDqParentLastDeparture(uint64_t token){
  if(auto* o=find(token)){o->emptyDqParentAfterDeparture={};o->dqDepartedChild={};}
 }
 void disconnected(uint64_t t){
  auto* o=find(t);if(!o)return;
  if(o->link==UINT64_MAX){o->poisoned=true;return;}
  ++o->link;
  // Only a real unlink may retain release/retire authority for this epoch.
  if(o->bound&&o->explicitRetired!=o->mp&&sm64Child(*o,o->mp)){
   o->finishingSm64=o->mp;o->finishingSm64Link=o->link;
  }
 }
 void leaving(uint64_t t,Bus::Session mp){
  auto* o=find(t);if(!o||o->mp!=mp)return;
  if((o->contract==EotEmptyContract||o->contract==EotMemberContract)&&!o->bound&&!o->prepared&&!occupied(*o)&&!o->noticeCount)o->explicitRetired=mp;
  o->mp={};o->bound=false;o->prepared.reset();o->sm64VsWithdrawals={};o->emptyDqParentAfterDeparture={};o->dqDepartedChild={};o->rofGuestWithdrawals={};
 }
 static bool rof(const Owner& owner){return owner.contract==Sdk320Contract&&owner.parameters.policy==Policy::Sdk320Rof278;}
 bool usesSourceLifecycle(const Owner& owner)const {
  if(!lifecycleOptions.enabled)return false;
  if(lifecycleOptions.rofGuestEndMp)return rof(owner)&&owner.mp.aid>=1&&owner.mp.aid<=3;
  return owner.contract==Dq9ApplicationContract;
 }
 bool canStop(uint64_t t)const{const auto* o=find(t);return !o||(!o->prepared&&occupied(*o)==0&&o->noticeCount==0);}
 lifecycle::Reply lifecycleControl(uint64_t token,const lifecycle::Request&q,const std::array<EndpointView,8>&views,uint64_t incarnation){
  using L=lifecycle::Operation;lifecycle::Reply r;
  if(!lifecycleOptions.enabled)return r;
  const bool resetting=q.operation==L::ResetStoppedEmptyChild;
  if(q.version!=lifecycle::Version||!lifecycle::application(q.contract)||resetting!=bool(q.preparedChildSerial))return {Status::Rejected};
  auto*o=find(token);const auto*e=view(token,views);
  if(!o||!e||o->contract!=q.contract||!o->bound||o->poisoned||!incarnation||!q.source.epoch||e->mp!=q.source||o->mp!=q.source)return {Status::Stale};
  if(!usesSourceLifecycle(*o))return r;
  if(q.contract==Sdk320Contract&&(!e->parent||e->aid!=q.source.aid||
     (q.operation!=L::Capture&&!lifecycle::rofGuestInvocation(q.invocation))))return {Status::Rejected};
  lifecycle::WorkSnapshot work;work.prepared=bool(o->prepared);work.indications=uint16_t(occupied(*o));work.notices=uint16_t(o->noticeCount);for(const auto&d:o->descriptors)work.descriptors+=uint16_t(d.used);r.work=work;
  if(q.operation==L::Capture){
   if(o->stopIngress||o->sendRetired)return {Status::Rejected};
   if(!o->lifecycleBinding){if(nextLifecycle==UINT64_MAX)return {Status::Exhausted};
    lifecycle::BindingReceipt b;b.contract=q.contract;b.incarnation=incarnation;b.serial=nextLifecycle++;b.before=*e;
    if(!lifecycle::valid(b))return {Status::Rejected};o->lifecycleBinding=b;
   }
  }
  if(!o->lifecycleBinding||!lifecycle::sameView(o->lifecycleBinding->before,*e)||o->lifecycleBinding->incarnation!=incarnation)return {Status::Stale};
  if(q.operation==L::Capture){r.status=Status::Ready;r.binding=o->lifecycleBinding;return r;}
  if(!lifecycle::valid(q.invocation)||!lifecycle::same(q.invocation.binding,*o->lifecycleBinding))return {Status::Rejected};
  if(o->stopIngress&&!lifecycle::same(o->stopIngress->invocation,q.invocation))return {Status::Rejected};
  if(q.operation==L::Validate){r.status=Status::Ready;r.binding=o->lifecycleBinding;r.stopped=o->stopIngress;r.quiet=o->quiescence;return r;}
  if(q.operation==L::BeginStopIngress){
   if(!o->stopIngress){if(nextLifecycle==UINT64_MAX)return {Status::Exhausted};o->stopIngress=lifecycle::StopIngressReceipt{q.invocation,nextLifecycle++};}
   // From this registry-serialized point no new source frame/admission nor
   // destination-owned bank may be created. NOTHING is purged or unlinked.
   r.status=Status::Ready;r.binding=o->lifecycleBinding;r.stopped=o->stopIngress;return r;
  }
  if(!q.stopped||!o->stopIngress||!lifecycle::same(*q.stopped,*o->stopIngress))return {Status::Rejected};
  if(resetting){
   if(!lifecycle::resettableChild(q.invocation)||q.quiet)return {Status::Rejected};
   if(o->childPreparationReset){
    if(o->childPreparationReset->frameSerial!=q.preparedChildSerial)return {Status::Stale};
   }else{
    if(o->quiescence||!o->prepared||o->prepared->source!=q.source
     ||o->prepared->serial!=q.preparedChildSerial||o->lastSerial!=q.preparedChildSerial)return {Status::Stale};
    const auto& frame=*o->prepared;
    // Native packing moves selected SDK READY nodes into FLIGHT first.
    // The original WL104 fixture qualifies only stopping this empty copy.
    if(frame.selectionCount||frame.length||!dqApplicationFrame(frame,true))return {Status::Unsupported};
    if(occupied(*o)||o->noticeCount)return {Status::Pending};
    if(nextLifecycle==UINT64_MAX)return {Status::Exhausted};
    o->childPreparationReset=lifecycle::ChildPreparationResetReceipt{*o->stopIngress,q.preparedChildSerial,nextLifecycle++};
    o->prepared.reset();
   }
   r.work->prepared=false;r.status=Status::Ready;r.binding=o->lifecycleBinding;
   r.stopped=o->stopIngress;r.childPreparationReset=o->childPreparationReset;return r;
  }
  if(q.operation!=L::PollQuiescence&&q.operation!=L::Retire)return {Status::Unsupported};
  if(o->prepared||occupied(*o)||o->noticeCount)return {Status::Pending};
  if(!o->quiescence){if(nextLifecycle==UINT64_MAX)return {Status::Exhausted};o->quiescence=lifecycle::QuiescenceReceipt{*o->stopIngress,nextLifecycle++};}
  if(q.operation==L::PollQuiescence){r.status=Status::Ready;r.binding=o->lifecycleBinding;r.stopped=o->stopIngress;r.quiet=o->quiescence;return r;}
  if(!q.quiet||!lifecycle::same(*q.quiet,*o->quiescence))return {Status::Rejected};
  // This final check includes EVERY descriptor, Bank/TX (leased or queued),
  // prepared frame and notice. A genuine empty Take alone cannot grant it.
  if(!canStop(token))return {Status::Pending};
  for(const auto&d:o->descriptors)if(d.used)return {Status::Pending};
  if(!o->sendRetired){
   if(nextLifecycle==UINT64_MAX)return {Status::Exhausted};
   o->sendRetired=lifecycle::SendRetireReceipt{*o->quiescence,nextLifecycle++};
   if(q.contract==Dq9ApplicationContract&&q.source.aid==1&&e->aid==1&&e->parent==q.invocation.binding.before.parent){
    const auto* p=find(e->parent);const auto* live=view(e->parent,views);
    if(p&&live&&p->contract==q.contract&&p->bound&&!p->stopIngress&&!p->poisoned&&
       live->mp==p->mp&&live->link==p->link&&live->startOrdinal==p->startOrdinal&&p->mp.epoch&&!p->mp.aid)
     o->parentAtDqChildRetire=p->mp;
   }
   if(rof(*o)){
    const auto* p=find(e->parent);const auto* live=view(e->parent,views);
    if(p&&live&&rof(*p)&&p->bound&&!p->stopIngress&&!p->poisoned&&live->mp==p->mp&&
       live->link==p->link&&live->startOrdinal==p->startOrdinal&&p->mp.epoch&&!p->mp.aid)
     o->parentAtRofGuestRetire=p->mp;
   }
  }
  o->explicitRetired=q.source;r.status=Status::Ready;r.binding=o->lifecycleBinding;r.stopped=o->stopIngress;r.quiet=o->quiescence;r.retired=o->sendRetired;return r;
 }
 void closed(uint64_t t){if(auto* o=find(t))*o={};}
 std::optional<Admission> takeAdmission(uint64_t t){auto* o=find(t);if(!o||!o->noticeCount)return {};auto n=o->notices[0];for(unsigned i=1;i<o->noticeCount;++i)o->notices[i-1]=o->notices[i];o->notices[--o->noticeCount]={};return n;}
 Response control(uint64_t token,const Request& q,const std::array<EndpointView,8>& views,Bus* bus,bool enable,uint64_t incarnation=0){
  if(!enable)return {};if(q.version!=Version||(q.contract!=Sdk402Contract&&q.contract!=Sdk400Contract&&q.contract!=Sdk320Contract&&q.contract!=Dq9BeaconContract&&q.contract!=Dq9ManagementContract&&q.contract!=EotEmptyContract&&q.contract!=EotMemberContract&&q.contract!=Dq9AssociationContract&&q.contract!=Dq9MpSetupContract&&q.contract!=AcwwColdContract&&q.contract!=EotParentCycleContract&&q.contract!=Dq9RawMpContract&&q.contract!=EotLinkedMpContract&&q.contract!=EotApplicationContract&&q.contract!=Sm64NativeContract&&q.contract!=Dq9ApplicationContract))return {Status::Rejected};
  const auto* e=view(token,views);if(!e)return {Status::Stale};auto* o=find(token);
  if(q.op==Operation::Claim){
   if(o)return {o->contract==q.contract&&o->parameters.policy==q.parameters.policy?Status::Ready:Status::Rejected};
   if(e->parent||e->mp.epoch)return {Status::Rejected};for(const auto& p:views)if(p.parent==token)return {Status::Rejected};
   if(!familyPolicy(q.contract,q.parameters.policy))return {Status::Rejected};
   for(auto& slot:owners)if(!slot.endpoint){slot.endpoint=token;slot.contract=q.contract;slot.parameters=q.parameters;used=true;return {Status::Ready};}return {Status::Exhausted};
  }
  if(!o)return {};if(o->contract!=q.contract)return {Status::Rejected};
  if(q.op==Operation::TakeRound&&!roundContract(q.contract))return{Status::Unsupported};
  if(q.contract==EotApplicationContract){
   const bool beacon=q.op>=Operation::BindBeacon&&q.op<=Operation::ReleaseBeacon;
   if(q.op!=Operation::BindMp&&q.op!=Operation::Enqueue&&q.op!=Operation::ReleaseDescriptor&&q.op!=Operation::PrepareChild&&q.op!=Operation::PollParent&&q.op!=Operation::TakeIndication&&q.op!=Operation::ReleaseIndication&&q.op!=Operation::Retire&&!beacon)return{Status::Unsupported};
   if(q.op==Operation::Enqueue&&(q.offer.port!=13||q.offer.priority!=1||q.offer.length!=(e->aid?80:324)||q.offer.original!=(e->aid?1:2)||q.offer.initialTargets!=(e->aid?1:2)))return{Status::Unsupported};
   if((q.op==Operation::PollParent||q.op==Operation::PrepareChild)&&(q.frame.targets!=(q.op==Operation::PollParent?2:1)||q.frame.selectionCount>1))return{Status::Unsupported};
   if((q.op==Operation::PollParent||q.op==Operation::PrepareChild)&&!q.frame.selectionCount&&(q.frame.length||(q.frame.header&~0x8000u)||std::any_of(q.frame.bytes.begin(),q.frame.bytes.end(),[](uint8_t v){return v!=0;})))return{Status::Unsupported};
  }
  if(q.contract==EotLinkedMpContract){
   const bool beacon=q.op>=Operation::BindBeacon&&q.op<=Operation::ReleaseBeacon;
   if(q.op!=Operation::BindMp&&q.op!=Operation::PrepareChild&&q.op!=Operation::PollParent&&q.op!=Operation::TakeIndication&&q.op!=Operation::ReleaseIndication&&q.op!=Operation::Retire&&!beacon)return{Status::Unsupported};
   if((q.op==Operation::PollParent||q.op==Operation::PrepareChild)&&(q.frame.targets!=(q.op==Operation::PollParent?2:1)||q.frame.length||q.frame.selectionCount||(q.frame.header&~0x8000u)||std::any_of(q.frame.bytes.begin(),q.frame.bytes.end(),[](uint8_t v){return v!=0;})))return{Status::Unsupported};
  }
  if(q.contract==EotParentCycleContract){
   const bool beacon=q.op>=Operation::BindBeacon&&q.op<=Operation::ReleaseBeacon;
   if(q.op!=Operation::BindMp&&q.op!=Operation::PollParent&&q.op!=Operation::TakeIndication&&q.op!=Operation::ReleaseIndication&&q.op!=Operation::Retire&&!beacon)return{Status::Unsupported};
   if(q.op==Operation::BindMp&&e->aid)return{Status::Unsupported};
   if(q.op==Operation::PollParent&&(q.frame.targets!=2||q.frame.length||q.frame.selectionCount||(q.frame.header&~0x8000u)||std::any_of(q.frame.bytes.begin(),q.frame.bytes.end(),[](uint8_t v){return v!=0;})))return{Status::Unsupported};
  }
  if(q.contract==Sm64NativeContract){
   if(q.op!=Operation::BindMp&&q.op!=Operation::Enqueue&&q.op!=Operation::PrepareChild&&q.op!=Operation::PollParent&&q.op!=Operation::TakeIndication&&q.op!=Operation::ReleaseIndication&&q.op!=Operation::ReleaseDescriptor&&q.op!=Operation::Retire)return{Status::Unsupported};
  }
  if(q.contract==AcwwColdContract)return {Status::Unsupported};
  if(dqColdContract(q.contract)){if(dqMpContract(q.contract)&&(q.op==Operation::TakeBeacon||q.op==Operation::ReleaseBeacon))return beaconControl(*o,*e,q,views);if(q.op==Operation::BindBeacon)return beaconControl(*o,*e,q,views);if(coldOperation(q.op))return coldControl(*o,*e,q,views,incarnation);if(!roundContract(q.contract))return{Status::Unsupported};}
  if(q.contract==Dq9RawMpContract){if(q.op!=Operation::BindMp&&q.op!=Operation::PrepareChild&&q.op!=Operation::PollParent&&q.op!=Operation::TakeIndication&&q.op!=Operation::ReleaseIndication&&q.op!=Operation::TakeRound)return{Status::Unsupported};if((q.op==Operation::PrepareChild||q.op==Operation::PollParent)&&(q.frame.length||q.frame.selectionCount||(q.frame.header&~0x8000u)))return{Status::Unsupported};}
  if(q.contract==Dq9ApplicationContract){
   if(q.op!=Operation::BindMp&&q.op!=Operation::Enqueue&&q.op!=Operation::ReleaseDescriptor&&q.op!=Operation::PrepareChild&&q.op!=Operation::PollParent&&q.op!=Operation::TakeIndication&&q.op!=Operation::ReleaseIndication&&q.op!=Operation::TakeRound)return{Status::Unsupported};
   if((q.op==Operation::PrepareChild||q.op==Operation::PollParent)&&!dqApplicationFrame(q.frame,q.op==Operation::PrepareChild)){
    if(q.op!=Operation::PollParent||!lifecycleOptions.enabled||!dqApplicationEmptyParentFrame(q.frame)
       ||o->parameters.policy!=Policy::Dq9Application283||o->emptyDqParentAfterDeparture!=q.source
       ||std::any_of(views.begin(),views.end(),[&](const EndpointView& v){return v.parent==token;}))
     return{Status::Unsupported};
    if(o->prepared||o->noticeCount||std::any_of(o->descriptors.begin(),o->descriptors.end(),[](const Descriptor& d){return d.used;}))
     return{Status::Busy};
   }
   if(q.op==Operation::Enqueue&&(q.offer.source.aid>1||q.offer.port!=13||q.offer.priority!=1||q.offer.length!=(q.offer.source.aid?116:468)||q.offer.original!=(q.offer.source.aid?1:2)||q.offer.initialTargets!=(q.offer.source.aid?1:2)))return{Status::Unsupported};
  }
  if(coldOperation(q.op))return{Status::Unsupported};
  if((q.contract==EotEmptyContract||q.contract==EotMemberContract)&&q.op!=Operation::BindBeacon&&q.op!=Operation::PublishBeacon&&q.op!=Operation::TakeBeacon&&q.op!=Operation::ReleaseBeacon&&q.op!=Operation::EndParent)return {Status::Unsupported};
  if(q.contract==Dq9BeaconContract&&q.op!=Operation::BindBeacon&&q.op!=Operation::PublishBeacon&&q.op!=Operation::TakeBeacon&&q.op!=Operation::ReleaseBeacon)return {Status::Unsupported};
  if(q.op==Operation::EndParent){
   // This receipt is minted only by the actual Retire operation above, not
   // by an involuntary leave, an empty Member set or a loaded game profile.
   if(!((q.contract==Sdk400Contract&&o->parameters.policy==Policy::Sdk400Contra283)||(q.contract==EotEmptyContract&&o->parameters.policy==Policy::EotEmpty283)||(q.contract==EotMemberContract&&o->parameters.policy==Policy::EotMember283))||!q.source.epoch||q.source.aid
    ||q.source!=o->explicitRetired||o->bound||o->mp.epoch||e->mp.epoch||e->parent||e->aid||!validBeaconParent(*e)
    ||!o->beaconSchedule||!sameSchedule(*o->beaconSchedule,q.beaconSchedule)||!sameBeaconIdentity(beaconIdentity(*e),q.beaconSchedule.parent))return {Status::Stale};
   for(const auto& peer:views)if(peer.parent==token)return {Status::Rejected};
   if(o->prepared||occupied(*o)||o->noticeCount)return {Status::Busy};
   for(const auto& d:o->descriptors)if(d.used)return {Status::Busy};
   for(const auto& peer:owners)for(const auto& b:peer.beacons)if(b.used&&b.value.beacon&&b.leased&&sameBeaconIdentity(b.value.beacon->schedule.parent,q.beaconSchedule.parent))return {Status::Busy};
   // A radio reset withdraws only this original announcement. A held beacon
   // lease must return first; unclaimed stale beacons receive no fake ACK.
   for(auto& peer:owners)for(auto& b:peer.beacons)if(b.used&&b.value.beacon&&sameBeaconIdentity(b.value.beacon->schedule.parent,q.beaconSchedule.parent))b={};
   o->beaconSchedule.reset();return {Status::Ready};
  }
  if(q.op==Operation::BindBeacon||q.op==Operation::PublishBeacon||q.op==Operation::TakeBeacon||q.op==Operation::ReleaseBeacon)return beaconControl(*o,*e,q,views);
  if(q.op==Operation::TakeRound){
   if(!roundContract(q.contract)||!o->bound||o->poisoned||!q.source.epoch||o->mp!=q.source||e->mp!=q.source)return{Status::Stale};
   Event*first=nullptr;Event*second=nullptr;for(auto&x:o->indications)if(x.used&&!x.leased&&(!first||x.ordinal<first->ordinal))first=&x;
   if(!first)return{Status::Ready};if(!first->value.bank||first->value.tx||first->value.bank->recipient!=q.source)return{Status::Rejected};
   if(!q.source.aid){if(!first->value.bank->parent)return{Status::Rejected};first->leased=true;return first->value;}
   if(first->value.bank->parent)return{Status::Rejected};
   for(auto&x:o->indications)if(x.used&&!x.leased&&x.ordinal>first->ordinal&&(!second||x.ordinal<second->ordinal))second=&x;
   if(!second)return{Status::Busy};if(!second->value.tx||second->value.bank)return{Status::Rejected};
   auto pair=std::make_shared<RoundPair>();pair->bank=*first->value.bank;pair->tx=*second->value.tx;
   if(!validRoundPair(*pair,q.contract))return{Status::Rejected};Response result;result.status=Status::Ready;result.round=std::move(pair);
   // Every validation/allocation precedes both lease flags. Registry holds its
   // real mutex for this transaction, so no half-publication is observable.
   first->leased=second->leased=true;return result;
  }
  if(q.op==Operation::TakeIndication){Event* oldest=nullptr;for(auto& x:o->indications)if(x.used&&!x.leased&&(!oldest||x.ordinal<oldest->ordinal))oldest=&x;
   if(!oldest)return {o->poisoned?Status::Rejected:Status::Ready};
   const auto source=oldest->value.bank?oldest->value.bank->recipient:oldest->value.tx->source;if(source!=q.source)return {Status::Stale};oldest->leased=true;return oldest->value;
  }
  if(q.op==Operation::ReleaseIndication){for(auto& x:o->indications)if(x.used&&x.leased){const auto lease=x.value.bank?x.value.bank->lease:x.value.tx->lease;const auto source=x.value.bank?x.value.bank->recipient:x.value.tx->source;
    if(lease==q.lease&&source==q.source){x={};return {Status::Ready};}}return {Status::Stale};}
  if(!e->mp.epoch&&!o->mp.epoch&&o->finishingSm64==q.source&&o->finishingSm64Link==o->link&&sm64Child(*o,q.source)){
   if(o->poisoned)return {Status::Rejected};
   if(q.op==Operation::ReleaseDescriptor){
    auto* d=descriptor(*o,q.order);if(!d||d->offer.source!=q.source)return {Status::Stale};
    if(o->prepared)return {Status::Busy};
    *d={};return {Status::Ready};
   }
   if(q.op==Operation::Retire){
    if(occupied(*o)||o->noticeCount||o->prepared)return {Status::Busy};
    // No outstanding native indication or admission can be lost. A
    // descriptor never selected in a real poll receives no TX or callback.
    o->descriptors={};
    o->explicitRetired=q.source;o->finishingSm64={};o->finishingSm64Link=0;
    return {Status::Ready};
   }
  }
  if(e->mp!=q.source||o->mp!=q.source||!q.source.epoch)return {Status::Stale};if(o->poisoned)return {Status::Rejected};
  if(q.op==Operation::BindMp){if(o->bound)return {Status::Stale};if(!supported(q.parameters,q.contract)||q.parameters.policy!=o->parameters.policy||e->aid>=policyOwners(q.parameters.policy))return {Status::Rejected};if(!phy::valid(radioIdentity(*e),!e->aid))return {Status::Rejected};o->parameters=q.parameters;o->seeds=q.seeds;o->radio=radioIdentity(*e);o->bound=true;return {Status::Ready};}
  if(!o->bound)return {Status::Rejected};
  if(o->stopIngress&&(q.op==Operation::Enqueue||q.op==Operation::PrepareChild||q.op==Operation::PollParent))return {Status::Rejected};
  // The new qualified lifecycle cannot be bypassed by legacy Retire.
  if(q.op==Operation::Retire&&usesSourceLifecycle(*o))return {Status::Unsupported};
  if(q.op==Operation::Retire){
   // WL216 stops a prepared slot that has not entered any actual poll/Bus.
   // It creates no native81 or radio receipt. Already copied banks must drain.
   if(occupied(*o)||o->noticeCount)return {Status::Busy};
   o->prepared.reset();
   if(o->contract==Sm64NativeContract)o->descriptors={};
   o->explicitRetired=q.source;return {Status::Ready};}
  if(q.op==Operation::ReleaseDescriptor){auto* d=descriptor(*o,q.order);if(!d||d->offer.source!=q.source)return {Status::Stale};if(o->prepared)for(unsigned i=0;i<o->prepared->selectionCount;++i)if(o->prepared->selections[i].order==q.order)return {Status::Busy};*d={};return {Status::Ready};}
  if(q.op==Operation::Enqueue){const auto& f=q.offer;
   const bool noRecipients=zeroSm64ParentDestination(o->contract,f)&&o->parameters.policy==Policy::Sm64Native211;
   if((f.initialTargets&~uint16_t((1u<<policyOwners(o->parameters.policy))-1))||f.source!=q.source||!f.order||f.order<=o->lastOrder||((!f.original||!f.initialTargets)&&!noRecipients)||(f.initialTargets&~f.original)||f.initialTargets>14+(e->aid?1:0)||f.port>15||f.priority>3||!f.length||f.length>512||(e->aid?(f.original!=1||f.initialTargets!=1):bool(f.initialTargets&1)))return {Status::Rejected};
   Descriptor d;d.used=true;d.offer=f;
   for(unsigned aid=0;aid<MaxOwners;++aid)if(f.initialTargets&(1u<<aid)){const EndpointView* v=nullptr;for(const auto& p:views)if(p.endpoint&&room(p)==room(*e)&&p.aid==aid)v=&p;auto* peer=v?find(v->endpoint):nullptr;if(!v||!peer||!compatible(token,v->endpoint))return {Status::Stale};
    d.targets[aid]={v->endpoint,peer->link,peer->startOrdinal+uint64_t(!v->mp.epoch),v->mp};}
   for(auto& slot:o->descriptors)if(!slot.used){slot=d;o->lastOrder=f.order;return {Status::Ready};}return {Status::Backpressure};
  }
  if(q.op==Operation::PrepareChild){if(!e->aid)return {Status::Rejected};
   // An otherwise valid peer command offered before learning StopIngress
   // yields unchanged to the actual stopped destination. It is not a source
   // protocol violation, cannot lose its accepted descriptor, and creates no
   // prepared frame, Bank, Bus admission or callback completion.
   for(const auto&v:views)if(v.endpoint==e->parent&&v.mp.epoch){const auto*destination=find(v.endpoint);if(destination&&destination->stopIngress&&v.mp==destination->stopIngress->invocation.binding.before.mp)return {Status::Busy};}
   if(o->prepared)return {Status::Busy};std::array<uint16_t,MaxDescriptors> live{};std::array<uint16_t,8> seeds{};
   if(!validate(*o,*e,q.frame,views,live,seeds))return {Status::Rejected};for(unsigned i=0;i<q.frame.selectionCount;++i){auto* d=descriptor(*o,q.frame.selections[i].order);if(d&&(d->offer.port&8)){d->sequenceBound=true;d->sdkSequence=q.frame.selections[i].sdkSequence;}}
   o->prepared=q.frame;o->lastSerial=q.frame.serial;o->lastFrame=q.frame.frame;o->lastTick=q.frame.tick64;o->seeds=seeds;return {Status::Ready};}
  if(q.op==Operation::PollParent){if(e->parent||e->aid||!bus)return {Status::Rejected};return poll(*o,*e,q.frame,views,*bus);}
  return {Status::Rejected};
 }
};
} // namespace melonDS::wm_sdk::native_mp
