// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <jni.h>

#include <cstdio>
#include <exception>
#include <string>

namespace emufii::companion_prepare {
using Cancel = bool (*)(void*);
using PrepareV1 = int (*)(const char*, const char*, char*, size_t);
using PrepareV2 = int (*)(const char*, const char*, char*, size_t, Cancel,
                          void*);
class JavaCancellation final {
 public:
  JavaCancellation(JNIEnv* env, jobject supplier)
      : env_(env), supplier_(supplier) {
    if (!supplier_ || env_->ExceptionCheck()) return;
    auto type = env_->GetObjectClass(supplier_);
    if (type && !env_->ExceptionCheck())
      method_ = env_->GetMethodID(type, "getAsBoolean", "()Z");
    if (type)
      env_->DeleteLocalRef(type);  // permitted even with a pending exception
  }
  bool poll() noexcept {
    if (stopped_) return true;
    if (env_->ExceptionCheck()) return stopped_ = true;
    if (!supplier_) return false;
    if (!method_) return stopped_ = true;
    const bool result = env_->CallBooleanMethod(supplier_, method_) == JNI_TRUE;
    // Never CallBooleanMethod (or any other disallowed JNI function) with the
    // exception from the supplier still pending. Return to Java unchanged.
    return stopped_ = env_->ExceptionCheck() || result;
  }
  static bool callback(void* context) noexcept {
    return static_cast<JavaCancellation*>(context)->poll();
  }

 private:
  JNIEnv* env_;
  jobject supplier_;
  jmethodID method_ = nullptr;
  bool stopped_ = false;
};
class UtfString final {
 public:
  UtfString(JNIEnv* env, jstring value) : env_(env), value_(value) {
    if (value_ && !env_->ExceptionCheck())
      data_ = env_->GetStringUTFChars(value_, nullptr);
  }
  ~UtfString() {
    if (data_) env_->ReleaseStringUTFChars(value_, data_);
  }
  const char* get() const { return data_ ? data_ : ""; }

 private:
  JNIEnv* env_;
  jstring value_;
  const char* data_ = nullptr;
};
inline jint prepare(JNIEnv* env, jstring game, jstring destination,
                    jobjectArray errors, jobject supplier, PrepareV1 oldPrepare,
                    PrepareV2 newPrepare) {
  if (env->ExceptionCheck()) return -1;
  JavaCancellation cancelled(env, supplier);
  char error[1024] = {};
  int result = -1;
  try {
    if (cancelled.poll())
      std::snprintf(error, sizeof(error), "Companion preparation cancelled");
    else {
      UtfString source(env, game);
      if (env->ExceptionCheck()) return -1;
      UtfString output(env, destination);
      if (env->ExceptionCheck()) return -1;
      if (newPrepare)
        result = newPrepare(source.get(), output.get(), error, sizeof(error),
                            JavaCancellation::callback, &cancelled);
      else if (oldPrepare)
        result = oldPrepare(source.get(), output.get(), error, sizeof(error));
      if (cancelled.poll()) {
        result = -1;
        if (!error[0])
          std::snprintf(error, sizeof(error),
                        "Companion preparation cancelled");
      }
    }
  } catch (const std::exception& failure) {
    std::snprintf(error, sizeof(error), "%s", failure.what());
  }
  if (env->ExceptionCheck()) return -1;
  if (error[0] && errors) {
    const auto count = env->GetArrayLength(errors);
    if (env->ExceptionCheck()) return -1;
    if (count) {
      auto text = env->NewStringUTF(error);
      if (text && !env->ExceptionCheck())
        env->SetObjectArrayElement(errors, 0, text);
      if (text) env->DeleteLocalRef(text);
    }
  }
  return env->ExceptionCheck() ? -1 : result;
}
}  // namespace emufii::companion_prepare
