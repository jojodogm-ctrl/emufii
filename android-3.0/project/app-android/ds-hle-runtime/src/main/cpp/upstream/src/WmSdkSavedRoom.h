// Header-only MPDS admission identity; no ROM loader, guest state or callbacks.
#pragma once
#include "MpdsRoomBootstrap.h"
#include "WmSdkMessageBus.h"
#include "NsmbPrepIdentity.h"
#include "MkdsMenuPrepIdentity.h"

namespace melonDS::wm_sdk {
using SavedRoomOffer = mpds_room::Offer;
enum class SavedRoomState : std::uint8_t { Pending, Ready, Rejected };
enum class SavedRoomReason : std::uint8_t {
    None, Unsupported, NotOffered, InvalidEndpoint, InvalidOffer, Busy,
    Duplicate, Mismatch, Stale, Disconnected, Capacity
};
struct SavedRoomResult {
    SavedRoomState state = SavedRoomState::Rejected;
    SavedRoomReason reason = SavedRoomReason::NotOffered;
    std::uint64_t room = 0, epoch = 0; // real parent token, agreed offer epoch
    std::uint16_t members = 0; // AID bitmap, populated only when Ready
    wm_prototype::MessageBus::Session session{}; // fresh transport identity
};
namespace saved_room {
inline bool valid(const SavedRoomOffer& o) {
    // Generated profiles agree on a manifest hash, not a built-in asset pin.
    // Each endpoint must separately verify its bytes before making this offer.
    // Keep this identity equal to mkds_menu_prep::generated::Profile without
    // pulling its core/SDK decoder into the transport's header dependency cycle.
    if(o.profile=="mkds-menu-amce-generated-v1") return o.players>=2 && o.players<=8
        && o.seat>=1 && o.seat<=o.players && o.epoch && o.bufferTicks==8
        && o.savedAid<o.players && ((o.seat==1)==(o.savedAid==0))
        && o.romSha==mkds_menu_prep::RomSha && o.setSha.size()==64
        && o.setSha.find_first_not_of("0123456789abcdef")==std::string::npos;
    if(o.profile==nsmb_prep::GeneratedProfile) return o.players==2 && o.seat>=1 && o.seat<=2 && o.epoch
        && o.bufferTicks==10 && o.savedAid==o.seat-1 && o.romSha==nsmb_prep::RomSha
        && o.setSha.size()==64 && o.setSha.find_first_not_of("0123456789abcdef")==std::string::npos;
    if(o.profile==mkds_menu_prep::Profile) return mkds_menu_prep::supported(o.players) && o.seat>=1 && o.seat<=o.players && o.epoch
        && o.bufferTicks==8 && o.savedAid==mkds_menu_prep::set(o.players).seats[o.seat-1].aid && o.romSha==mkds_menu_prep::RomSha
        && o.setSha==mkds_menu_prep::set(o.players).sha;
    if(o.profile==nsmb_prep::CartridgeProfile) return o.players==2 && o.seat>=1 && o.seat<=2 && o.epoch
        && o.bufferTicks==10 && o.savedAid==o.seat-1 && o.romSha==nsmb_prep::RomSha
        && std::string(nsmb_prep::CartridgeSetSha).size()==64 && o.setSha==nsmb_prep::CartridgeSetSha;
    if(o.profile==nsmb_prep::Profile) return o.players==2 && o.seat>=1 && o.seat<=2 && o.epoch
        && o.bufferTicks==8 && o.savedAid==o.seat-1 && o.romSha==nsmb_prep::RomSha
        && std::string(nsmb_prep::SetSha).size()==64 && o.setSha==nsmb_prep::SetSha;
    return false;
}
inline bool matches(const SavedRoomOffer& a, const SavedRoomOffer& b) {
    return a.profile == b.profile && a.romSha == b.romSha && a.setSha == b.setSha &&
        a.epoch == b.epoch && a.players == b.players && a.bufferTicks == b.bufferTicks;
}
} // namespace saved_room
} // namespace melonDS::wm_sdk
