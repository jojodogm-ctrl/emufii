#include <libretro.h>

#include <array>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <string>
#include <vector>

#include "lockstep/util.h"

using Bytes = std::vector<uint8_t>;

static unsigned buttons[2], frames, videos;
static uint64_t samples;
static const char* seat;
static Bytes picture;

static void check(bool valid, const char* reason) {
  if (!valid) {
    fprintf(stderr, "frame %u: %s\n", frames, reason);
    exit(1);
  }
}

static Bytes read(const std::string& path, size_t limit) {
  if (path == "-") return {};
  std::ifstream file(path, std::ios::binary | std::ios::ate);
  auto size = file.tellg();
  check(size > 0 && size_t(size) <= limit, "bad file size");
  Bytes data(size);
  file.seekg(0);
  check(bool(file.read(reinterpret_cast<char*>(data.data()), size)), "short file");
  return data;
}

static bool environment(unsigned cmd, void* value) {
  if (cmd == RETRO_ENVIRONMENT_SET_PIXEL_FORMAT) return true;
  if (cmd == RETRO_ENVIRONMENT_SHUTDOWN) check(false, "core stopped");
  if (cmd != RETRO_ENVIRONMENT_GET_VARIABLE) return false;
  auto* var = static_cast<retro_variable*>(value);
  if (strcmp(var->key, "emufii_link_seat")) return false;
  var->value = seat;
  return true;
}

static void video(const void* data, unsigned, unsigned height, size_t pitch) {
  ++videos;
  auto* pixels = static_cast<const uint8_t*>(data);
  picture.assign(pixels, pixels + height * pitch);
}

static size_t audio(const int16_t*, size_t count) {
  samples += count;
  return count;
}

static int16_t pad(unsigned port, unsigned, unsigned, unsigned id) {
  check(port < 2 && id == RETRO_DEVICE_ID_JOYPAD_MASK, "unexpected input query");
  return buttons[port];
}

static Bytes battery(int player) {
  unsigned id = 0x100 + player;
  auto size = retro_get_memory_size(id);
  auto* data = static_cast<uint8_t*>(retro_get_memory_data(id));
  if (!size) return {};
  check(data && size <= 131072, "bad cartridge RAM");
  return Bytes(data, data + size);
}

static void checkpoint() {
  check(frames && videos == frames && samples > frames * 700ULL, "missing video or audio");
  Bytes state(retro_serialize_size());
  check(!state.empty() && retro_serialize(state.data(), state.size()), "no checkpoint");
  printf("frames=%u samples=%zu state=%08x video=%08x", frames, size_t(samples), lockstep::crc32(state.data(), state.size()),
         lockstep::crc32(picture.data(), picture.size()));
  for (int i = 0; i < 2; ++i) {
    Bytes data = battery(i);
    printf(" p%d=%zu:%08x", i + 1, data.size(), lockstep::crc32(data.data(), data.size()));
  }
  printf("\n");
}

int main(int argc, char** argv) {
  check(argc == 8, "usage: replay MODE SEAT ROM1 ROM2 SAVE1_OR_BIOS SAVE2 INPUTS (use - for empty slots)");
  std::string mode = argv[1];
  seat = argv[2];
  check(!strcmp(seat, "1") || !strcmp(seat, "2"), "invalid seat");
  retro_system_info info{};
  retro_get_system_info(&info);
  bool gba = !strcmp(info.valid_extensions, "gba");
  bool single = mode == "single";
  check(mode == "cable" || (gba && (single || mode == "radio")), "invalid mode");
  unsigned type = !gba ? 0x101 : single ? 0x203 : mode == "radio" ? 0x202 : 0x201;
  std::array<Bytes, 4> files;
  for (int i = 0; i < 4; ++i) files[i] = read(argv[3 + i], i < 2 ? 32 << 20 : 131072);
  check(!single || (files[1].empty() && files[3].empty()), "Single-Pak needs an empty second slot");
  retro_set_environment(environment);
  retro_set_input_state(pad);
  retro_set_video_refresh(video);
  retro_set_audio_sample_batch(audio);
  retro_init();
  auto open = [&] {
    retro_game_info games[4]{};
    for (int i = 0; i < 4; ++i) {
      if (!files[i].empty()) games[i] = {nullptr, files[i].data(), files[i].size(), nullptr};
    }
    check(!retro_load_game_special(type, games, 1), "accepted missing slots");
    check(retro_load_game_special(type, games, single ? 3 : 4), "load refused");
    check(!retro_get_memory_size(0), "generic save slot exposed");
    if (single) check(battery(1).empty(), "unexpected guest cartridge");
    else for (int i = 0; i < 2; ++i) {
      if (!files[i + 2].empty()) check(battery(i) == files[i + 2], "wrong initial cartridge RAM");
    }
  };
  open();
  std::ifstream input(argv[7]);
  check(input.good(), "no input trace");
  unsigned count;
  while (input >> count) {
    check(bool(input >> buttons[0] >> buttons[1]) && count <= 1000000, "bad input trace");
    if (!count) {
      checkpoint();
      if (buttons[0]) {
        check(!single, "cannot reload a cartridge-free guest");
        for (int i = 0; i < 2; ++i) files[i + 2] = battery(i);
        retro_unload_game();
        open();
      }
      continue;
    }
    while (count--) {
      retro_run();
      ++frames;
    }
  }
  check(input.eof(), "bad input trace");
  checkpoint();
  retro_unload_game();
  retro_deinit();
}
