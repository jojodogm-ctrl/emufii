#include "link.h"

#include <Core/gb.h>
#include <Core/random.h>
#include <string.h>

#include "boot.h"

static GB_gameboy_t consoles[2];
static uint32_t pixels[2][160 * 144];
static uint32_t completed[2][160 * 144];
static bool pending[2];
static unsigned cycles[2];
static struct LinkFrame* frames[2];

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
  struct LinkFrame* output = frames[gb == &consoles[1]];
  if (!output || output->count >= LINK_SAMPLES) return;
  output->samples[output->count * 2] = pcm->left;
  output->samples[output->count * 2 + 1] = pcm->right;
  ++output->count;
}

static void vblank(GB_gameboy_t* gb, GB_vblank_type_t type) {
  (void)type;
  unsigned i = gb == &consoles[1];
  if (frames[i]) memcpy(completed[i], pixels[i], sizeof(completed[i]));
}

bool linkOpen(const struct LinkCart carts[2], enum LinkMode mode, const uint8_t* bios) {
  if (mode != LINK_CABLE || bios) return false;
  memset(pixels, 0, sizeof(pixels));
  memset(completed, 0, sizeof(completed));
  memset(cycles, 0, sizeof(cycles));
  GB_random_seed(12345);
  for (int i = 0; i < 2; ++i) {
    const struct LinkCart* cart = &carts[i];
    if (!cart->rom || cart->size < 0x150 || cart->size > 8 * 1024 * 1024) return false;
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
      if (!cart->save || !gb->mbc_ram || cart->saveSize != gb->mbc_ram_size) return false;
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
  frames[0] = frames[1] = NULL;
}

bool linkRun(const uint16_t keys[2], struct LinkFrame* first, struct LinkFrame* second) {
  static const unsigned buttons[] = {7, 6, 4, 5, 8, 0, 2, 3};
  for (int i = 0; i < 2; ++i) {
    unsigned mask = 0;
    for (unsigned k = 0; k < GB_KEY_MAX; ++k)
      mask |= ((keys[i] >> buttons[k]) & 1) << k;
    GB_set_key_mask(&consoles[i], mask);
  }
  frames[0] = first;
  frames[1] = second;
  // LCD power changes can trigger early vblanks. GB_run counts cycles at 8 MHz.
  const unsigned period = 2 * LCDC_PERIOD;
  for (unsigned steps = 0; steps < 200000 && (cycles[0] < period || cycles[1] < period); ++steps) {
    unsigned i = cycles[0] > cycles[1];
    cycles[i] += GB_run(&consoles[i]);
  }
  if (first) first->pixels = completed[0];
  if (second) second->pixels = completed[1];
  frames[0] = frames[1] = NULL;
  if (cycles[0] < period || cycles[1] < period) return false;
  cycles[0] -= period;
  cycles[1] -= period;
  return true;
}

size_t linkStateSize(void) {
  return GB_get_save_state_size_no_bess(&consoles[0]) + GB_get_save_state_size_no_bess(&consoles[1]) +
         sizeof(cycles) + 2;
}

bool linkState(uint8_t* out) {
  for (int i = 0; i < 2; ++i) {
    GB_save_state_to_buffer_no_bess(&consoles[i], out);
    out += GB_get_save_state_size_no_bess(&consoles[i]);
  }
  memcpy(out, cycles, sizeof(cycles));
  out[sizeof(cycles)] = pending[0];
  out[sizeof(cycles) + 1] = pending[1];
  return true;
}

void* linkRam(unsigned player, size_t* size) {
  *size = consoles[player].mbc_ram_size;
  return consoles[player].mbc_ram;
}
