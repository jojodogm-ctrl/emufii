#include <cstdio>
#include <cstdint>
#include <cstring>
#include <cstdlib>
#include <vector>
#include <chrono>
#include <memory>
#include <string>
#include <thread>
#include <mutex>
#include <condition_variable>
#include <atomic>
#include "NDS.h"
#include "NDSCart.h"
#include "Args.h"
#include "FreeBIOS.h"
#include "SPI_Firmware.h"
#include "GPU.h"
#include "SPU.h"
#include "Wifi.h"
#include "net/MPInterface.h"
#include "net/LocalMP.h"
using namespace melonDS;
bool g_jitLiveOn = false;
int32_t g_blockLsDataCycles[32]; uint8_t g_blockLsAccessed[32]; uint32_t g_blockInstrs[32];
int jitLiveRun(melonDS::ARMv5*) { return 0; }
int jitLiveRunRegion(melonDS::ARMv5*) { return 0; }
bool g_jitLive7On = false;
int jitLiveRunRegion7(melonDS::ARMv4*) { return 0; }
struct InstCtx { int instanceId; int macId; };
static thread_local InstCtx* g_active = nullptr;
extern "C" int wasm_wifi_mac_id() { return g_active ? g_active->macId : 0; }
extern "C" int  wasm_mp_get_singlethread() { return 0; }
extern "C" int  wasm_mp_get_hle_live()     { return 0; }
extern "C" int  wasm_mp_get_hle_synth()    { return 0; }
extern "C" uint32_t wasm_hle_get_nofail()  { return 0; }
extern "C" void wasm_st_wifi_count(int)    {}
extern "C" void wasm_st_wifi_rxflags(unsigned) {}
extern "C" void wasm_st_wifi_addr(unsigned, unsigned, unsigned, unsigned, unsigned, unsigned, unsigned) {}
namespace melonDS {
std::unique_ptr<MPInterface> MPInterface::Current(std::make_unique<LocalMP>());
MPInterfaceType MPInterface::CurrentType = MPInterface_Local;
void MPInterface::Set(MPInterfaceType) {}
}
static const int N = 4;
static int g_nCon = 4;
struct Console { NDS* nds; InstCtx ctx; };
static Console g_con[N];
struct Input { uint16_t keys; uint16_t tx, ty; uint8_t td; uint8_t mic; };
static std::atomic<bool> g_running{true};
static std::vector<std::thread> g_threads;
static uint32_t g_baseFrames[N] = {0};
static uint32_t g_frames[N]{};
namespace melonDS::Platform {
struct Thread { std::thread t; };
Thread* Thread_Create(std::function<void()> func) { return new Thread{std::thread(std::move(func))}; }
void Thread_Free(Thread* t) { delete t; }
void Thread_Wait(Thread* t) { if (t && t->t.joinable()) t->t.join(); }
struct Semaphore { std::mutex m; std::condition_variable cv; int count = 0; };
Semaphore* Semaphore_Create() { return new Semaphore; }
void Semaphore_Free(Semaphore* s) { delete s; }
void Semaphore_Reset(Semaphore* s) { std::lock_guard<std::mutex> l(s->m); s->count = 0; }
void Semaphore_Wait(Semaphore* s) { std::unique_lock<std::mutex> l(s->m); s->cv.wait(l, [&]{ return s->count > 0; }); s->count--; }
static bool clockGate(Semaphore*, int);
static bool consumeCredit(Semaphore*);
bool Semaphore_TryWait(Semaphore* s, int timeout_ms) {
    if (clockGate(s, timeout_ms)) return consumeCredit(s);
    std::unique_lock<std::mutex> l(s->m);
    if (timeout_ms <= 0) { if (s->count > 0) { s->count--; return true; } return false; }
    if (s->cv.wait_for(l, std::chrono::milliseconds(timeout_ms), [&]{ return s->count > 0; })) { s->count--; return true; } return false; }
void Semaphore_Post(Semaphore* s, int count) { std::lock_guard<std::mutex> l(s->m); s->count += count; s->cv.notify_all(); }
struct Mutex { std::mutex m; };
Mutex* Mutex_Create() { return new Mutex; }
void Mutex_Free(Mutex* m) { delete m; }
void Mutex_Lock(Mutex* m) { m->m.lock(); }
void Mutex_Unlock(Mutex* m) { m->m.unlock(); }
bool Mutex_TryLock(Mutex* m) { return m->m.try_lock(); }
void Log(LogLevel, const char*, ...) {}
void Sleep(u64 usecs) { std::this_thread::sleep_for(std::chrono::microseconds(usecs)); }
u64 GetMSCount() { return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
u64 GetUSCount() { return std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
int InstanceID() { return g_active ? g_active->instanceId : 0; }
std::string InstanceFileSuffix() { return ""; }
void SignalStop(StopReason, void*) {}
void WriteNDSSave(const u8*, u32, u32, u32, void*) {} void WriteGBASave(const u8*, u32, u32, u32, void*) {}
void WriteFirmware(const Firmware&, u32, u32, void*) {} void WriteDateTime(int,int,int,int,int,int,void*) {}
FileHandle* OpenFile(const std::string&, FileMode) { return nullptr; } FileHandle* OpenLocalFile(const std::string&, FileMode) { return nullptr; }
bool FileExists(const std::string&) { return false; } bool LocalFileExists(const std::string&) { return false; }
bool CloseFile(FileHandle*) { return true; } bool IsEndOfFile(FileHandle*) { return true; }
bool FileReadLine(char*, int, FileHandle*) { return false; } bool FileSeek(FileHandle*, s64, FileSeekOrigin) { return false; }
void FileRewind(FileHandle*) {} u64 FileRead(void*, u64, u64, FileHandle*) { return 0; } bool FileFlush(FileHandle*) { return true; }
u64 FileWrite(const void*, u64, u64, FileHandle*) { return 0; } u64 FileWriteFormatted(FileHandle*, const char*, ...) { return 0; } u64 FileLength(FileHandle*) { return 0; }

DynamicLibrary* DynamicLibrary_Load(const char*) { return nullptr; }
void DynamicLibrary_Unload(DynamicLibrary*) {}
void* DynamicLibrary_LoadFunction(DynamicLibrary*, const char*) { return nullptr; }
}
