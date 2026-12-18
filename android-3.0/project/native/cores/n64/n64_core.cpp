#include "n64_core.h"

#ifdef _WIN32
#include <windows.h>
#else
#include <dlfcn.h>
#endif

#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <mutex>
#include <sstream>

#include "libretro.h"
#include "libretro_vulkan.h"

namespace {

N64Core* g_core = nullptr;

#ifdef _WIN32
void* openModule(const std::string& path) {
  return LoadLibraryExW(std::filesystem::u8path(path).c_str(), nullptr, LOAD_LIBRARY_SEARCH_SYSTEM32);
}
FARPROC moduleSymbol(void* module, const char* name) {
  return GetProcAddress(static_cast<HMODULE>(module), name);
}
std::string moduleError() { return "LoadLibraryExW error " + std::to_string(GetLastError()); }
#else
void* openModule(const std::string& path) { return dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL); }
void* moduleSymbol(void* module, const char* name) { return dlsym(module, name); }
std::string moduleError() { return std::string("dlopen: ") + dlerror(); }
#endif

void logPrintf(enum retro_log_level level, const char* fmt, ...) {
  if (level < RETRO_LOG_WARN && !std::getenv("N64_CORE_DEBUG")) return;
  va_list ap;
  va_start(ap, fmt);
  vfprintf(stderr, fmt, ap);
  va_end(ap);
}

bool envTrampoline(unsigned cmd, void* data) { return g_core && g_core->onEnvironment(cmd, data); }
void videoTrampoline(const void* data, unsigned w, unsigned h, size_t pitch) {
  if (g_core) g_core->onVideo(data, w, h, pitch);
}
void audioSampleTrampoline(int16_t l, int16_t r) {
  int16_t s[2] = {l, r};
  if (g_core) g_core->onAudioBatch(s, 1);
}
size_t audioBatchTrampoline(const int16_t* data, size_t frames) {
  return g_core ? g_core->onAudioBatch(data, frames) : frames;
}
void inputPollTrampoline() {}
int16_t inputStateTrampoline(unsigned port, unsigned device, unsigned index, unsigned id) {
  return g_core ? g_core->onInputState(port, device, index, id) : 0;
}

// alt-map = True puts every N64 button on its own RetroPad id, so the table is one to one.
constexpr unsigned kRetroId[14] = {
    RETRO_DEVICE_ID_JOYPAD_B,      // A
    RETRO_DEVICE_ID_JOYPAD_Y,      // B
    RETRO_DEVICE_ID_JOYPAD_L2,     // Z
    RETRO_DEVICE_ID_JOYPAD_START,  // Start
    RETRO_DEVICE_ID_JOYPAD_UP,    RETRO_DEVICE_ID_JOYPAD_DOWN,
    RETRO_DEVICE_ID_JOYPAD_LEFT,  RETRO_DEVICE_ID_JOYPAD_RIGHT,
    RETRO_DEVICE_ID_JOYPAD_SELECT,  // L
    RETRO_DEVICE_ID_JOYPAD_R2,      // R
    RETRO_DEVICE_ID_JOYPAD_X,       // C-up
    RETRO_DEVICE_ID_JOYPAD_A,       // C-down
    RETRO_DEVICE_ID_JOYPAD_L,       // C-left
    RETRO_DEVICE_ID_JOYPAD_R,       // C-right
};

uint64_t mixWords(uint64_t h, const uint8_t* p, size_t n) {
  size_t words = n / 8;
  for (size_t i = 0; i < words; i++) {
    uint64_t w;
    std::memcpy(&w, p + i * 8, 8);
    h ^= w * 0x9E3779B97F4A7C15ull;
    h = (h << 31) | (h >> 33);
    h *= 0xC2B2AE3D27D4EB4Full;
  }
  for (size_t i = words * 8; i < n; i++) h = (h ^ p[i]) * 0x100000001B3ull;
  return h ^ n;
}

std::string trim(const std::string& s) {
  size_t a = s.find_first_not_of(" \t\r\n");
  size_t b = s.find_last_not_of(" \t\r\n");
  return a == std::string::npos ? std::string() : s.substr(a, b - a + 1);
}

}  // namespace

struct N64Core::Api {
  void (*init)();
  void (*deinit)();
  void (*set_environment)(retro_environment_t);
  void (*set_video_refresh)(retro_video_refresh_t);
  void (*set_audio_sample)(retro_audio_sample_t);
  void (*set_audio_sample_batch)(retro_audio_sample_batch_t);
  void (*set_input_poll)(retro_input_poll_t);
  void (*set_input_state)(retro_input_state_t);
  void (*set_controller_port_device)(unsigned, unsigned);
  bool (*load_game)(const retro_game_info*);
  void (*unload_game)();
  void (*run)();
  void (*get_system_info)(retro_system_info*);
  void (*get_system_av_info)(retro_system_av_info*);
  size_t (*serialize_size)();
  bool (*serialize)(void*, size_t);
  bool (*unserialize)(const void*, size_t);
  void* (*get_memory_data)(unsigned);
  size_t (*get_memory_size)(unsigned);
};

struct N64Core::Vk {
  void* lib = nullptr;
  PFN_vkGetInstanceProcAddr gipa = nullptr;
  PFN_vkGetDeviceProcAddr gdpa = nullptr;
  VkInstance instance = VK_NULL_HANDLE;
  VkPhysicalDevice gpu = VK_NULL_HANDLE;
  VkDevice device = VK_NULL_HANDLE;
  VkQueue queue = VK_NULL_HANDLE;
  uint32_t family = 0;
  std::mutex queueLock;
  retro_hw_render_callback hw = {};
  bool hwRequested = false;
  const retro_hw_render_context_negotiation_interface_vulkan* negotiation = nullptr;
  retro_hw_render_interface_vulkan iface = {};
  retro_vulkan_image image = {};
  bool hasImage = false;

  VkCommandPool pool = VK_NULL_HANDLE;
  VkCommandBuffer cmd = VK_NULL_HANDLE;
  VkBuffer buffer = VK_NULL_HANDLE;
  VkDeviceMemory memory = VK_NULL_HANDLE;
  VkDeviceSize bufferSize = 0;
  void* mapped = nullptr;

#define VKFN(name) PFN_##name name = nullptr
  VKFN(vkCreateInstance);
  VKFN(vkDestroyInstance);
  VKFN(vkEnumeratePhysicalDevices);
  VKFN(vkGetPhysicalDeviceProperties);
  VKFN(vkGetPhysicalDeviceMemoryProperties);
  VKFN(vkDestroyDevice);
  VKFN(vkDeviceWaitIdle);
  VKFN(vkCreateCommandPool);
  VKFN(vkDestroyCommandPool);
  VKFN(vkAllocateCommandBuffers);
  VKFN(vkResetCommandBuffer);
  VKFN(vkBeginCommandBuffer);
  VKFN(vkEndCommandBuffer);
  VKFN(vkCmdPipelineBarrier);
  VKFN(vkCmdCopyImageToBuffer);
  VKFN(vkQueueSubmit);
  VKFN(vkQueueWaitIdle);
  VKFN(vkCreateBuffer);
  VKFN(vkDestroyBuffer);
  VKFN(vkGetBufferMemoryRequirements);
  VKFN(vkAllocateMemory);
  VKFN(vkFreeMemory);
  VKFN(vkBindBufferMemory);
  VKFN(vkMapMemory);
#undef VKFN
};

namespace {

N64Core::Vk* vkOf(void* handle) { return static_cast<N64Core::Vk*>(handle); }

void vkSetImage(void* handle, const retro_vulkan_image* image, uint32_t, const VkSemaphore*, uint32_t) {
  auto* vk = vkOf(handle);
  vk->image = *image;
  vk->hasImage = true;
}
uint32_t vkGetSyncIndex(void*) { return 0; }
uint32_t vkGetSyncIndexMask(void*) { return 1; }
void vkSetCommandBuffers(void*, uint32_t, const VkCommandBuffer*) {}
void vkWaitSyncIndex(void*) {}
void vkLockQueue(void* handle) { vkOf(handle)->queueLock.lock(); }
void vkUnlockQueue(void* handle) { vkOf(handle)->queueLock.unlock(); }
void vkSetSignalSemaphore(void*, VkSemaphore) {}

}  // namespace

N64Core::N64Core(const Config& cfg)
    : dataDir_(cfg.dataDir), seats_(cfg.seats), vulkanDevice_(cfg.vulkanDevice),
      vulkanLibrary_(cfg.vulkanLibrary), requiredVulkanDevicePrefix_(cfg.requiredVulkanDevicePrefix) {
  if (g_core) {
    fail("one N64Core per process");
    return;
  }
  if (seats_ < 1 || seats_ > 4) {
    fail("seats must be 1 to 4");
    return;
  }
  g_core = this;
  vk_ = new Vk;

  if (!cfg.optionsPath.empty()) {
    std::ifstream f(std::filesystem::u8path(cfg.optionsPath));
    if (!f) {
      fail("cannot read options file " + cfg.optionsPath);
      return;
    }
    std::string line;
    while (std::getline(f, line)) {
      line = trim(line);
      if (line.empty() || line[0] == '#') continue;
      size_t eq = line.find('=');
      if (eq == std::string::npos) continue;
      std::string value = trim(line.substr(eq + 1));
      if (value.size() >= 2 && value.front() == '"' && value.back() == '"')
        value = value.substr(1, value.size() - 2);
      options_[trim(line.substr(0, eq))] = value;
    }
  }
  for (auto& kv : cfg.overrides) options_[kv.first] = kv.second;

  handle_ = openModule(cfg.corePath);
  if (!handle_) {
    fail(moduleError());
    return;
  }
  api_ = new Api;
#define SYM(field, name)                                                        \
  api_->field = reinterpret_cast<decltype(api_->field)>(moduleSymbol(handle_, name)); \
  if (!api_->field) {                                                           \
    fail(std::string("missing symbol ") + name);                               \
    return;                                                                     \
  }
  SYM(init, "retro_init");
  SYM(deinit, "retro_deinit");
  SYM(set_environment, "retro_set_environment");
  SYM(set_video_refresh, "retro_set_video_refresh");
  SYM(set_audio_sample, "retro_set_audio_sample");
  SYM(set_audio_sample_batch, "retro_set_audio_sample_batch");
  SYM(set_input_poll, "retro_set_input_poll");
  SYM(set_input_state, "retro_set_input_state");
  SYM(set_controller_port_device, "retro_set_controller_port_device");
  SYM(load_game, "retro_load_game");
  SYM(unload_game, "retro_unload_game");
  SYM(run, "retro_run");
  SYM(get_system_info, "retro_get_system_info");
  SYM(get_system_av_info, "retro_get_system_av_info");
  SYM(serialize_size, "retro_serialize_size");
  SYM(serialize, "retro_serialize");
  SYM(unserialize, "retro_unserialize");
  SYM(get_memory_data, "retro_get_memory_data");
  SYM(get_memory_size, "retro_get_memory_size");
#undef SYM

  api_->set_environment(envTrampoline);
  api_->set_video_refresh(videoTrampoline);
  api_->set_audio_sample(audioSampleTrampoline);
  api_->set_audio_sample_batch(audioBatchTrampoline);
  api_->set_input_poll(inputPollTrampoline);
  api_->set_input_state(inputStateTrampoline);

  for (auto& kv : options_)
    if (!defaults_.count(kv.first)) {
      fail("unknown core option " + kv.first);
      return;
    }

  api_->init();
  for (int port = 0; port < 4; port++)
    api_->set_controller_port_device(port, port < seats_ ? RETRO_DEVICE_JOYPAD : RETRO_DEVICE_NONE);

  std::ifstream romFile(std::filesystem::u8path(cfg.romPath), std::ios::binary | std::ios::ate);
  const std::streamoff romBytes = romFile.tellg();
  if (romBytes <= 0 || static_cast<uint64_t>(romBytes) > rom_.max_size()) {
    fail("cannot read ROM " + cfg.romPath);
    return;
  }
  rom_.resize(static_cast<size_t>(romBytes));
  if (!romFile.seekg(0).read(reinterpret_cast<char*>(rom_.data()), romBytes)) {
    fail("incomplete ROM " + cfg.romPath);
    return;
  }
  retro_game_info game = {cfg.romPath.c_str(), rom_.data(), rom_.size(), nullptr};
  if (!api_->load_game(&game)) {
    fail("retro_load_game refused the ROM");
    return;
  }
  // GLideN64 and Angrylion are not licence-compatible with the app (README); only paraLLEl-RDP is driven.
  if (!vk_->hwRequested) {
    fail("core did not ask for Vulkan: mupen64plus-rdp-plugin must be parallel");
    return;
  }
  if (!initVulkan()) {
    vulkanUnavailable_ = true;
    return;
  }
  vk_->hw.context_reset();
  retro_system_info info{};
  api_->get_system_info(&info);
  libraryName_ = info.library_name ? info.library_name : "?";
  libraryVersion_ = info.library_version ? info.library_version : "?";
  retro_system_av_info av{};
  api_->get_system_av_info(&av);
  if (av.timing.fps > 0) fps_ = av.timing.fps;
  if (av.timing.sample_rate > 0) sampleRate_ = av.timing.sample_rate;

  coreStateSize_ = api_->serialize_size();
  stateSize_ = coreStateSize_ + api_->get_memory_size(RETRO_MEMORY_SAVE_RAM) + 8;
  ok_ = true;
}

N64Core::~N64Core() {
  // Before the first retro_run the emulation coroutine does not exist yet; deinit would switch into it.
  if (api_ && ok_ && started_) {
    waitGpu();
    if (vk_->hw.context_destroy) vk_->hw.context_destroy();
    api_->unload_game();
    api_->deinit();
  }
  // Vulkan objects are left alive on purpose: paraLLEl-RDP keeps them in statics that run at exit.
  delete api_;
  // The core's globals do not survive a second retro_init in the same process: no dlclose.
  if (g_core == this) g_core = nullptr;
}

bool N64Core::fail(const std::string& why) {
  error_ = why;
  ok_ = false;
  return false;
}

bool N64Core::initVulkan() {
  Vk& vk = *vk_;
  vk.lib = vulkanLibrary_;
  if (!vk.lib) {
#if defined(_WIN32)
  for (const char* name : {"vulkan-1.dll"})
#elif defined(__APPLE__)
  // iOS: no loader, MoltenVK embedded in the app as a framework is the driver itself.
  for (const char* name : {"@rpath/MoltenVK.framework/MoltenVK", "libMoltenVK.dylib", "libvulkan.1.dylib"})
#else
  for (const char* name : {"libvulkan.so.1", "libvulkan.so"})
#endif
    if ((vk.lib = openModule(name))) break;
  }
  if (!vk.lib) return fail("no Vulkan loader");
  vk.gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(moduleSymbol(vk.lib, "vkGetInstanceProcAddr"));
  if (!vk.gipa) return fail("no vkGetInstanceProcAddr");
  vk.vkCreateInstance = reinterpret_cast<PFN_vkCreateInstance>(vk.gipa(VK_NULL_HANDLE, "vkCreateInstance"));

  VkApplicationInfo app = {VK_STRUCTURE_TYPE_APPLICATION_INFO};
  app.pApplicationName = "emufii-n64";
  app.apiVersion = VK_API_VERSION_1_1;
  const VkApplicationInfo* appInfo = &app;
  if (vk.negotiation && vk.negotiation->get_application_info && vk.negotiation->get_application_info())
    appInfo = vk.negotiation->get_application_info();
  VkInstanceCreateInfo ici = {VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
  ici.pApplicationInfo = appInfo;
  if (vk.vkCreateInstance(&ici, nullptr, &vk.instance) != VK_SUCCESS) return fail("vkCreateInstance");

#define IFN(name) vk.name = reinterpret_cast<PFN_##name>(vk.gipa(vk.instance, #name))
  IFN(vkDestroyInstance);
  IFN(vkEnumeratePhysicalDevices);
  IFN(vkGetPhysicalDeviceProperties);
  IFN(vkGetPhysicalDeviceMemoryProperties);
#undef IFN
  vk.gdpa = reinterpret_cast<PFN_vkGetDeviceProcAddr>(vk.gipa(vk.instance, "vkGetDeviceProcAddr"));

  uint32_t count = 0;
  vk.vkEnumeratePhysicalDevices(vk.instance, &count, nullptr);
  if (!count) return fail("no Vulkan device");
  std::vector<VkPhysicalDevice> gpus(count);
  vk.vkEnumeratePhysicalDevices(vk.instance, &count, gpus.data());
  int pick = vulkanDevice_ < 0 ? 0 : vulkanDevice_;
  if (pick >= int(count)) return fail("Vulkan device index out of range");
  VkPhysicalDeviceProperties props;
  vk.vkGetPhysicalDeviceProperties(gpus[pick], &props);
  deviceName_ = props.deviceName;
  if (!requiredVulkanDevicePrefix_.empty() && deviceName_.find(requiredVulkanDevicePrefix_) != 0)
    return fail("required Vulkan driver did not load: " + deviceName_);

  auto getFeatures = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(vk.gipa(vk.instance, "vkGetPhysicalDeviceFeatures2"));
  if (!getFeatures) return fail("Vulkan 1.1 feature query is unavailable");
  VkPhysicalDevice16BitStorageFeatures storage16 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_16BIT_STORAGE_FEATURES};
  VkPhysicalDevice8BitStorageFeatures storage8 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_8BIT_STORAGE_FEATURES};
  storage8.pNext = &storage16;
  VkPhysicalDeviceFeatures2 available = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2};
  available.pNext = &storage8;
  getFeatures(gpus[pick], &available);
  if (!storage8.storageBuffer8BitAccess || !storage16.storageBuffer16BitAccess)
    return fail("N64 rendering requires Vulkan 8-bit and 16-bit buffer storage");

  if (!vk.negotiation || !vk.negotiation->create_device) return fail("core gave no create_device");
  retro_vulkan_context ctx = {};
  VkPhysicalDeviceFeatures features = {};  // Granite dereferences it unconditionally
  if (!vk.negotiation->create_device(&ctx, vk.instance, gpus[pick], VK_NULL_HANDLE, vk.gipa, nullptr, 0,
                                     nullptr, 0, &features))
    return fail("paraLLEl-RDP could not create its device");
  vk.gpu = ctx.gpu;
  vk.device = ctx.device;
  vk.queue = ctx.queue;
  vk.family = ctx.queue_family_index;

#define DFN(name) vk.name = reinterpret_cast<PFN_##name>(vk.gdpa(vk.device, #name))
  DFN(vkDestroyDevice);
  DFN(vkDeviceWaitIdle);
  DFN(vkCreateCommandPool);
  DFN(vkDestroyCommandPool);
  DFN(vkAllocateCommandBuffers);
  DFN(vkResetCommandBuffer);
  DFN(vkBeginCommandBuffer);
  DFN(vkEndCommandBuffer);
  DFN(vkCmdPipelineBarrier);
  DFN(vkCmdCopyImageToBuffer);
  DFN(vkQueueSubmit);
  DFN(vkQueueWaitIdle);
  DFN(vkCreateBuffer);
  DFN(vkDestroyBuffer);
  DFN(vkGetBufferMemoryRequirements);
  DFN(vkAllocateMemory);
  DFN(vkFreeMemory);
  DFN(vkBindBufferMemory);
  DFN(vkMapMemory);
#undef DFN

  VkCommandPoolCreateInfo pci = {VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
  pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
  pci.queueFamilyIndex = vk.family;
  if (vk.vkCreateCommandPool(vk.device, &pci, nullptr, &vk.pool) != VK_SUCCESS) return fail("command pool");
  VkCommandBufferAllocateInfo cai = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
  cai.commandPool = vk.pool;
  cai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
  cai.commandBufferCount = 1;
  if (vk.vkAllocateCommandBuffers(vk.device, &cai, &vk.cmd) != VK_SUCCESS) return fail("command buffer");

  vk.iface.interface_type = RETRO_HW_RENDER_INTERFACE_VULKAN;
  vk.iface.interface_version = RETRO_HW_RENDER_INTERFACE_VULKAN_VERSION;
  vk.iface.handle = &vk;
  vk.iface.instance = vk.instance;
  vk.iface.gpu = vk.gpu;
  vk.iface.device = vk.device;
  vk.iface.get_device_proc_addr = vk.gdpa;
  vk.iface.get_instance_proc_addr = vk.gipa;
  vk.iface.queue = vk.queue;
  vk.iface.queue_index = vk.family;
  vk.iface.set_image = vkSetImage;
  vk.iface.get_sync_index = vkGetSyncIndex;
  vk.iface.get_sync_index_mask = vkGetSyncIndexMask;
  vk.iface.set_command_buffers = vkSetCommandBuffers;
  vk.iface.wait_sync_index = vkWaitSyncIndex;
  vk.iface.lock_queue = vkLockQueue;
  vk.iface.unlock_queue = vkUnlockQueue;
  vk.iface.set_signal_semaphore = vkSetSignalSemaphore;
  return true;
}

// paraLLEl-RDP writes RDRAM from the GPU; with VK_EXT_external_memory_host those writes land
// straight in the core's RDRAM, so anything that reads it must wait for the queue first.
void N64Core::waitGpu() {
  if (!vk_ || !vk_->device) return;
  std::lock_guard<std::mutex> lock(vk_->queueLock);
  vk_->vkDeviceWaitIdle(vk_->device);
}

void N64Core::setInput(int seat, const uint8_t* in) {
  // Seats are 1..seats_, as LockstepSession and LibretroCore count them.
  if (seat < 1 || seat > seats_) return;
  seat -= 1;
  buttons_[seat] = uint16_t(in[0] | (in[1] << 8)) & n64_input::MASK;
  int x = int8_t(in[2]), y = int8_t(in[3]);
  if (x < -127) x = -127;
  if (y < -127) y = -127;
  stickX_[seat] = int16_t(x * 256);
  stickY_[seat] = int16_t(-y * 256);  // libretro Y grows downward; the patch negates it back
}

void N64Core::runFrame() {
  started_ = true;
  hashValid_ = false;
  audio_.clear();
  api_->run();
}

// The core only saves at an interrupt it deems safe: when the VI landed inside an MTC0 it
// runs on to a later one, so the saved machine sits a few thousand cycles past the frame
// boundary. The run is unchanged, but RDRAM read right after save() is not the frame's;
// the boundary hash is therefore taken first and carried in the last 8 bytes of the state.
// SAVE_RAM (Controller Paks, EEPROM, SRAM, FlashRAM) is not in the core's state but the
// game reads it: a cold joiner without it diverges as soon as a pad is probed.
bool N64Core::save(uint8_t* out) {
  uint64_t boundary = hash();
  if (!api_->serialize(out, coreStateSize_)) return false;
  if (!readSaveRam(out + coreStateSize_)) return false;
  std::memcpy(out + stateSize_ - 8, &boundary, 8);
  return true;
}

bool N64Core::load(const uint8_t* in) {
  waitGpu();
  if (!api_->unserialize(in, coreStateSize_)) return false;
  std::memcpy(api_->get_memory_data(RETRO_MEMORY_SAVE_RAM), in + coreStateSize_, saveRamSize());
  std::memcpy(&hash_, in + stateSize_ - 8, 8);
  hashValid_ = true;
  frameValid_ = false;
  return true;
}

const uint8_t* N64Core::rdram(size_t& size) {
  waitGpu();
  size = api_->get_memory_size(RETRO_MEMORY_SYSTEM_RAM);
  return static_cast<const uint8_t*>(api_->get_memory_data(RETRO_MEMORY_SYSTEM_RAM));
}

uint64_t N64Core::hash() {
  if (hashValid_) return hash_;
  uint64_t h = 0xcbf29ce484222325ull;
  size_t n = 0;
  const uint8_t* p = rdram(n);
  if (p && n) h = mixWords(h, p, n);
  p = static_cast<const uint8_t*>(api_->get_memory_data(RETRO_MEMORY_SAVE_RAM));
  n = api_->get_memory_size(RETRO_MEMORY_SAVE_RAM);
  if (p && n) h = mixWords(h, p, n);
  hash_ = h;
  hashValid_ = true;
  return h;
}

size_t N64Core::saveRamSize() { return api_->get_memory_size(RETRO_MEMORY_SAVE_RAM); }

bool N64Core::readSaveRam(uint8_t* out) {
  auto* p = api_->get_memory_data(RETRO_MEMORY_SAVE_RAM);
  if (!p) return false;
  std::memcpy(out, p, saveRamSize());
  return true;
}

bool N64Core::writeSaveRam(const uint8_t* in, size_t len) {
  auto* p = api_->get_memory_data(RETRO_MEMORY_SAVE_RAM);
  if (!p || len != saveRamSize()) return false;
  std::memcpy(p, in, len);
  hashValid_ = false;
  return true;
}

const uint8_t* N64Core::video(int& w, int& h, int& pitch, int& fmt) {
  fmt = RETRO_PIXEL_FORMAT_XRGB8888;
  if (frameValid_ && !frameRead_ && vk_->hasImage) {
    Vk& vk = *vk_;
    const auto& ci = vk.image.create_info;
    VkDeviceSize need = VkDeviceSize(frameW_) * frameH_ * 4;
    if (need > vk.bufferSize) {
      if (vk.mapped) vk.vkFreeMemory(vk.device, vk.memory, nullptr);
      if (vk.buffer) vk.vkDestroyBuffer(vk.device, vk.buffer, nullptr);
      vk.mapped = nullptr;
      VkBufferCreateInfo bci = {VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
      bci.size = need;
      bci.usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT;
      vk.vkCreateBuffer(vk.device, &bci, nullptr, &vk.buffer);
      VkMemoryRequirements req;
      vk.vkGetBufferMemoryRequirements(vk.device, vk.buffer, &req);
      VkPhysicalDeviceMemoryProperties mp;
      vk.vkGetPhysicalDeviceMemoryProperties(vk.gpu, &mp);
      uint32_t type = 0;
      VkMemoryPropertyFlags want = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
      for (uint32_t i = 0; i < mp.memoryTypeCount; i++)
        if ((req.memoryTypeBits & (1u << i)) && (mp.memoryTypes[i].propertyFlags & want) == want) {
          type = i;
          if (mp.memoryTypes[i].propertyFlags & VK_MEMORY_PROPERTY_HOST_CACHED_BIT) break;
        }
      VkMemoryAllocateInfo mai = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
      mai.allocationSize = req.size;
      mai.memoryTypeIndex = type;
      vk.vkAllocateMemory(vk.device, &mai, nullptr, &vk.memory);
      vk.vkBindBufferMemory(vk.device, vk.buffer, vk.memory, 0);
      vk.vkMapMemory(vk.device, vk.memory, 0, need, 0, &vk.mapped);
      vk.bufferSize = need;
    }

    VkCommandBufferBeginInfo bi = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vk.vkResetCommandBuffer(vk.cmd, 0);
    vk.vkBeginCommandBuffer(vk.cmd, &bi);
    VkImageMemoryBarrier b = {VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    b.srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT;
    b.dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    b.oldLayout = vk.image.image_layout;
    b.newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    b.srcQueueFamilyIndex = b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = ci.image;
    b.subresourceRange = ci.subresourceRange;
    vk.vkCmdPipelineBarrier(vk.cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0,
                            nullptr, 0, nullptr, 1, &b);
    VkBufferImageCopy region = {};
    region.imageSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    region.imageSubresource.layerCount = 1;
    region.imageExtent = {uint32_t(frameW_), uint32_t(frameH_), 1};
    vk.vkCmdCopyImageToBuffer(vk.cmd, ci.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, vk.buffer, 1, &region);
    b.srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    b.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    b.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    b.newLayout = vk.image.image_layout;
    vk.vkCmdPipelineBarrier(vk.cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0,
                            nullptr, 0, nullptr, 1, &b);
    vk.vkEndCommandBuffer(vk.cmd);
    VkSubmitInfo si = {VK_STRUCTURE_TYPE_SUBMIT_INFO};
    si.commandBufferCount = 1;
    si.pCommandBuffers = &vk.cmd;
    {
      std::lock_guard<std::mutex> lock(vk.queueLock);
      vk.vkQueueSubmit(vk.queue, 1, &si, VK_NULL_HANDLE);
      vk.vkQueueWaitIdle(vk.queue);
    }
    frame_.resize(size_t(need));
    // Turnip may expose uncached host memory: read it once with libc's bulk copy.
    std::memcpy(frame_.data(), vk.mapped, size_t(need));
    for (size_t i = 0; i < size_t(need); i += 4) {  // RGBA8 image to XRGB8888 (BGRX in memory)
      std::swap(frame_[i], frame_[i + 2]);
      frame_[i + 3] = 0xFF;
    }
    frameRead_ = true;
  }
  w = frameW_;
  h = frameH_;
  pitch = frameW_ * 4;
  return frame_.empty() ? nullptr : frame_.data();
}

size_t N64Core::audio(const int16_t*& out) {
  out = audio_.data();
  return audio_.size() / 2;
}

bool N64Core::onEnvironment(unsigned cmd, void* data) {
  switch (cmd) {
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
      static_cast<retro_log_callback*>(data)->log = logPrintf;
      return true;
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
      *static_cast<const char**>(data) = dataDir_.c_str();
      return true;
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
      return *static_cast<const retro_pixel_format*>(data) == RETRO_PIXEL_FORMAT_XRGB8888;
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
      return true;
    // Refused so the core falls back to SET_VARIABLES, whose first value is the default.
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
      return false;
    case RETRO_ENVIRONMENT_SET_VARIABLES:
      for (auto* v = static_cast<const retro_variable*>(data); v->key; v++) {
        std::string spec = v->value ? v->value : "";
        size_t semi = spec.find("; ");
        std::string values = semi == std::string::npos ? spec : spec.substr(semi + 2);
        defaults_[v->key] = values.substr(0, values.find('|'));
      }
      return true;
    case RETRO_ENVIRONMENT_GET_VARIABLE: {
      auto* var = static_cast<retro_variable*>(data);
      auto it = options_.find(var->key);
      if (it != options_.end()) {
        var->value = it->second.c_str();
        return true;
      }
      auto def = defaults_.find(var->key);
      var->value = def != defaults_.end() ? def->second.c_str() : nullptr;
      return var->value != nullptr;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
      *static_cast<bool*>(data) = false;
      return true;
    case RETRO_ENVIRONMENT_SET_HW_RENDER: {
      auto* hw = static_cast<retro_hw_render_callback*>(data);
      if (hw->context_type != RETRO_HW_CONTEXT_VULKAN) return false;
      vk_->hw = *hw;
      vk_->hwRequested = true;
      return true;
    }
    case RETRO_ENVIRONMENT_SET_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE: {
      auto* n = static_cast<const retro_hw_render_context_negotiation_interface_vulkan*>(data);
      if (n->interface_type != RETRO_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_VULKAN) return false;
      vk_->negotiation = n;
      return true;
    }
    case RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE:
      if (!vk_->device) return false;
      *static_cast<const retro_hw_render_interface**>(data) =
          reinterpret_cast<const retro_hw_render_interface*>(&vk_->iface);
      return true;
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
    case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO:
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
    case RETRO_ENVIRONMENT_SET_GEOMETRY:
      return true;
    default:
      return false;
  }
}

void N64Core::onVideo(const void* data, unsigned w, unsigned h, size_t) {
  if (data != RETRO_HW_FRAME_BUFFER_VALID) return;  // NULL is a dupe: keep the last frame
  frameW_ = int(w);
  frameH_ = int(h);
  frameValid_ = true;
  frameRead_ = false;
}

size_t N64Core::onAudioBatch(const int16_t* data, size_t frames) {
  audio_.insert(audio_.end(), data, data + frames * 2);
  return frames;
}

int16_t N64Core::onInputState(unsigned port, unsigned device, unsigned index, unsigned id) {
  if (port >= unsigned(seats_)) return 0;
  if (device == RETRO_DEVICE_JOYPAD) {
    uint16_t pad = 0;
    for (int bit = 0; bit < 14; bit++)
      if (buttons_[port] & (1u << bit)) pad |= uint16_t(1u << kRetroId[bit]);
    if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return int16_t(pad);
    return (pad >> id) & 1;
  }
  if (device == RETRO_DEVICE_ANALOG && index == RETRO_DEVICE_INDEX_ANALOG_LEFT)
    return id == RETRO_DEVICE_ID_ANALOG_X ? stickX_[port] : stickY_[port];
  return 0;
}
