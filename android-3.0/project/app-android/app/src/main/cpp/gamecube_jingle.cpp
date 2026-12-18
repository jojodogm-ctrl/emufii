#include <jni.h>

#if EMUFII_DOLPHIN
#include <string>
#include "dolphin_plugin.h"
#include "retro_jingle.h"

namespace {
std::string path(JNIEnv* env, jstring value) {
  const char* utf = env->GetStringUTFChars(value, nullptr);
  if (!utf) return {};
  std::string result(utf);
  env->ReleaseStringUTFChars(value, utf);
  return result;
}
}
#endif

extern "C" JNIEXPORT jbyteArray JNICALL Java_eu_emufii_app_artwork_GameCubeJingle_captureNative(
    JNIEnv* env, jobject, jstring gamePath, jstring userPath, jstring sysPath) {
#if EMUFII_DOLPHIN
  const auto game = path(env, gamePath);
  if (game.empty()) return nullptr;
  const auto user = path(env, userPath);
  if (user.empty()) return nullptr;
  const auto sys = path(env, sysPath);
  if (sys.empty()) return nullptr;
  DolphinPlugin core(game, user, sys, false, 1, nullptr);
  if (!core.ok()) return nullptr;
  // PullAudio's mixer is stereo 48 kHz. The GameCube pad record uses bit 12 for START.
  const double fps = core.fps();
  JingleFrames capture(fps, 48000, 1u << 12, core.inputSize());
  const bool handled = core.runAudioFields([](void* context, const int16_t* pcm, size_t frames, uint8_t* pad) -> int {
    return static_cast<JingleFrames*>(context)->next(pcm, frames, pad);
  }, &capture);
  const auto wav = handled ? capture.wav() : captureRetroJingle(core, fps, 48000, 1u << 12);
  if (wav.empty()) return nullptr;
  auto out = env->NewByteArray(static_cast<jsize>(wav.size()));
  if (out) env->SetByteArrayRegion(out, 0, static_cast<jsize>(wav.size()),
                                    reinterpret_cast<const jbyte*>(wav.data()));
  return out;
#else
  return nullptr;
#endif
}
