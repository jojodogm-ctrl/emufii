#include <jni.h>
#include <zstd.h>

extern "C" JNIEXPORT jboolean JNICALL
Java_eu_emufii_app_library_ZstdDecoder_decompressNative(JNIEnv* env, jobject, jbyteArray encoded,
                                                        jbyteArray decoded) {
  const size_t encoded_size = env->GetArrayLength(encoded);
  const size_t decoded_size = env->GetArrayLength(decoded);
  jbyte* src = env->GetByteArrayElements(encoded, nullptr);
  if (!src) return JNI_FALSE;
  jbyte* dst = env->GetByteArrayElements(decoded, nullptr);
  if (!dst) {
    env->ReleaseByteArrayElements(encoded, src, JNI_ABORT);
    return JNI_FALSE;
  }
  const bool ok = ZSTD_decompress(dst, decoded_size, src, encoded_size) == decoded_size;
  env->ReleaseByteArrayElements(decoded, dst, ok ? 0 : JNI_ABORT);
  env->ReleaseByteArrayElements(encoded, src, JNI_ABORT);
  return ok;
}
