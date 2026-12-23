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

bool linkOpen(const uint8_t* rom, size_t size);
void linkClose(void);
bool linkRun(const uint16_t keys[2], unsigned view, struct LinkFrame* frame);
size_t linkStateSize(void);
bool linkState(uint8_t* out);
void* linkRam(unsigned player, size_t* size);
