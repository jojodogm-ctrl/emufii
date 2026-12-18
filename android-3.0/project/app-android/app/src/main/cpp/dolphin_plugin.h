#pragma once
#include <dlfcn.h>
#include <string>
#include <vector>
#include "lockstep/core.h"
#include "api.h"

class DolphinPlugin final : public lockstep::Core {
 public:
  DolphinPlugin(const std::string& game, const std::string& user, const std::string& sys,
                bool wii, int seats, void* window) : seats_(seats), input_size_(wii ? 44 : 8) {
    lib_ = dlopen("libemufii_dolphin.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib_) { error_ = dlerror(); return; }
    auto entry = reinterpret_cast<const EmufiiDolphinApi* (*)()>(dlsym(lib_, "emufii_dolphin_api"));
    if (!entry || !(api_ = entry()) || api_->abi != EMUFII_DOLPHIN_ABI) {
      error_ = "incompatible Dolphin module";
      return;
    }
    char error[1024] = {};
    handle_ = api_->open(game.c_str(), user.c_str(), sys.c_str(), wii, seats, window, error, sizeof error);
    if (!handle_) error_ = error;
    pointer_ = reinterpret_cast<int (*)(void*, int, float, float, uint8_t*)>(
        dlsym(lib_, "emufii_dolphin_pointer"));
    mix_ = reinterpret_cast<size_t (*)(void*, int16_t*, size_t)>(
        dlsym(lib_, "emufii_dolphin_mix"));
#ifndef EMUFII_NO_COMPANION
    companion_ = reinterpret_cast<int (*)(void*, float*, size_t)>(
        dlsym(lib_, "emufii_dolphin_companion"));
    companion_world_ = reinterpret_cast<size_t (*)(void*, uint8_t*, size_t, uint64_t)>(
        dlsym(lib_, "emufii_dolphin_companion_world"));
    companion_galaxy_ = reinterpret_cast<size_t (*)(void*, uint8_t*, size_t)>(
        dlsym(lib_, "emufii_dolphin_companion_galaxy"));
    companion_galaxy_assets_ = reinterpret_cast<void (*)(void*, const char*)>(
        dlsym(lib_, "emufii_dolphin_companion_galaxy_assets"));
    gpu_original_request_ = reinterpret_cast<int (*)(void*, uint64_t, uint32_t, uint32_t)>(
        dlsym(lib_, "emufii_dolphin_gpu_original_boundary_request"));
    gpu_candidate_copy_ = reinterpret_cast<size_t (*)(void*, uint8_t*, size_t, uint64_t)>(
        dlsym(lib_, "emufii_dolphin_gpu_candidate_copy"));
    gpu_capture_off_ = reinterpret_cast<void (*)(void*)>(dlsym(lib_, "emufii_dolphin_gpu_capture_off"));
    galaxy_test_status_ = reinterpret_cast<int (*)(void*, uint32_t*, size_t)>(
        dlsym(lib_, "emufii_dolphin_test_galaxy_placement_status"));
#endif
    samples_.resize(4096 * 2);
  }
  ~DolphinPlugin() override {
    if (handle_) api_->close(handle_);
    if (lib_) dlclose(lib_);
  }
  bool ok() const { return handle_ != nullptr; }
  const std::string& error() const { return error_; }
  std::string version() const { return api_->version; }
  double fps() const { return api_->fps(handle_); }
  bool hasClockedAudio() const { return mix_ != nullptr; }
  bool runAudioFields(EmufiiDolphinAudioField consume, void* context) {
    auto run = reinterpret_cast<int (*)(void*, EmufiiDolphinAudioField, void*)>(dlsym(lib_, "emufii_dolphin_audio_fields"));
    return run && run(handle_, consume, context);
  }
#ifndef EMUFII_NO_COMPANION
  bool companion(float* output, size_t words) { return companion_ && companion_(handle_, output, words); }
  size_t companionWorld(uint8_t* output, size_t capacity, uint64_t knownMesh) {
    return companion_world_ ? companion_world_(handle_, output, capacity, knownMesh) : 0;
  }
  size_t companionGalaxy(uint8_t* output, size_t capacity) {
    return companion_galaxy_ ? companion_galaxy_(handle_, output, capacity) : 0;
  }
  void companionGalaxyAssets(const std::string& root) {
    if (companion_galaxy_assets_) companion_galaxy_assets_(handle_, root.c_str());
  }
  bool requestOriginalCapture(uint64_t token, uint32_t profile, uint32_t ttlXfb) {
    return gpu_original_request_ && gpu_candidate_copy_ && gpu_capture_off_ &&
        gpu_original_request_(handle_, token, profile, ttlXfb) == 1;
  }
  size_t copyGpuCandidate(uint8_t* output, size_t capacity, uint64_t knownSequence) {
    return gpu_candidate_copy_ ? gpu_candidate_copy_(handle_, output, capacity, knownSequence) : 0;
  }
  void gpuCaptureOff() { if (gpu_capture_off_) gpu_capture_off_(handle_); }
  bool galaxyTestStatus(uint32_t* output, size_t words) {
    return galaxy_test_status_ && words == 16 && galaxy_test_status_(handle_, output, words) == 1;
  }
#endif
  size_t mix(int16_t* out, size_t frames) { return mix_ ? mix_(handle_, out, frames) : 0; }
  void surface(void* window) { api_->surface(handle_, window); }
  void viewport(int* rectangle) { api_->viewport(handle_, rectangle); }
  void pointer(int seat, float u, float v, uint8_t* record) {
    if (input_size_ == 44 && pointer_) pointer_(handle_, seat, u, v, record);
  }
  int seats() override { return seats_; }
  size_t inputSize() override { return input_size_; }
  void setInput(int seat, const uint8_t* in) override { api_->input(handle_, seat, in); }
  void runFrame() override { runFrame(true); }
  void runFrame(bool captureHash) override { api_->frame(handle_, captureHash); }
  size_t stateSize() override { return size_ = api_->state_size(handle_); }
  bool save(uint8_t* out) override { return api_->save(handle_, out, size_) != 0; }
  bool load(const uint8_t* in) override { return api_->load(handle_, in, size_) != 0; }
  bool loadSized(const uint8_t* in, size_t size) override {
    if (!api_->load(handle_, in, size)) return false;
    size_ = size;
    return true;
  }
  uint64_t hash() override { return api_->hash(handle_); }
  const uint8_t* video(int& w, int& h, int& pitch, int& fmt) override {
    w = h = pitch = fmt = 0;
    return nullptr;
  }
  size_t audio(const int16_t*& out) override {
    size_t n = api_->audio(handle_, samples_.data(), samples_.size() / 2);
    out = samples_.data();
    return n;
  }
 private:
  void* lib_ = nullptr;
  const EmufiiDolphinApi* api_ = nullptr;
  void* handle_ = nullptr;
  int (*pointer_)(void*, int, float, float, uint8_t*) = nullptr;
  size_t (*mix_)(void*, int16_t*, size_t) = nullptr;
#ifndef EMUFII_NO_COMPANION
  int (*companion_)(void*, float*, size_t) = nullptr;
  size_t (*companion_world_)(void*, uint8_t*, size_t, uint64_t) = nullptr;
  size_t (*companion_galaxy_)(void*, uint8_t*, size_t) = nullptr;
  void (*companion_galaxy_assets_)(void*, const char*) = nullptr;
  int (*gpu_original_request_)(void*, uint64_t, uint32_t, uint32_t) = nullptr;
  size_t (*gpu_candidate_copy_)(void*, uint8_t*, size_t, uint64_t) = nullptr;
  void (*gpu_capture_off_)(void*) = nullptr;
  int (*galaxy_test_status_)(void*, uint32_t*, size_t) = nullptr;
#endif
  int seats_;
  size_t input_size_, size_ = 0;
  std::string error_;
  std::vector<int16_t> samples_;
};
