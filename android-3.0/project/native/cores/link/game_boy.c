#include "link.h"

#include <Core/gb.h>
#include <Core/random.h>
#include <string.h>

#include "boot.h"

static GB_gameboy_t consoles[2];
static uint32_t pixels[2][160 * 144];
static uint32_t completed[160 * 144];
static bool pending[2], complete[2];
static int32_t skew;
static struct LinkFrame* output;
static GB_gameboy_t* audible;

static void startBit(GB_gameboy_t* gb, bool bit) {
  pending[gb == &consoles[1]] = bit;
}

static bool finishBit(GB_gameboy_t* gb) {
  unsigned id = gb == &consoles[1];
  GB_gameboy_t* peer = &consoles[1 - id];
  bool incoming = GB_serial_get_data_bit(peer);
  GB_serial_set_data_bit(peer, pending[id]);
  return incoming;
}

static uint32_t rgb(GB_gameboy_t* gb, uint8_t r, uint8_t g, uint8_t b) {
  (void)gb;
  return (r << 16) | (g << 8) | b;
}

static void sample(GB_gameboy_t* gb, GB_sample_t* pcm) {
  if (gb != audible || !output || output->count >= LINK_SAMPLES) return;
  output->samples[output->count * 2] = pcm->left;
  output->samples[output->count * 2 + 1] = pcm->right;
  ++output->count;
}

static void vblank(GB_gameboy_t* gb, GB_vblank_type_t type) {
  (void)type;
  complete[gb == &consoles[1]] = true;
  if (gb == audible) memcpy(completed, pixels[gb == &consoles[1]], sizeof(completed));
}

bool linkOpen(const struct LinkCart carts[2], enum LinkMode mode, const uint8_t* bios) {
  if (mode != LINK_CABLE || bios) return false;
  memset(pixels, 0, sizeof(pixels));
  GB_random_seed(12345);
  skew = 0;
  for (int i = 0; i < 2; ++i) {
    const struct LinkCart* cart = &carts[i];
    if (cart->size < 0x150 || cart->size > 8 * 1024 * 1024) return false;
    const bool color = (cart->rom[0x143] & 0x80) != 0;
    GB_gameboy_t* gb = &consoles[i];
    pending[i] = true;
    GB_init(gb, color ? GB_MODEL_CGB_E : GB_MODEL_DMG_B);
    if (color) GB_load_boot_rom_from_buffer(gb, cgb_boot, sizeof(cgb_boot));
    else GB_load_boot_rom_from_buffer(gb, dmg_boot, sizeof(dmg_boot));
    GB_set_pixels_output(gb, pixels[i]);
    GB_set_rgb_encode_callback(gb, rgb);
    GB_set_vblank_callback(gb, vblank);
    GB_set_sample_rate(gb, LINK_AUDIO_RATE);
    GB_apu_set_sample_callback(gb, sample);
    GB_set_serial_transfer_bit_start_callback(gb, startBit);
    GB_set_serial_transfer_bit_end_callback(gb, finishBit);
    GB_load_rom_from_buffer(gb, cart->rom, cart->size);
    if (cart->saveSize) {
      if (!gb->mbc_ram || cart->saveSize != gb->mbc_ram_size) return false;
      memcpy(gb->mbc_ram, cart->save, cart->saveSize);
    }
    GB_set_rtc_mode(gb, GB_RTC_MODE_ACCURATE);
    gb->last_rtc_second = 946684800;
  }
  return true;
}

void linkClose(void) {
  for (int i = 0; i < 2; ++i) {
    if (GB_is_inited(&consoles[i])) GB_free(&consoles[i]);
  }
  audible = NULL;
  output = NULL;
}

bool linkRun(const uint16_t keys[2], unsigned view, struct LinkFrame* frame) {
  static const unsigned buttons[] = {7, 6, 4, 5, 8, 0, 2, 3};
  for (int i = 0; i < 2; ++i) {
    unsigned mask = 0;
    for (unsigned k = 0; k < GB_KEY_MAX; ++k)
      mask |= ((keys[i] >> buttons[k]) & 1) << k;
    GB_set_key_mask(&consoles[i], mask);
    complete[i] = false;
  }
  output = frame;
  audible = &consoles[view];
  for (unsigned steps = 0; steps < 200000 && (!complete[0] || !complete[1]); ++steps) {
    if (skew <= 0) skew += GB_run(&consoles[0]);
    else skew -= GB_run(&consoles[1]);
  }
  output = NULL;
  frame->pixels = completed;
  return complete[0] && complete[1];
}

size_t linkStateSize(void) {
  return GB_get_save_state_size_no_bess(&consoles[0]) + GB_get_save_state_size_no_bess(&consoles[1]) +
         sizeof(skew) + 2;
}

bool linkState(uint8_t* out) {
  for (int i = 0; i < 2; ++i) {
    GB_save_state_to_buffer_no_bess(&consoles[i], out);
    out += GB_get_save_state_size_no_bess(&consoles[i]);
  }
  memcpy(out, &skew, sizeof(skew));
  out[sizeof(skew)] = pending[0];
  out[sizeof(skew) + 1] = pending[1];
  return true;
}

void* linkRam(unsigned player, size_t* size) {
  *size = consoles[player].mbc_ram_size;
  return consoles[player].mbc_ram;
}
