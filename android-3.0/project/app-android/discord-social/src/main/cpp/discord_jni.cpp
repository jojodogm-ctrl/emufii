// JNI bridge between eu.emufii.discord.NativeDiscordBackend and the Discord
// Social SDK (discordpp). Every entry point runs on the backend's single
// "discord-social" thread, which also pumps discordpp::RunCallbacks, so no
// state here needs a lock.

#include <jni.h>

#include <cstdarg>
#include <cstdint>
#include <map>
#include <memory>
#include <optional>
#include <string>
#include <vector>

#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

namespace {

// Ordinals of eu.emufii.discord.DiscordStatus.
enum JavaStatus : jint { kUnavailable = 0, kSignedOut = 1, kConnecting = 2, kReady = 3, kError = 4 };

JavaVM* gVm = nullptr;
jobject gOwner = nullptr;
uint64_t gApplicationId = 0;
uint64_t gAuthEpoch = 0;
uint64_t gTokenRequest = 0;
std::shared_ptr<discordpp::Client> gClient;
uint64_t gLobbyId = 0;
std::string gLobbySecret;
std::optional<discordpp::Call> gCall;
std::map<jlong, discordpp::ActivityInvite> gInvites;
jlong gNextInvite = 1;

JNIEnv* env() {
    JNIEnv* e = nullptr;
    gVm->GetEnv(reinterpret_cast<void**>(&e), JNI_VERSION_1_6);
    return e;
}

std::string str(JNIEnv* e, jstring s) {
    if (!s) return {};
    const char* c = e->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) e->ReleaseStringUTFChars(s, c);
    return out;
}

// Local reference or null; callers pass it straight back to Java.
jstring jstr(JNIEnv* e, const std::optional<std::string>& s) {
    return s ? e->NewStringUTF(s->c_str()) : nullptr;
}

void call(const char* name, const char* sig, ...) {
    JNIEnv* e = env();
    if (!e || !gOwner) return;
    jclass cls = e->GetObjectClass(gOwner);
    jmethodID m = e->GetMethodID(cls, name, sig);
    e->DeleteLocalRef(cls);
    if (!m) { e->ExceptionClear(); return; }
    va_list args;
    va_start(args, sig);
    e->CallVoidMethodV(gOwner, m, args);
    va_end(args);
    if (e->ExceptionCheck()) e->ExceptionClear();
}

void status(JavaStatus s, const char* detail = nullptr) {
    JNIEnv* e = env();
    jstring d = detail ? e->NewStringUTF(detail) : nullptr;
    call("onStatus", "(ILjava/lang/String;)V", static_cast<jint>(s), d);
    if (d) e->DeleteLocalRef(d);
}

// Null without a picture of their own: AvatarUrl would answer with one of Discord's default faces.
std::optional<std::string> avatarOf(const discordpp::UserHandle& user) {
    if (!user.Avatar()) return std::nullopt;
    return user.AvatarUrl(discordpp::UserHandle::AvatarType::Gif, discordpp::UserHandle::AvatarType::Png);
}

void publishUser() {
    JNIEnv* e = env();
    auto me = gClient->GetCurrentUserV2();
    jstring name = me ? e->NewStringUTF(me->DisplayName().c_str()) : nullptr;
    jstring avatar = me ? jstr(e, avatarOf(*me)) : nullptr;
    call("onUser", "(JLjava/lang/String;Ljava/lang/String;)V", static_cast<jlong>(me ? me->Id() : 0), name, avatar);
    if (name) e->DeleteLocalRef(name);
    if (avatar) e->DeleteLocalRef(avatar);
}

void publishFriends() {
    JNIEnv* e = env();
    call("onFriendsBegin", "()V");
    for (auto& relationship : gClient->GetRelationships()) {
        if (relationship.DiscordRelationshipType() != discordpp::RelationshipType::Friend) continue;
        auto user = relationship.User();
        if (!user) continue;
        bool online = user->Status() != discordpp::StatusType::Offline;
        std::optional<std::string> details, state, partyId;
        int32_t size = 0, max = 0;
        bool inEmufii = false;
        if (auto activity = user->GameActivity()) {
            inEmufii = activity->ApplicationId() && *activity->ApplicationId() == gApplicationId;
            details = activity->Details();
            state = activity->State();
            if (auto party = activity->Party()) {
                partyId = party->Id();
                size = party->CurrentSize();
                max = party->MaxSize();
            }
        }
        jstring jName = e->NewStringUTF(user->DisplayName().c_str());
        jstring jDetails = jstr(e, details), jState = jstr(e, state), jParty = jstr(e, partyId);
        jstring jAvatar = jstr(e, avatarOf(*user));
        call("onFriend", "(JLjava/lang/String;ZZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;IILjava/lang/String;)V",
             static_cast<jlong>(user->Id()), jName, static_cast<jboolean>(online), static_cast<jboolean>(inEmufii),
             jDetails, jState, jParty, static_cast<jint>(size), static_cast<jint>(max), jAvatar);
        for (jobject o : {static_cast<jobject>(jName), static_cast<jobject>(jDetails),
                          static_cast<jobject>(jState), static_cast<jobject>(jParty), static_cast<jobject>(jAvatar)})
            if (o) e->DeleteLocalRef(o);
    }
    call("onFriendsEnd", "()V");
}

void publishSecret(const std::string& secret) {
    JNIEnv* e = env();
    jstring s = e->NewStringUTF(secret.c_str());
    call("onJoinSecret", "(Ljava/lang/String;)V", s);
    e->DeleteLocalRef(s);
}

void publishReady() {
    publishUser();
    publishFriends();
    status(kReady);
}

void connectWith(const std::string& accessToken) {
    const auto request = ++gTokenRequest;
    gClient->UpdateToken(discordpp::AuthorizationTokenType::Bearer, accessToken,
        [request](discordpp::ClientResult result) {
            if (request != gTokenRequest) return;
            if (!result.Successful()) status(kError, "update-token");
            else if (gClient->GetStatus() == discordpp::Client::Status::Disconnected) gClient->Connect();
            else if (gClient->GetStatus() == discordpp::Client::Status::Ready) publishReady();
        });
}

void endCall() {
    if (!gCall) return;
    gCall.reset();
    gClient->EndCalls([] {});
    call("onCall", "(Z)V", static_cast<jboolean>(false));
}

}  // namespace

extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void*) {
    gVm = vm;
    return JNI_VERSION_1_6;
}

#define JNI_FN(name) extern "C" JNIEXPORT void JNICALL Java_eu_emufii_discord_NativeDiscordBackend_##name

JNI_FN(nativeInit)(JNIEnv* e, jobject self, jlong applicationId) {
    if (gClient) return;
    gOwner = e->NewGlobalRef(self);
    gApplicationId = static_cast<uint64_t>(applicationId);
    gClient = std::make_shared<discordpp::Client>();
    // Unauthenticated Rich Presence (Android, SDK 1.10+) goes through the installed Discord app.
    gClient->SetApplicationId(gApplicationId);

    gClient->SetStatusChangedCallback([](discordpp::Client::Status s, discordpp::Client::Error, int32_t) {
        switch (s) {
        case discordpp::Client::Status::Ready:
            publishReady();
            break;
        case discordpp::Client::Status::Disconnected:
            status(kSignedOut);
            break;
        default:
            status(kConnecting);
        }
    });
    gClient->SetRelationshipCreatedCallback([](auto&&...) { publishFriends(); });
    gClient->SetRelationshipDeletedCallback([](auto&&...) { publishFriends(); });
    gClient->SetTokenExpirationCallback([] { call("onTokenExpiring", "()V"); });
    gClient->SetUserUpdatedCallback([](uint64_t userId) {
        auto me = gClient->GetCurrentUserV2();
        if (me && me->Id() == userId) publishUser();
        publishFriends();
    });

    // Registered before Connect: Discord holds a cold-start join for 180 s only.
    gClient->SetActivityJoinCallback([](std::string secret) { publishSecret(secret); });
    gClient->SetActivityInviteCreatedCallback([](discordpp::ActivityInvite invite) {
        if (invite.ApplicationId() != gApplicationId) return;
        jlong id = gNextInvite++;
        bool request = invite.Type() == discordpp::ActivityActionTypes::JoinRequest;
        uint64_t sender = invite.SenderId();
        gInvites.insert_or_assign(id, invite);
        JNIEnv* e = env();
        auto user = gClient->GetUser(sender);
        jstring name = user ? e->NewStringUTF(user->DisplayName().c_str()) : nullptr;
        jstring avatar = user ? jstr(e, avatarOf(*user)) : nullptr;
        call("onInvite", "(JZJLjava/lang/String;Ljava/lang/String;)V", id, static_cast<jboolean>(request),
             static_cast<jlong>(sender), name, avatar);
        if (name) e->DeleteLocalRef(name);
        if (avatar) e->DeleteLocalRef(avatar);
    });
    status(kSignedOut);
}

JNI_FN(nativeRunCallbacks)(JNIEnv*, jobject) { discordpp::RunCallbacks(); }

JNI_FN(nativeConnect)(JNIEnv* e, jobject, jstring accessToken) {
    if (!gClient) return;
    connectWith(str(e, accessToken));
}

JNI_FN(nativeSignOut)(JNIEnv*, jobject) {
    ++gAuthEpoch;
    ++gTokenRequest;
    if (!gClient) return;
    endCall();
    if (gLobbyId) gClient->LeaveLobby(gLobbyId, [](discordpp::ClientResult) {});
    gLobbyId = 0;
    gLobbySecret.clear();
    gInvites.clear();
    gClient->Disconnect();
    call("onUser", "(JLjava/lang/String;Ljava/lang/String;)V", static_cast<jlong>(0), static_cast<jstring>(nullptr),
         static_cast<jstring>(nullptr));
    status(kSignedOut);
}

JNI_FN(nativeUpdatePresence)(JNIEnv* e, jobject, jstring details, jstring state, jstring partyId, jint partySize,
                             jint partyMax, jstring joinSecret, jlong startSeconds, jstring largeImage,
                             jstring largeText) {
    if (!gClient) return;
    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Playing);
    activity.SetDetails(str(e, details));
    if (state) activity.SetState(str(e, state));
    if (startSeconds > 0) {
        discordpp::ActivityTimestamps timestamps;
        timestamps.SetStart(static_cast<uint64_t>(startSeconds));
        activity.SetTimestamps(timestamps);
    }
    if (largeImage) {
        discordpp::ActivityAssets assets;
        assets.SetLargeImage(str(e, largeImage));
        if (largeText) assets.SetLargeText(str(e, largeText));
        activity.SetAssets(assets);
    }
    if (partyId) {
        discordpp::ActivityParty party;
        party.SetId(str(e, partyId));
        party.SetCurrentSize(partySize);
        party.SetMaxSize(partyMax);
        activity.SetParty(party);
    }
    if (joinSecret) {
        discordpp::ActivitySecrets secrets;
        secrets.SetJoin(str(e, joinSecret));
        activity.SetSecrets(secrets);
        // The same Emufii room can be joined by the desktop client as well.
        activity.SetSupportedPlatforms(static_cast<discordpp::ActivityGamePlatforms>(
            static_cast<int>(discordpp::ActivityGamePlatforms::Android) |
            static_cast<int>(discordpp::ActivityGamePlatforms::Desktop)));
    }
    gClient->UpdateRichPresence(activity, [](discordpp::ClientResult) {});
}

JNI_FN(nativeClearPresence)(JNIEnv*, jobject) {
    if (gClient) gClient->ClearRichPresence();
}

JNI_FN(nativeJoinLobby)(JNIEnv* e, jobject, jstring secret) {
    if (!gClient) return;
    std::string wanted = str(e, secret);
    gLobbySecret = wanted;
    const auto epoch = gAuthEpoch;
    gClient->CreateOrJoinLobby(wanted, [wanted, epoch](discordpp::ClientResult result, uint64_t lobbyId) {
        // A newer room was entered, or the account changed, while this one was being joined.
        if (wanted != gLobbySecret || epoch != gAuthEpoch) {
            if (result.Successful()) gClient->LeaveLobby(lobbyId, [](discordpp::ClientResult) {});
            return;
        }
        gLobbyId = result.Successful() ? lobbyId : 0;
        call("onLobby", "(J)V", static_cast<jlong>(gLobbyId));
    });
}

JNI_FN(nativeLeaveLobby)(JNIEnv*, jobject) {
    if (!gClient) return;
    endCall();
    if (gLobbyId) gClient->LeaveLobby(gLobbyId, [](discordpp::ClientResult) {});
    gLobbyId = 0;
    gLobbySecret.clear();
}

JNI_FN(nativeStartCall)(JNIEnv*, jobject) {
    if (!gClient || !gLobbyId || gCall) return;
    discordpp::Call c = gClient->StartCall(gLobbyId);
    if (!c) return;  // Already in this lobby's call.
    c.SetSpeakingStatusChangedCallback([](uint64_t userId, bool speaking) {
        call("onSpeaking", "(JZ)V", static_cast<jlong>(userId), static_cast<jboolean>(speaking));
    });
    c.SetStatusChangedCallback([](discordpp::Call::Status state, discordpp::Call::Error, int32_t) {
        call("onCall", "(Z)V", static_cast<jboolean>(state == discordpp::Call::Status::Connected));
    });
    gCall = c;
}

JNI_FN(nativeEndCall)(JNIEnv*, jobject) {
    if (gClient) endCall();
}

JNI_FN(nativeSetOutputVolume)(JNIEnv*, jobject, jfloat v) { if (gClient) gClient->SetOutputVolume(v); }
JNI_FN(nativeSetInputVolume)(JNIEnv*, jobject, jfloat v) { if (gClient) gClient->SetInputVolume(v); }
JNI_FN(nativeSetSelfMute)(JNIEnv*, jobject, jboolean m) { if (gClient) gClient->SetSelfMuteAll(m); }
JNI_FN(nativeSetSelfDeaf)(JNIEnv*, jobject, jboolean d) { if (gClient) gClient->SetSelfDeafAll(d); }

JNI_FN(nativeSetParticipantVolume)(JNIEnv*, jobject, jlong userId, jfloat v) {
    if (gCall) gCall->SetParticipantVolume(static_cast<uint64_t>(userId), v);
}

JNI_FN(nativeSendInvite)(JNIEnv* e, jobject, jlong userId, jstring message, jlong requestId) {
    if (!gClient || userId <= 0) { call("onActivityResult", "(JZ)V", requestId, static_cast<jboolean>(false)); return; }
    const auto epoch = gAuthEpoch;
    gClient->SendActivityInvite(static_cast<uint64_t>(userId), str(e, message), [epoch, requestId](auto result) {
        call("onActivityResult", "(JZ)V", requestId, static_cast<jboolean>(epoch == gAuthEpoch && result.Successful()));
    });
}

JNI_FN(nativeRequestJoin)(JNIEnv*, jobject, jlong userId, jlong requestId) {
    if (!gClient || userId <= 0) { call("onActivityResult", "(JZ)V", requestId, static_cast<jboolean>(false)); return; }
    const auto epoch = gAuthEpoch;
    gClient->SendActivityJoinRequest(static_cast<uint64_t>(userId), [epoch, requestId](auto result) {
        call("onActivityResult", "(JZ)V", requestId, static_cast<jboolean>(epoch == gAuthEpoch && result.Successful()));
    });
}

JNI_FN(nativeDismiss)(JNIEnv*, jobject, jlong inviteId) { gInvites.erase(inviteId); }

JNI_FN(nativeLookUp)(JNIEnv* e, jobject, jlongArray userIds) {
    if (!gClient || !userIds) return;
    jsize count = e->GetArrayLength(userIds);
    std::vector<jlong> ids(static_cast<size_t>(count));
    e->GetLongArrayRegion(userIds, 0, count, ids.data());
    for (jlong id : ids) {
        auto user = gClient->GetUser(static_cast<uint64_t>(id));
        if (!user) continue;  // Not known to this client yet, e.g. before the lobby is joined.
        jstring avatar = jstr(e, avatarOf(*user));
        call("onAvatar", "(JLjava/lang/String;)V", id, avatar);
        if (avatar) e->DeleteLocalRef(avatar);
    }
}

JNI_FN(nativeAccept)(JNIEnv*, jobject, jlong inviteId) {
    auto it = gInvites.find(inviteId);
    if (!gClient || it == gInvites.end()) return;
    discordpp::ActivityInvite invite = it->second;
    gInvites.erase(it);
    if (invite.Type() == discordpp::ActivityActionTypes::JoinRequest) {
        // A friend asked to join our room: Discord sends them our join secret.
        gClient->SendActivityJoinRequestReply(invite, [](auto&&...) {});
    } else {
        gClient->AcceptActivityInvite(invite, [](discordpp::ClientResult result, std::string secret) {
            if (result.Successful()) publishSecret(secret);
        });
    }
}
