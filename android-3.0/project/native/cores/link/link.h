#pragma once

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

enum { LINK_AUDIO_RATE = 48000, LINK_SAMPLES = 2048 };

struct LinkFrame {
  const void* pixels;
  int16_t samples[LINK_SAMPLES * 2];
  unsigned count;
};

struct LinkCart {
  const uint8_t* rom;
  size_t size;
  const uint8_t* save;
  size_t saveSize;
};

enum LinkMode { LINK_CABLE, LINK_WIRELESS, LINK_SINGLE_PAK };

bool linkOpen(const struct LinkCart carts[2], enum LinkMode mode, const uint8_t* bios);
void linkClose(void);
bool linkRun(const uint16_t keys[2], struct LinkFrame* first, struct LinkFrame* second);
size_t linkStateSize(void);
bool linkState(uint8_t* out);
void* linkRam(unsigned player, size_t* size);
