#include <jni.h>

#include <memory>
#include <string>

#include "gamemusic/gamemusic.h"

namespace {

struct Album {
  std::unique_ptr<gamemusic::Container> container;
  std::vector<gamemusic::Track> tracks;
};

struct Voice {
  std::shared_ptr<Album> album;
  std::unique_ptr<gamemusic::Player> player;
};

std::shared_ptr<Album>* album(jlong handle) { return reinterpret_cast<std::shared_ptr<Album>*>(handle); }
Voice* voice(jlong handle) { return reinterpret_cast<Voice*>(handle); }

int wiiKeyOffset(JNIEnv* env, jbyteArray material, bool retain) {
  const auto size = env->GetArrayLength(material);
  if (size < 16 || size > 1024) return -1;
  uint8_t bytes[1024];
  env->GetByteArrayRegion(material, 0, size, reinterpret_cast<jbyte*>(bytes));
  int at = -1;
  if (!env->ExceptionCheck()) {
    at = retain ? gamemusic::setWiiKeys(bytes, size) : gamemusic::validatedWiiKeyOffset(bytes, size);
  }
  volatile uint8_t* clear = bytes;
  for (int i = 0; i < size; ++i) clear[i] = 0;
  return at;
}

} // namespace

extern "C" {

// Takes the descriptor: it is closed with the album, or at once when the image is not one Emufii reads.
// Playing needs no scan: a voice opens its track by file name and subsong.
JNIEXPORT jlong JNICALL Java_eu_emufii_app_music_MusicNative_open(JNIEnv*, jclass, jint fd, jboolean scan) {
  auto container = gamemusic::openContainer(gamemusic::openDescriptor(fd));
  if (!container) return 0;
  auto opened = std::make_shared<Album>();
  opened->container = std::move(container);
  if (scan) opened->tracks = gamemusic::scanAlbum(*opened->container);
  return reinterpret_cast<jlong>(new std::shared_ptr<Album>(std::move(opened)));
}

JNIEXPORT void JNICALL Java_eu_emufii_app_music_MusicNative_close(JNIEnv*, jclass, jlong handle) { delete album(handle); }

JNIEXPORT jstring JNICALL Java_eu_emufii_app_music_MusicNative_format(JNIEnv* env, jclass, jlong handle) {
  return env->NewStringUTF((*album(handle))->container->format());
}

JNIEXPORT jint JNICALL Java_eu_emufii_app_music_MusicNative_setWiiKeys(JNIEnv* env, jclass, jbyteArray material) {
  return wiiKeyOffset(env, material, true);
}

JNIEXPORT jint JNICALL Java_eu_emufii_app_music_MusicNative_validatedWiiKeyOffset(JNIEnv* env, jclass, jbyteArray material) {
  return wiiKeyOffset(env, material, false);
}

// One line per track: file, subsong, title, sample rate, samples, loop start, loop end, gain; fields split by U+001F.
JNIEXPORT jstring JNICALL Java_eu_emufii_app_music_MusicNative_tracks(JNIEnv* env, jclass, jlong handle) {
  std::string out;
  for (const auto& t : (*album(handle))->tracks) {
    out += t.file + '\x1f' + std::to_string(t.subsong) + '\x1f' + t.title + '\x1f' + std::to_string(t.sampleRate) + '\x1f' +
           std::to_string(t.samples) + '\x1f' + std::to_string(t.loops ? t.loopStart : -1) + '\x1f' +
           std::to_string(t.loops ? t.loopEnd : -1) + '\x1f' + std::to_string(t.gain) + '\n';
  }
  return env->NewStringUTF(out.c_str());
}

JNIEXPORT jlong JNICALL Java_eu_emufii_app_music_MusicNative_play(JNIEnv* env, jclass, jlong handle, jstring file,
                                                                  jint subsong, jboolean forever) {
  const char* chars = env->GetStringUTFChars(file, nullptr);
  if (!chars) return 0;
  gamemusic::Track track;
  track.file = chars;
  track.subsong = subsong;
  env->ReleaseStringUTFChars(file, chars);
  auto* opened = new Voice{*album(handle), nullptr};
  opened->player = std::make_unique<gamemusic::Player>(*opened->album->container, track, forever);
  if (!opened->player->ok()) {
    delete opened;
    return 0;
  }
  return reinterpret_cast<jlong>(opened);
}

JNIEXPORT jint JNICALL Java_eu_emufii_app_music_MusicNative_rate(JNIEnv*, jclass, jlong handle) {
  return voice(handle)->player->sampleRate();
}

JNIEXPORT jint JNICALL Java_eu_emufii_app_music_MusicNative_render(JNIEnv* env, jclass, jlong handle, jshortArray stereo,
                                                                   jint frames) {
  if (env->GetArrayLength(stereo) < frames * 2) return -1;
  jshort* out = env->GetShortArrayElements(stereo, nullptr);
  if (!out) return -1;
  const int produced = voice(handle)->player->render(reinterpret_cast<int16_t*>(out), frames);
  env->ReleaseShortArrayElements(stereo, out, 0);
  return produced;
}

JNIEXPORT jlong JNICALL Java_eu_emufii_app_music_MusicNative_position(JNIEnv*, jclass, jlong handle) {
  return voice(handle)->player->position();
}

JNIEXPORT void JNICALL Java_eu_emufii_app_music_MusicNative_seek(JNIEnv*, jclass, jlong handle, jlong sample) {
  voice(handle)->player->seek(sample);
}

JNIEXPORT void JNICALL Java_eu_emufii_app_music_MusicNative_stop(JNIEnv*, jclass, jlong handle) { delete voice(handle); }

} // extern "C"
