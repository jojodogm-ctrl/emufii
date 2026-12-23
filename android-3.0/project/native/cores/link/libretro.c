#include "link.h"

#include <libretro.h>
#include <string.h>

#ifdef LINK_GBA
enum { SUBSYSTEM = 0x201, WIDTH = 240, HEIGHT = 160, FORMAT = RETRO_PIXEL_FORMAT_RGB565, BPP = 2 };
#else
enum { SUBSYSTEM = 0x101, WIDTH = 160, HEIGHT = 144, FORMAT = RETRO_PIXEL_FORMAT_XRGB8888, BPP = 4 };
#endif

static retro_environment_t environment;
static retro_input_state_t input;
static retro_video_refresh_t video;
static retro_audio_sample_batch_t audio;
static bool running;
static struct LinkFrame frame;

void retro_set_environment(retro_environment_t cb) { environment = cb; }
void retro_set_input_state(retro_input_state_t cb) { input = cb; }
void retro_set_video_refresh(retro_video_refresh_t cb) { video = cb; }
void retro_set_audio_sample_batch(retro_audio_sample_batch_t cb) { audio = cb; }
void retro_set_input_poll(retro_input_poll_t cb) { (void)cb; }
void retro_set_audio_sample(retro_audio_sample_t cb) { (void)cb; }
void retro_set_controller_port_device(unsigned port, unsigned device) { (void)port; (void)device; }
unsigned retro_api_version(void) { return RETRO_API_VERSION; }
void retro_init(void) {}
void retro_deinit(void) { retro_unload_game(); }

void retro_get_system_info(struct retro_system_info* info) {
#ifdef LINK_GBA
  *info = (struct retro_system_info){"mGBA Link", "26b7884b-3", "gba", false, false};
#else
  *info = (struct retro_system_info){"SameBoy Link", "aa158a88-3", "gb|gbc", false, false};
#endif
}

void retro_get_system_av_info(struct retro_system_av_info* info) {
  *info = (struct retro_system_av_info){
    .geometry = {WIDTH, HEIGHT, WIDTH, HEIGHT, (float)WIDTH / HEIGHT},
    .timing = {4194304.0 / 70224.0, LINK_AUDIO_RATE},
  };
}

bool retro_load_game(const struct retro_game_info* game) {
  (void)game;
  return false;
}

bool retro_load_game_special(unsigned type, const struct retro_game_info* games, size_t count) {
  if (running || !games || count < 2) return false;
  enum LinkMode mode = LINK_CABLE;
  const uint8_t* bios = NULL;
#ifdef LINK_GBA
  if (type == 0x203) {
    if (count != 3 || games[1].data || games[1].size || !games[2].data || games[2].size != 16384) return false;
    bios = games[2].data;
    mode = LINK_SINGLE_PAK;
  } else if (type == 0x202) {
    mode = LINK_WIRELESS;
  }
#endif
  if (mode == LINK_CABLE && type != SUBSYSTEM) return false;
  if (!bios && count != 2 && count != 4) return false;
  struct LinkCart carts[2] = {0};
  for (int i = 0; i < 2; ++i) {
    if ((!i || !bios) && (!games[i].data || !games[i].size)) return false;
    carts[i].rom = games[i].data;
    carts[i].size = games[i].size;
    if (count == 4) {
      carts[i].save = games[2 + i].data;
      carts[i].saveSize = games[2 + i].size;
      if (carts[i].saveSize && !carts[i].save) return false;
    }
  }
  unsigned format = FORMAT;
  if (!environment(RETRO_ENVIRONMENT_SET_PIXEL_FORMAT, &format)) return false;
  running = linkOpen(carts, mode, bios);
  if (!running) linkClose();
  return running;
}

void retro_unload_game(void) {
  if (running) linkClose();
  running = false;
}

void retro_run(void) {
  if (!running) return;
  struct retro_variable seat = {"emufii_link_seat", NULL};
  unsigned view = environment(RETRO_ENVIRONMENT_GET_VARIABLE, &seat) && seat.value && seat.value[0] == '2';
  uint16_t keys[2];
  for (unsigned i = 0; i < 2; i++) keys[i] = input(i, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_MASK);
  frame.count = 0;
  if (!linkRun(keys, view ? NULL : &frame, view ? &frame : NULL)) {
    environment(RETRO_ENVIRONMENT_SHUTDOWN, NULL);
    return;
  }
  video(frame.pixels, WIDTH, HEIGHT, WIDTH * BPP);
  if (frame.count) audio(frame.samples, frame.count);
}

// Checkpoints are for comparing both machines and the cable, never for rewinding a room.
size_t retro_serialize_size(void) { return running ? linkStateSize() : 0; }

bool retro_serialize(void* data, size_t size) {
  if (!running || !data || size != linkStateSize()) return false;
  memset(data, 0, size);
  return linkState(data);
}

bool retro_unserialize(const void* data, size_t size) { (void)data; (void)size; return false; }

void* retro_get_memory_data(unsigned id) {
  size_t size;
  return running && (id == 0x100 || id == 0x101) ? linkRam(id - 0x100, &size) : NULL;
}

size_t retro_get_memory_size(unsigned id) {
  size_t size = 0;
  if (running && (id == 0x100 || id == 0x101)) linkRam(id - 0x100, &size);
  return size;
}
