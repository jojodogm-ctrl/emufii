#include <dlfcn.h>
#include <jni.h>
#include <memory>
#include <string>

#include "cores/link/link.h"
#include "lockstep/libretro_core.h"

namespace {
struct Host {
  lockstep::GameLinkLease lease;
  void* library = nullptr;
  decltype(&linkClose) close = nullptr;
  decltype(&linkRun) step = nullptr;
  decltype(&linkRam) ram = nullptr;
  bool advance = false;
  LinkFrame seats[2]{};
  uint16_t rgb[160 * 144];

  ~Host() {
    if (close) close();
    if (library) dlclose(library);
  }

  bool copy(JNIEnv* env, const LinkFrame& frame, jbyteArray result) {
    const void* pixels = frame.pixels;
    if (!pixels || frame.count > LINK_SAMPLES) return false;
    int size = advance ? 240 * 160 * 2 : 160 * 144 * 2;
    if (!result || env->GetArrayLength(result) < size + int(frame.count * 4)) return false;
    if (!advance) {
      auto* src = static_cast<const uint32_t*>(pixels);
      for (int i = 0; i < 160 * 144; ++i) {
        uint32_t p = src[i];
        rgb[i] = ((p >> 8) & 0xf800) | ((p >> 5) & 0x07e0) | ((p >> 3) & 0x001f);
      }
      pixels = rgb;
    }
    env->SetByteArrayRegion(result, 0, size, static_cast<const jbyte*>(pixels));
    env->SetByteArrayRegion(result, size, frame.count * 4, reinterpret_cast<const jbyte*>(frame.samples));
    return !env->ExceptionCheck();
  }
};

struct Image {
  JNIEnv* env;
  jbyteArray array;
  jsize size;
  jbyte* bytes;

  Image(JNIEnv* env, jbyteArray data) : env(env), array(data),
      size(data && !env->ExceptionCheck() ? env->GetArrayLength(data) : 0),
      bytes(size ? env->GetByteArrayElements(data, nullptr) : nullptr) {}

  ~Image() {
    if (bytes) env->ReleaseByteArrayElements(array, bytes, JNI_ABORT);
  }

  const uint8_t* data() const { return reinterpret_cast<const uint8_t*>(bytes); }
};
}

extern "C" JNIEXPORT jlong JNICALL Java_eu_emufii_app_retro_LinkMachine_open(
    JNIEnv* env, jclass, jstring directory, jboolean advance, jboolean wireless, jbyteArray first,
    jbyteArray second, jbyteArray battery1, jbyteArray battery2, jbyteArray firmware) {
  auto host = std::make_unique<Host>();
  if (!directory || !first || !host->lease.acquire()) return 0;
  if (firmware && (!advance || wireless || second || battery1 || battery2 || env->GetArrayLength(firmware) != 16384)) return 0;
  if (!firmware && (!second || !battery1 || !battery2)) return 0;
  const char* dir = env->GetStringUTFChars(directory, nullptr);
  if (!dir) return 0;
  std::string path = std::string(dir) + (advance ? "/libemufii_gba_link.so" : "/libemufii_gb_link.so");
  env->ReleaseStringUTFChars(directory, dir);
  host->library = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
  if (!host->library) return 0;
  auto open = reinterpret_cast<decltype(&linkOpen)>(dlsym(host->library, "linkOpen"));
  auto close = reinterpret_cast<decltype(&linkClose)>(dlsym(host->library, "linkClose"));
  host->step = reinterpret_cast<decltype(&linkRun)>(dlsym(host->library, "linkRun"));
  host->ram = reinterpret_cast<decltype(&linkRam)>(dlsym(host->library, "linkRam"));
  if (!open || !close || !host->step || !host->ram) return 0;
  host->advance = advance;
  const bool same = second && env->IsSameObject(first, second);
  Image one(env, first), two(env, same ? nullptr : second);
  Image p1(env, battery1), p2(env, battery2), bios(env, firmware);
  if (env->ExceptionCheck() || !one.data() || (firmware && !bios.data()) ||
      (!firmware && ((!same && !two.data()) || !p1.data() || !p2.data()))) return 0;
  LinkCart carts[] = {
    {one.data(), size_t(one.size), p1.data(), size_t(p1.size)},
    {two.data(), size_t(two.size), p2.data(), size_t(p2.size)}
  };
  if (same) {
    carts[1].rom = one.data();
    carts[1].size = one.size;
  }
  host->close = close;
  if (!open(carts, firmware ? LINK_SINGLE_PAK : wireless ? LINK_WIRELESS : LINK_CABLE, bios.data())) return 0;
  return reinterpret_cast<jlong>(host.release());
}

extern "C" JNIEXPORT jint JNICALL Java_eu_emufii_app_retro_LinkMachine_step(
    JNIEnv* env, jclass, jlong handle, jint p1, jint p2, jbyteArray first, jbyteArray second) {
  auto* host = reinterpret_cast<Host*>(handle);
  const uint16_t inputs[] = {uint16_t(p1), uint16_t(p2)};
  LinkFrame* frames = host->seats;
  frames[0].count = frames[1].count = 0;
  if (!host->step(inputs, frames, frames + 1)) return -1;
  if (!host->copy(env, frames[0], first) || !host->copy(env, frames[1], second)) return -1;
  return (frames[0].count << 16) | frames[1].count;
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_eu_emufii_app_retro_LinkMachine_battery(
    JNIEnv* env, jclass, jlong handle, jint seat) {
  if (seat < 0 || seat > 1) return nullptr;
  size_t size = 0;
  auto* data = reinterpret_cast<Host*>(handle)->ram(seat, &size);
  if (!data || size == 0 || size > 131072) return nullptr;
  jbyteArray result = env->NewByteArray(size);
  if (result) env->SetByteArrayRegion(result, 0, size, static_cast<const jbyte*>(data));
  return result;
}

extern "C" JNIEXPORT void JNICALL Java_eu_emufii_app_retro_LinkMachine_close(JNIEnv*, jclass, jlong handle) {
  delete reinterpret_cast<Host*>(handle);
}
