#pragma once
#include <stddef.h>
#include <stdint.h>

#define EMUFII_DOLPHIN_ABI 3

typedef int (*EmufiiDolphinAudioField)(void*, const int16_t*, size_t, uint8_t*);

struct EmufiiDolphinApi {
  uint32_t abi;
  const char* version;
  void* (*open)(const char* game, const char* user, const char* sys, int wii, int seats,
                void* native_window, char* error, size_t error_size);
  void (*close)(void*);
  void (*input)(void*, int seat, const uint8_t*);
  int (*frame)(void*, int capture_hash);
  size_t (*state_size)(void*);
  int (*save)(void*, uint8_t*, size_t);
  int (*load)(void*, const uint8_t*, size_t);
  uint64_t (*hash)(void*);
  size_t (*audio)(void*, int16_t*, size_t);
  void (*surface)(void*, void* native_window);
  double (*fps)(void*);
  void (*viewport)(void*, int* rectangle);
};
