#pragma once
#include "WmSdkTape.h"
#include "WmSdkNativeMpPhy.h"
namespace melonDS::wm_sdk::net {
// Only explicit NativeMP27 requests/replies may exceed the legacy1024 bound.
// The ordinary framing and every other semantic decoder retain their bounds.
inline constexpr size_t NativeMpMaxWire=32768;
inline void nativeCapability(tape::Writer& w,uint32_t contract){w.u16(native_mp::Version);w.u32(contract);}
inline uint32_t nativeCapability(tape::Reader& r){if(r.u16()!=native_mp::Version)throw tape::Fault("NativeMP version");auto c=r.u32();if(c!=native_mp::Sdk402Contract&&c!=native_mp::Sdk400Contract&&c!=native_mp::Sdk320Contract&&c!=native_mp::Dq9BeaconContract&&c!=native_mp::Dq9ManagementContract&&c!=native_mp::EotEmptyContract&&c!=native_mp::EotMemberContract&&c!=native_mp::Dq9AssociationContract&&c!=native_mp::Dq9MpSetupContract&&c!=native_mp::AcwwColdContract&&c!=native_mp::EotParentCycleContract&&c!=native_mp::Dq9RawMpContract&&c!=native_mp::EotLinkedMpContract&&c!=native_mp::EotApplicationContract&&c!=native_mp::Sm64NativeContract&&c!=native_mp::Dq9ApplicationContract)throw tape::Fault("NativeMP contract");return c;}
inline void nativeParameters(tape::Writer& w,const native_mp::Parameters& p){w.u8(uint8_t(p.policy));for(auto x:{p.parentPayload,p.childPayload,p.parentCapacity,p.childCapacity,p.parentCount,p.childCount,p.minimum,p.maximum,p.effectiveMask,p.effectiveSingle,p.retry})w.u16(x);}
inline native_mp::Parameters nativeParameters(tape::Reader& r){native_mp::Parameters p;auto policy=r.u8();if(policy>uint8_t(native_mp::Policy::Dq9Application283))throw tape::Fault("NativeMP policy");p.policy=native_mp::Policy(policy);p.parentPayload=r.u16();p.childPayload=r.u16();p.parentCapacity=r.u16();p.childCapacity=r.u16();p.parentCount=r.u16();p.childCount=r.u16();p.minimum=r.u16();p.maximum=r.u16();p.effectiveMask=r.u16();p.effectiveSingle=r.u16();p.retry=r.u16();return p;}
inline void nativeFrame(tape::Writer& w,const native_mp::Frame& f){
 if(f.length>native_mp::MaxFrameBytes||f.selectionCount>native_mp::MaxDescriptors)throw tape::Fault("NativeMP frame bounds");w.session(f.source);w.u64(f.serial);w.u64(f.frame);w.u64(f.tick64);
 for(auto x:{f.line,f.command,f.words,f.header,f.length,f.targets,f.selectionCount,f.trigger,f.credit,f.budget})w.u16(x);w.array(f.parameters);
 for(unsigned i=0;i<f.length;++i)w.u8(f.bytes[i]);
 for(unsigned i=0;i<f.selectionCount;++i){const auto& s=f.selections[i];w.u64(s.order);for(auto x:{s.targets,s.sdkSequence,s.before,s.after,s.offset,s.length})w.u16(x);w.boolean(s.first);}
}
inline native_mp::Frame nativeFrame(tape::Reader& r){
 native_mp::Frame f;f.source=r.session();f.serial=r.u64();f.frame=r.u64();f.tick64=r.u64();f.line=r.u16();f.command=r.u16();f.words=r.u16();f.header=r.u16();f.length=r.u16();f.targets=r.u16();f.selectionCount=r.u16();f.trigger=r.u16();f.credit=r.u16();f.budget=r.u16();f.parameters=r.array<20>();
 if(!f.serial||f.source.aid>=native_mp::MaxOwners||f.tick64>UINT64_MAX/64||f.line>262||f.length>native_mp::MaxFrameBytes||(f.length&1)||f.selectionCount>native_mp::MaxDescriptors||f.targets>14+(f.source.aid?1:0)
  ||f.command!=(f.source.aid?0x101:0x102)||f.words!=(f.source.aid?4:10))throw tape::Fault("NativeMP frame geometry");
 if(f.source.aid){for(unsigned i=4;i<20;++i)if(f.parameters[i])throw tape::Fault("NativeMP structural guest pointer/reserved");}
 else if(get16(f.parameters.data())||get16(f.parameters.data()+2)||get16(f.parameters.data()+16)||get16(f.parameters.data()+18))throw tape::Fault("NativeMP structural guest pointer/reserved");
 for(unsigned i=0;i<f.length;++i)f.bytes[i]=r.u8();
 for(unsigned i=0;i<f.selectionCount;++i){auto& s=f.selections[i];s.order=r.u64();s.targets=r.u16();s.sdkSequence=r.u16();s.before=r.u16();s.after=r.u16();s.offset=r.u16();s.length=r.u16();s.first=r.boolean();if(!s.order||!s.length||s.length>512||s.offset>f.length||s.length>f.length-s.offset)throw tape::Fault("NativeMP selection bounds");}
 return f;
}
inline void nativeRadio(tape::Writer&w,const native_mp::RadioIdentity&x){w.boolean(x.endpoint!=0);if(!x.endpoint)return;w.u64(x.endpoint);w.u64(x.link);w.u64(x.startOrdinal);w.session(x.mp);w.array(x.mac);w.array(x.bssid);w.u16(x.channel);}
inline native_mp::RadioIdentity nativeRadio(tape::Reader&r){native_mp::RadioIdentity x;if(!r.boolean())return x;x.endpoint=r.u64();x.link=r.u64();x.startOrdinal=r.u64();x.mp=r.session();x.mac=r.array<6>();x.bssid=r.array<6>();x.channel=r.u16();return x;}
inline void nativeBeaconIdentity(tape::Writer&w,const native_mp::BeaconIdentity&b){w.u64(b.endpoint);w.u64(b.link);w.u64(b.advertisement);w.array(b.mac);w.array(b.bssid);w.u16(b.channel);}
inline native_mp::BeaconIdentity nativeBeaconIdentity(tape::Reader&r){native_mp::BeaconIdentity b;b.endpoint=r.u64();b.link=r.u64();b.advertisement=r.u64();b.mac=r.array<6>();b.bssid=r.array<6>();b.channel=r.u16();
 if(b.endpoint){if(!b.link||!b.advertisement||b.channel<1||b.channel>13||b.mac!=b.bssid||!native_mp::phy::unicast(b.mac))throw tape::Fault("NativeMP beacon parent");}
 else if(b.link||b.advertisement||b.channel||b.mac!=std::array<uint8_t,6>{}||b.bssid!=std::array<uint8_t,6>{})throw tape::Fault("NativeMP empty beacon parent");return b;}
inline void nativeBeaconSchedule(tape::Writer&w,const native_mp::BeaconSchedule&b){w.u8(uint8_t(b.model));nativeBeaconIdentity(w,b.parent);w.u64(b.anchorFrame);w.u64(b.anchorTick64);w.u16(b.intervalTu);}
inline native_mp::BeaconSchedule nativeBeaconSchedule(tape::Reader&r){native_mp::BeaconSchedule b;const auto model=r.u8();if(model!=uint8_t(native_mp::BeaconModel::Tu1024Quantized0Rtt))throw tape::Fault("NativeMP beacon model");b.model=native_mp::BeaconModel(model);b.parent=nativeBeaconIdentity(r);b.anchorFrame=r.u64();b.anchorTick64=r.u64();b.intervalTu=r.u16();if(b.anchorTick64>UINT64_MAX/64||b.intervalTu<10||b.intervalTu>1000)throw tape::Fault("NativeMP beacon schedule");return b;}
inline void nativeOptionalSession(tape::Writer&w,native_mp::Bus::Session s){if(!s.epoch&&s.aid)throw tape::Fault("NativeMP empty optional epoch");w.boolean(s.epoch!=0);if(s.epoch)w.session(s);}
inline native_mp::Bus::Session nativeOptionalSession(tape::Reader&r){return r.boolean()?r.session():native_mp::Bus::Session{};}
inline void nativeBeaconRadio(tape::Writer&w,const native_mp::RadioIdentity&x){w.boolean(x.endpoint!=0);if(!x.endpoint)return;w.u64(x.endpoint);w.u64(x.link);w.u64(x.startOrdinal);nativeOptionalSession(w,x.mp);w.array(x.mac);w.array(x.bssid);w.u16(x.channel);}
inline native_mp::RadioIdentity nativeBeaconRadio(tape::Reader&r){native_mp::RadioIdentity x;if(!r.boolean())return x;x.endpoint=r.u64();x.link=r.u64();x.startOrdinal=r.u64();x.mp=nativeOptionalSession(r);x.mac=r.array<6>();x.bssid=r.array<6>();x.channel=r.u16();return x;}
inline void nativePhy(tape::Writer&w,const native_mp::PhyObservation&x){w.u8(uint8_t(x.model));w.u64(x.timestampUs);w.u32(x.counterUs);w.u16(x.featureFlags);w.u16(x.rate);w.u16(x.rssi);}
inline native_mp::PhyObservation nativePhy(tape::Reader&r){native_mp::PhyObservation x;const auto model=r.u8();if(model!=uint8_t(native_mp::PhyModel::Loopback0Rtt))throw tape::Fault("NativeMP PHY model");x.model=native_mp::PhyModel(model);x.timestampUs=r.u64();x.counterUs=r.u32();x.featureFlags=r.u16();x.rate=r.u16();x.rssi=r.u16();if(x.featureFlags!=2||x.rate!=20||x.rssi)throw tape::Fault("NativeMP PHY parameters");return x;}
inline void nativeBeacon(tape::Writer&w,const native_mp::Beacon&b){w.u64(b.lease);w.u64(b.ordinal);w.u64(b.scheduledTick64);w.u64(b.producedFrame);w.u64(b.producedTick64);nativeBeaconSchedule(w,b.schedule);nativeOptionalSession(w,b.sourceMp);nativeBeaconRadio(w,b.receiver);w.u16(b.receiverAid);w.u16(b.nativeBeaconWord);w.u16(b.vSyncReference);nativePhy(w,b.phy);}
inline native_mp::Beacon nativeBeacon(tape::Reader&r){native_mp::Beacon b;b.lease=r.u64();b.ordinal=r.u64();b.scheduledTick64=r.u64();b.producedFrame=r.u64();b.producedTick64=r.u64();b.schedule=nativeBeaconSchedule(r);b.sourceMp=nativeOptionalSession(r);b.receiver=nativeBeaconRadio(r);b.receiverAid=r.u16();b.nativeBeaconWord=r.u16();b.vSyncReference=r.u16();b.phy=nativePhy(r);
 if(!b.ordinal||!b.schedule.parent.endpoint||b.producedTick64>UINT64_MAX/64||b.producedTick64<b.scheduledTick64||b.scheduledTick64<=b.schedule.anchorTick64||b.producedFrame<b.schedule.anchorFrame)throw tape::Fault("NativeMP beacon production");return b;}
inline void nativeScanWindow(tape::Writer&w,const native_mp::ScanWindow&s){w.u64(s.endpoint);w.u64(s.link);w.u64(s.serial);w.u64(s.frame);w.u64(s.tick64);w.array(s.mac);w.array(s.filter);w.u16(s.channel);}
inline native_mp::ScanWindow nativeScanWindow(tape::Reader&r,bool bound){native_mp::ScanWindow s;s.endpoint=r.u64();s.link=r.u64();s.serial=r.u64();s.frame=r.u64();s.tick64=r.u64();s.mac=r.array<6>();s.filter=r.array<6>();s.channel=r.u16();
 if(!s.serial||s.tick64>UINT64_MAX/64||s.channel<1||s.channel>13||(bound?(!s.endpoint||!s.link||!native_mp::phy::unicast(s.mac)):(s.endpoint||s.link||s.mac!=std::array<uint8_t,6>{})))throw tape::Fault("DQ cold scan binding");return s;}
inline void nativeManagement(tape::Writer&w,const native_mp::ManagementBeacon&f){if(f.length<36||f.length>512)throw tape::Fault("DQ management frame bounds");nativeBeacon(w,f.beacon);w.u16(f.length);for(unsigned i=0;i<f.length;++i)w.u8(f.bytes[i]);}
inline native_mp::ManagementBeacon nativeManagement(tape::Reader&r){native_mp::ManagementBeacon f;f.beacon=nativeBeacon(r);f.length=r.u16();if(f.length<36||f.length>512)throw tape::Fault("DQ management frame bounds");for(unsigned i=0;i<f.length;++i)f.bytes[i]=r.u8();if(f.beacon.lease||f.beacon.receiver.endpoint||f.beacon.receiverAid)throw tape::Fault("DQ management producer ownership");return f;}
inline void encodeNativeMpRequest(tape::Writer& w,const native_mp::Request& q){
 if(q.version!=native_mp::Version)throw tape::Fault("NativeMP request version");nativeCapability(w,q.contract);w.u8(uint8_t(q.op));if(q.op!=native_mp::Operation::Claim&&(q.op<native_mp::Operation::BindBeacon||q.op==native_mp::Operation::EndParent||q.op==native_mp::Operation::TakeRound))w.session(q.source);else if(q.op>=native_mp::Operation::BindBeacon&&q.op<=native_mp::Operation::ReleaseBeacon&&q.source!=native_mp::Bus::Session{})throw tape::Fault("NativeMP beacon has no MP control source");
 if(native_mp::coldOperation(q.op)&&(!native_mp::dqColdContract(q.contract)||q.source!=native_mp::Bus::Session{}))throw tape::Fault("DQ cold capability/source");
 switch(q.op){
 case native_mp::Operation::BindScanReceiver:nativeScanWindow(w,q.scanWindow);break;
 case native_mp::Operation::TakeScanFrame:case native_mp::Operation::EndScanReceiver:case native_mp::Operation::SealScanReceiver:if(!q.scanWindow.serial)throw tape::Fault("DQ cold serial");w.u64(q.scanWindow.serial);break;
 case native_mp::Operation::ReleaseScanFrame:if(!q.scanWindow.serial||!q.lease)throw tape::Fault("DQ cold lease");w.u64(q.scanWindow.serial);w.u64(q.lease);break;
 case native_mp::Operation::PublishManagement:nativeManagement(w,q.management);break;
 case native_mp::Operation::Claim:nativeParameters(w,q.parameters);break;
 case native_mp::Operation::BindMp:nativeParameters(w,q.parameters);for(auto x:q.seeds)w.u16(x);break;
 case native_mp::Operation::Enqueue:{const auto& x=q.offer;if(x.source!=q.source)throw tape::Fault("NativeMP offer source");w.u64(x.order);for(auto n:{x.original,x.initialTargets,x.port,x.priority,x.length})w.u16(n);break;}
 case native_mp::Operation::PrepareChild:case native_mp::Operation::PollParent:if(q.frame.source!=q.source)throw tape::Fault("NativeMP frame source");nativeFrame(w,q.frame);break;
 case native_mp::Operation::BindBeacon:nativeBeaconSchedule(w,q.beaconSchedule);break;
 case native_mp::Operation::EndParent:if((q.contract!=native_mp::Sdk400Contract&&q.contract!=native_mp::EotEmptyContract&&q.contract!=native_mp::EotMemberContract)||!q.source.epoch||q.source.aid||!q.beaconSchedule.parent.endpoint||!q.beaconSchedule.parent.link||!q.beaconSchedule.parent.advertisement)throw tape::Fault("NativeMP EndParent capability");nativeBeaconSchedule(w,q.beaconSchedule);break;
 case native_mp::Operation::PublishBeacon:if(q.beacon.lease||q.beacon.receiver.endpoint||q.beacon.receiverAid||!q.beacon.ordinal||q.beacon.producedTick64<q.beacon.scheduledTick64||q.beacon.producedTick64>UINT64_MAX/64)throw tape::Fault("NativeMP publish beacon fields");nativeBeacon(w,q.beacon);break;
 case native_mp::Operation::TakeBeacon:case native_mp::Operation::TakeIndication:case native_mp::Operation::TakeRound:case native_mp::Operation::Retire:break;
 case native_mp::Operation::ReleaseBeacon:case native_mp::Operation::ReleaseIndication:w.u64(q.lease);break;
 case native_mp::Operation::ReleaseDescriptor:w.u64(q.order);break;
 default:throw tape::Fault("NativeMP operation");
 }
 if(w.bytes.size()>NativeMpMaxWire-17)throw tape::Fault("NativeMP request limit");
}
inline native_mp::Request decodeNativeMpRequest(tape::Reader& r){
 native_mp::Request q;q.contract=nativeCapability(r);auto op=r.u8();if(op>uint8_t(native_mp::Operation::TakeRound))throw tape::Fault("NativeMP operation");q.op=native_mp::Operation(op);if(q.op!=native_mp::Operation::Claim&&(q.op<native_mp::Operation::BindBeacon||q.op==native_mp::Operation::EndParent||q.op==native_mp::Operation::TakeRound))q.source=r.session();
 if(native_mp::coldOperation(q.op)&&!native_mp::dqColdContract(q.contract))throw tape::Fault("DQ cold capability");
 switch(q.op){
 case native_mp::Operation::BindScanReceiver:q.scanWindow=nativeScanWindow(r,false);break;
 case native_mp::Operation::TakeScanFrame:case native_mp::Operation::EndScanReceiver:case native_mp::Operation::SealScanReceiver:q.scanWindow.serial=r.u64();if(!q.scanWindow.serial)throw tape::Fault("DQ cold serial");break;
 case native_mp::Operation::ReleaseScanFrame:q.scanWindow.serial=r.u64();q.lease=r.u64();if(!q.scanWindow.serial||!q.lease)throw tape::Fault("DQ cold lease");break;
 case native_mp::Operation::PublishManagement:q.management=nativeManagement(r);break;
 case native_mp::Operation::Claim:q.parameters=nativeParameters(r);break;
 case native_mp::Operation::BindMp:q.parameters=nativeParameters(r);for(auto& x:q.seeds)x=r.u16();break;
 case native_mp::Operation::Enqueue:{auto& x=q.offer;x.source=q.source;x.order=r.u64();x.original=r.u16();x.initialTargets=r.u16();x.port=r.u16();x.priority=r.u16();x.length=r.u16();const bool noRecipients=native_mp::zeroSm64ParentDestination(q.contract,x);if(!x.order||((!x.original||!x.initialTargets)&&!noRecipients)||(x.initialTargets&~x.original)||x.port>15||x.priority>3||!x.length||x.length>512)throw tape::Fault("NativeMP offer fields");break;}
 case native_mp::Operation::PrepareChild:case native_mp::Operation::PollParent:q.frame=nativeFrame(r);if(q.frame.source!=q.source)throw tape::Fault("NativeMP frame source");break;
 case native_mp::Operation::BindBeacon:q.beaconSchedule=nativeBeaconSchedule(r);if(q.beaconSchedule.parent.endpoint)throw tape::Fault("NativeMP new beacon binding");break;
 case native_mp::Operation::EndParent:q.beaconSchedule=nativeBeaconSchedule(r);if((q.contract!=native_mp::Sdk400Contract&&q.contract!=native_mp::EotEmptyContract&&q.contract!=native_mp::EotMemberContract)||!q.source.epoch||q.source.aid||!q.beaconSchedule.parent.endpoint||!q.beaconSchedule.parent.link||!q.beaconSchedule.parent.advertisement)throw tape::Fault("NativeMP EndParent capability");break;
 case native_mp::Operation::PublishBeacon:q.beacon=nativeBeacon(r);if(q.beacon.lease||q.beacon.receiver.endpoint)throw tape::Fault("NativeMP publish beacon ownership");break;
 case native_mp::Operation::TakeBeacon:case native_mp::Operation::TakeIndication:case native_mp::Operation::TakeRound:case native_mp::Operation::Retire:break;
 case native_mp::Operation::ReleaseBeacon:case native_mp::Operation::ReleaseIndication:q.lease=r.u64();if(!q.lease)throw tape::Fault("NativeMP zero lease");break;
 case native_mp::Operation::ReleaseDescriptor:q.order=r.u64();if(!q.order)throw tape::Fault("NativeMP zero order");break;
 }r.end();return q;
}
inline void nativeDelivery(tape::Writer& w,const native_mp::Bus::Delivery& d){w.token(d.token);w.u16(d.sequence);w.u8(d.port);w.u16(d.wire_sequence);w.u16(uint16_t(d.payload.size()));for(unsigned i=0;i<d.payload.size();++i)w.u8(d.payload.bytes()[i]);}
inline native_mp::Bus::Delivery nativeDelivery(tape::Reader& r){native_mp::Bus::Delivery d;d.token=r.token();d.sequence=r.u16();d.port=r.u8();d.wire_sequence=r.u16();const auto n=r.u16();if(d.token.source.aid>=4||d.token.recipient.aid>=4||d.port>15||!n||n>512)throw tape::Fault("NativeMP delivery bounds");std::array<uint8_t,512> bytes{};for(unsigned i=0;i<n;++i)bytes[i]=r.u8();if(!native_mp::Bus::Payload::from_owned(bytes,n,d.payload))throw tape::Fault("NativeMP delivery payload");return d;}
inline void encodeNativeMpResponse(tape::Writer& w,const native_mp::Response& q,uint32_t contract){
 if(q.round){
  if(q.bank||q.tx||q.beacon||q.beaconSchedule||q.scanWindow||q.scanReception||!native_mp::roundContract(contract)||q.status!=native_mp::Status::Ready||q.driverError||!native_mp::validRoundPair(*q.round,contract))throw tape::Fault("DQ round pair identity");
  // Build both complete sections before modifying the caller's writer. A
  // partial/invalid pair never makes a visible half-response.
  auto bank=std::make_unique<native_mp::Response>();auto tx=std::make_unique<native_mp::Response>();bank->status=tx->status=native_mp::Status::Ready;bank->bank=q.round->bank;tx->tx=q.round->tx;tape::Writer a,b,complete;encodeNativeMpResponse(a,*bank,contract);encodeNativeMpResponse(b,*tx,contract);
  if(a.bytes.size()>UINT16_MAX||b.bytes.size()>UINT16_MAX)throw tape::Fault("DQ round section limit");nativeCapability(complete,contract);complete.u8(uint8_t(q.status));complete.u16(0);complete.u8(7);complete.u16(uint16_t(a.bytes.size()));complete.bytes.insert(complete.bytes.end(),a.bytes.begin(),a.bytes.end());complete.u16(uint16_t(b.bytes.size()));complete.bytes.insert(complete.bytes.end(),b.bytes.begin(),b.bytes.end());
  if(w.bytes.size()+complete.bytes.size()>NativeMpMaxWire-9)throw tape::Fault("DQ round response limit");w.bytes.insert(w.bytes.end(),complete.bytes.begin(),complete.bytes.end());return;
 }
 if(unsigned(bool(q.bank))+unsigned(bool(q.tx))+unsigned(bool(q.beacon))+unsigned(bool(q.beaconSchedule))+unsigned(bool(q.scanWindow))+unsigned(bool(q.scanReception))+unsigned(bool(q.round))>1)throw tape::Fault("NativeMP multiple results");if(q.round&&(!native_mp::roundContract(contract)||q.status!=native_mp::Status::Ready||q.driverError||!native_mp::validRoundPair(*q.round,contract)))throw tape::Fault("DQ round pair identity");nativeCapability(w,contract);w.u8(uint8_t(q.status));w.u16(q.driverError);w.u8(q.bank?1:q.tx?2:q.beacon?3:q.beaconSchedule?4:q.scanWindow?5:q.scanReception?6:q.round?7:0);
 if(q.bank){const auto& b=*q.bank;w.u64(b.lease);w.u64(b.round);w.session(b.recipient);w.boolean(b.parent);w.u16(b.associated);w.u16(b.responded);w.u16(b.prepared);for(const auto& x:b.radio)nativeRadio(w,x);nativePhy(w,b.phy);nativeFrame(w,b.parentFrame);
  if(b.parent)for(unsigned i=1;i<native_mp::MaxOwners;++i){w.boolean(b.childFrames[i].serial!=0);if(b.childFrames[i].serial)nativeFrame(w,b.childFrames[i]);}
  w.u16(b.deliveryCount);if(b.deliveryCount>native_mp::Bus::MaxBatch)throw tape::Fault("NativeMP bank delivery count");for(unsigned i=0;i<b.deliveryCount;++i)nativeDelivery(w,b.deliveries[i]);
 }else if(q.tx){const auto& x=*q.tx;w.u64(x.lease);w.u64(x.round);w.u64(x.frameSerial);w.session(x.source);w.u16(x.missing);w.u16(x.prepared);w.u16(x.recordWords);}
 if(q.beacon)nativeBeacon(w,*q.beacon);else if(q.beaconSchedule)nativeBeaconSchedule(w,*q.beaconSchedule);
 if(q.scanWindow||q.scanReception){if(!native_mp::dqColdContract(contract))throw tape::Fault("DQ cold response family");
  if(q.scanWindow)nativeScanWindow(w,*q.scanWindow);
  else{const auto&s=*q.scanReception;w.u64(s.lease);nativeScanWindow(w,s.window);nativeManagement(w,s.emission);nativePhy(w,s.phy);}}
 if(w.bytes.size()>NativeMpMaxWire-9)throw tape::Fault("NativeMP response limit");
}
inline native_mp::Response decodeNativeMpResponse(tape::Reader& r,uint32_t contract){
 if(nativeCapability(r)!=contract)throw tape::Fault("NativeMP response contract");native_mp::Response q;const auto status=r.u8();if(status>uint8_t(native_mp::Status::Exhausted)||status==uint8_t(native_mp::Status::Pending)||status==uint8_t(native_mp::Status::Deferred))throw tape::Fault("NativeMP wire status");q.status=native_mp::Status(status);q.driverError=r.u16();const auto kind=r.u8();if(kind>7||(kind==7&&!native_mp::roundContract(contract))||((kind==5||kind==6)&&!native_mp::dqColdContract(contract))||(kind&&q.status!=native_mp::Status::Ready))throw tape::Fault("NativeMP indication status");
 if(kind==1){q.bank.emplace();auto& b=*q.bank;b.lease=r.u64();b.round=r.u64();b.recipient=r.session();b.parent=r.boolean();b.associated=r.u16();b.responded=r.u16();b.prepared=r.u16();for(auto& x:b.radio)x=nativeRadio(r);b.phy=nativePhy(r);b.parentFrame=nativeFrame(r);
  if(!b.lease||!b.round||b.recipient.aid>=4||b.parent!=(b.recipient.aid==0)||b.associated>14||(b.associated&1)||(b.responded&~b.associated)||(b.responded&~b.parentFrame.targets)||(b.prepared&~b.responded)||b.parentFrame.source.aid)throw tape::Fault("NativeMP bank identity");
  if(b.radio[0].mp!=b.parentFrame.source||!native_mp::phy::valid(b.radio[0],true))throw tape::Fault("NativeMP parent radio");
  for(unsigned i=1;i<native_mp::MaxOwners;++i){const auto& x=b.radio[i];if(x.endpoint){if(x.mp.aid!=i||!native_mp::phy::pair(b.radio[0],x))throw tape::Fault("NativeMP child radio");}else if(b.responded&(1u<<i))throw tape::Fault("NativeMP response without copied-poll radio");}
  if(b.radio[b.recipient.aid].mp!=b.recipient)throw tape::Fault("NativeMP recipient radio");
  if(b.parent)for(unsigned i=1;i<native_mp::MaxOwners;++i)if(r.boolean()){b.childFrames[i]=nativeFrame(r);if(b.childFrames[i].source.aid!=i||(b.prepared&(1u<<i))==0)throw tape::Fault("NativeMP prepared child identity");}
  if(b.parent)for(unsigned i=1;i<native_mp::MaxOwners;++i)if(bool(b.childFrames[i].serial)!=bool(b.prepared&(1u<<i)))throw tape::Fault("NativeMP absent prepared frame");
  b.deliveryCount=r.u16();if(b.deliveryCount>native_mp::Bus::MaxBatch)throw tape::Fault("NativeMP delivery count");for(unsigned i=0;i<b.deliveryCount;++i){b.deliveries[i]=nativeDelivery(r);if(b.deliveries[i].token.recipient!=b.recipient)throw tape::Fault("NativeMP bank recipient");}
 }else if(kind==2){q.tx.emplace();auto& x=*q.tx;x.lease=r.u64();x.round=r.u64();x.frameSerial=r.u64();x.source=r.session();x.missing=r.u16();x.prepared=r.u16();x.recordWords=r.u16();if(!x.lease||!x.round||(!x.frameSerial&&(x.prepared&(1u<<x.source.aid)))||!x.source.aid||x.source.aid>=4||x.missing>14||x.prepared>14||x.recordWords!=24)throw tape::Fault("NativeMP TX identity");}
 if(kind==3){q.beacon=nativeBeacon(r);const auto&b=*q.beacon;const auto&x=b.receiver;if(!b.lease||!x.endpoint||!x.link||!b.receiverAid||b.receiverAid>=native_mp::MaxOwners||(x.mp.epoch&&x.mp.aid!=b.receiverAid)||!native_mp::phy::unicast(x.mac)||x.mac==b.schedule.parent.mac||x.bssid!=b.schedule.parent.bssid||x.channel!=b.schedule.parent.channel)throw tape::Fault("NativeMP received beacon identity");}
 else if(kind==4){q.beaconSchedule=nativeBeaconSchedule(r);if(!q.beaconSchedule->parent.endpoint)throw tape::Fault("NativeMP bound beacon identity");}
 if(kind==5)q.scanWindow=nativeScanWindow(r,true);
 else if(kind==6){q.scanReception.emplace();auto&s=*q.scanReception;s.lease=r.u64();s.window=nativeScanWindow(r,true);s.emission=nativeManagement(r);s.phy=nativePhy(r);if(!s.lease)throw tape::Fault("DQ cold zero lease");}
 if(kind==7){
  if(q.driverError)throw tape::Fault("DQ round driver error");const auto take=[&](){const unsigned n=r.u16();if(!n||n>NativeMpMaxWire)throw tape::Fault("DQ round section");tape::Bytes bytes;bytes.reserve(n);for(unsigned i=0;i<n;++i)bytes.push_back(r.u8());return bytes;};
  const auto a=take(),b=take();if(a.size()<10||b.size()<10||a[9]!=1||b[9]!=2)throw tape::Fault("DQ round section order/depth");
  tape::Reader ar(a,nullptr,NativeMpMaxWire),br(b,nullptr,NativeMpMaxWire);
  auto first=std::unique_ptr<native_mp::Response>(new native_mp::Response(decodeNativeMpResponse(ar,contract)));auto second=std::unique_ptr<native_mp::Response>(new native_mp::Response(decodeNativeMpResponse(br,contract)));
  if(first->status!=native_mp::Status::Ready||second->status!=native_mp::Status::Ready||first->driverError||second->driverError||!first->bank||first->tx||first->round||!second->tx||second->bank||second->round)throw tape::Fault("DQ round section kind");
  auto pair=std::make_shared<native_mp::RoundPair>();pair->bank=std::move(*first->bank);pair->tx=*second->tx;if(!native_mp::validRoundPair(*pair,contract))throw tape::Fault("DQ round pair mismatch");q.round=std::move(pair);
 }
 r.end();return q;
}
inline void encodeNativeMpAdmission(tape::Writer& w,const native_mp::Admission& n){nativeCapability(w,0);w.u64(n.endpoint);w.u64(n.revision);w.u64(n.frameSerial);w.u64(n.order);w.message(n.message);w.u16(n.sdkSequence);}
inline native_mp::Admission decodeNativeMpAdmission(tape::Reader& r){if(r.u16()!=native_mp::Version||r.u32()!=0)throw tape::Fault("NativeMP admission capability");native_mp::Admission n;n.endpoint=r.u64();n.revision=r.u64();n.frameSerial=r.u64();n.order=r.u64();n.message=r.message();n.sdkSequence=r.u16();r.end();if(!n.endpoint||!n.revision||!n.frameSerial||!n.order||n.message.source.aid>=4||(n.message.port&8? n.message.wire_sequence!=n.sdkSequence>>1:n.sdkSequence!=0xffff))throw tape::Fault("NativeMP admission identity");return n;}
} // namespace melonDS::wm_sdk::net
