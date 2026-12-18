// SPDX-License-Identifier: GPL-3.0-or-later
#include "DiscIO/Filesystem.h"
#include "DiscIO/Volume.h"
#ifdef EMUFII_PLAYER_KEYS
#include "Core/IOS/PlayerWiiKey.h"
#endif

#include <jni.h>
#include <string>
#include <vector>

extern "C" JNIEXPORT jbyteArray JNICALL
Java_eu_emufii_app_artwork_RomJingle_readWiiBanner(JNIEnv* env, jobject, jint fd, jbyteArray retail) {
  try {
#ifdef EMUFII_PLAYER_KEYS
    IOS::HLE::PlayerWii::Key key;
    if (!retail || env->GetArrayLength(retail) != static_cast<jsize>(key.bytes.size())) return nullptr;
    env->GetByteArrayRegion(retail, 0, key.bytes.size(), reinterpret_cast<jbyte*>(key.bytes.data()));
    IOS::HLE::PlayerWii::Session session;
    if (env->ExceptionCheck() || !session.Open(key.bytes.data(), key.bytes.size(), true, 1)) return nullptr;
    key.Clear();
#endif
    const auto disc = DiscIO::CreateVolume("/proc/self/fd/" + std::to_string(fd));
    if (!disc) return nullptr;
    const auto partition = disc->GetGamePartition();
    const auto* filesystem = disc->GetFileSystem(partition);
    if (!filesystem) return nullptr;
    const auto file = filesystem->FindFileInfo("opening.bnr");
    if (!file || file->IsDirectory() || !file->GetSize() || file->GetSize() > 8 * 1024 * 1024) return nullptr;
    std::vector<u8> banner(file->GetSize());
    if (!disc->Read(file->GetOffset(), banner.size(), banner.data(), partition)) return nullptr;
    const auto size = static_cast<jsize>(banner.size());
    auto result = env->NewByteArray(size);
    if (result) env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte*>(banner.data()));
    return result;
  } catch (...) {
    return nullptr;
  }
}
