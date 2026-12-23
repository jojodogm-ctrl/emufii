#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <dlfcn.h>
#include <fstream>
#include <memory>
#include <string>
#include <vector>

#include "lockstep/libretro_core.h"
#include "lockstep/util.h"

using namespace lockstep;
using Clock = std::chrono::steady_clock;

static void check(bool valid, const std::string& message) {
  if (!valid) {
    fprintf(stderr, "%s\n", message.c_str());
    exit(1);
  }
}

static void input(int seat, uint32_t frame, uint8_t* out) {
  out[0] = frame < 240 ? 0 : 1 | (frame / 17 % 2 ? 0x10 : 0x20);
  out[1] = frame >= 240 && seat == 1 ? 1 : 0;
}

static void validateRam(void* lib, bool single) {
  auto ram = reinterpret_cast<void* (*)(unsigned)>(dlsym(lib, "retro_get_memory_data"));
  auto size = reinterpret_cast<size_t (*)(unsigned)>(dlsym(lib, "retro_get_memory_size"));
  check(ram && size && !ram(0) && !size(0), "unexpected persistent memory");
  if (single) {
    check(ram(0x100) && size(0x100) && !ram(0x101) && !size(0x101), "wrong Single-Pak slots");
    return;
  }
  int counts[2];
  for (int i = 0; i < 2; ++i) {
    auto* data = static_cast<uint8_t*>(ram(0x100 + i));
    check(data && size(0x100 + i) >= 5, "no test RAM");
    counts[i] = data[0] | (data[1] << 8);
    printf("p%d transfers=%d role=%u status=%02x waiting=%u\n", i + 1, counts[i], data[2], data[3], data[4]);
    check(data[2] == i && data[3] == 0x77 && counts[i] > 100, "bad serial data or controls");
  }
  check(abs(counts[0] - counts[1]) <= 1, "transfer count mismatch");
}

int main(int argc, char** argv) {
  const bool single = argc >= 7 && std::string(argv[argc - 2]) == "--single";
  const int args = argc - (single ? 2 : 0);
  check(args == 5 || args == 6, "usage: link-test CORE SYSTEM ROM SEAT [HOST_IP] [--single BIOS]");
  LibretroOptions options;
  options.corePath = argv[1];
  options.system = argv[2];
  const int seat = atoi(argv[4]);
  check(isGameLink(options.system) && (seat == 1 || seat == 2), "bad seat or system");
  std::vector<uint8_t> bios;
  if (single) {
    check(options.system == "gba", "Single-Pak requires GBA");
    std::ifstream file(argv[argc - 1], std::ios::binary | std::ios::ate);
    check(file.tellg() == 16384, "expected a 16 KiB GBA BIOS");
    file.seekg(0);
    bios.resize(16384);
    check(bool(file.read(reinterpret_cast<char*>(bios.data()), bios.size())), "short BIOS read");
    options.options["emufii_link_mode"] = "single";
  }
  void* lib = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
  if (!lib) check(false, dlerror());
  std::string err;
  uint64_t initial;
  {
    LibretroCore cancelled(options);
    if (!cancelled.open(&err)) check(false, err);
    if (single) {
      check(!cancelled.loadGame(argv[3], &err), "accepted missing BIOS");
      check(!cancelled.loadGame(argv[3], &err, std::vector<uint8_t>(16384)), "accepted invalid BIOS");
    }
    if (!cancelled.loadGame(argv[3], &err, bios)) check(false, err);
    initial = cancelled.identity().state0Hash;
    check(initial && !cancelled.saveRamSize() && !cancelled.stateSize(), "unsafe session memory");
    {
      LibretroCore overlapping(options);
      check(!overlapping.open(&err), "concurrent open allowed");
    }
    check(cancelled.hash() == initial, "closing a duplicate affected the running pair");
  }
  LibretroCore core(options);
  if (!core.open(&err) || !core.loadGame(argv[3], &err, bios)) check(false, err);
  check(initial == core.identity().state0Hash, "initial state changed after cancellation");
  core.setLinkSeat(seat);
  const bool gba = options.system == "gba";
  UdpSocket sock;
  std::unique_ptr<Transport> net;
  std::unique_ptr<LockstepSession> session;
  const unsigned frames = 1200;
  if (args == 6) {
    SessionConfig cfg;
    cfg.mySeat = seat;
    cfg.isHost = seat == 1;
    cfg.sessionId = 0x47000000u ^ core.identity().romCrc;
    cfg.expectedSeats = 3;
    cfg.inputsOnly = true;
    cfg.adaptiveDelay = true;
    cfg.crcInterval = 120;
    cfg.stopFrame = frames;
    cfg.frameMs = 1000.0 / core.fps();
    if (!sock.open(cfg.isHost ? 27931 : 0, &err)) check(false, err);
    if (cfg.isHost) {
      net = std::make_unique<HubTransport>(sock, cfg.sessionId, 5000, true);
    } else {
      NetAddr addr;
      if (!UdpSocket::resolve(std::string(argv[5]) + ":27931", &addr, &err)) check(false, err);
      net = std::make_unique<ClientTransport>(sock, addr);
    }
    session = std::make_unique<LockstepSession>(core, *net, cfg, core.identity());
    session->setInputSource([seat](uint32_t frame, uint8_t* out) { input(seat, frame, out); });
  }

  auto start = Clock::now();
  auto next = start;
  uint64_t audio = 0xcbf29ce484222325ull, video = audio;
  size_t samples = 0;
  for (unsigned frame = 0; frame < frames;) {
    check(Clock::now() - start < std::chrono::seconds(90), "session timed out");
    if (session) {
      auto result = session->step(2);
      check(result != StepResult::Failed, session->error());
      if (result != StepResult::Ran) continue;
      if (frame == 0) next = Clock::now();
      next += std::chrono::microseconds(16743);
      while (Clock::now() < next) session->service(1);
    } else {
      for (int port = 1; port <= 2; ++port) {
        uint8_t keys[2];
        input(port, frame, keys);
        core.setInput(port, keys);
      }
      core.runFrame();
      if (!core.healthy()) check(false, "core halted at frame " + std::to_string(frame));
    }
    ++frame;
    int w, h, pitch, fmt;
    auto* image = core.video(w, h, pitch, fmt);
    check(image && w == (gba ? 240 : 160) && h == (gba ? 160 : 144) &&
          pitch == w * (gba ? 2 : 4) && fmt == (gba ? 2 : 1), "bad video");
    const int16_t* pcm;
    size_t count = core.audio(pcm);
    samples += count;
    if (count) audio = fnv1a64(reinterpret_cast<const uint8_t*>(pcm), count * 4, audio);
    if (frame % 120 == 0) video = fnv1a64(image, h * pitch, video);
  }
  if (session) {
    do {
      check(session->step(5) != StepResult::Failed, session->error());
      check(Clock::now() - start < std::chrono::seconds(90), "final checkpoint timed out");
    } while (!session->allDone());
    for (auto& pair : session->doneHashes()) check(pair.second == core.hash(), "peer state mismatch");
    for (int i = 0; i < 50; ++i) session->step(5);
    const auto& stats = session->stats();
    printf("checks=%llu acks=%llu resyncs=%llu mismatches=%llu\n", (unsigned long long)stats.crcChecks,
           (unsigned long long)stats.crcAcks, (unsigned long long)stats.resyncs, (unsigned long long)stats.crcMismatches);
    check(!stats.resyncs && !stats.crcMismatches && !stats.chunksSent &&
          stats.crcChecks + stats.crcAcks >= 10, "missing checkpoints or unexpected sync");
  }
  validateRam(lib, single);
  check(samples > 750 * frames && samples < 850 * frames, "bad audio rate");
  printf("%s seat=%d frames=%u elapsed_ms=%lld initial=%016llx state=%016llx video=%016llx audio=%016llx\n",
         argv[2], seat, frames, (long long)std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - start).count(),
         (unsigned long long)initial, (unsigned long long)core.hash(), (unsigned long long)video, (unsigned long long)audio);
  dlclose(lib);
}
