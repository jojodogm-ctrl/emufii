/* SPDX-License-Identifier: MPL-2.0
 * Adapted from GamesExObscura/mGBAX, include/mgba/internal/gba/sio/rfu.h. */
#pragma once

#include <mgba/internal/gba/sio.h>
#include <mgba/core/timing.h>

#define GBA_RFU_PLAYERS 2
#define GBA_RFU_WORDS 32

struct GBARFURadio {
  bool present, hosting, open, searching, connecting, connected;
  uint16_t id, target;
  uint32_t config, broadcast[6];
  int host, slot, children[4];
  uint8_t tx[88], rx[4][88], txSize, rxSize[4];
  bool dataEvent, disconnected;
};

struct GBARFURoom {
  struct GBARFURadio peers[GBA_RFU_PLAYERS];
  uint16_t nextId;
};

enum GBARFUPhase {
  RFU_HANDSHAKE, RFU_COMMAND, RFU_ARGUMENTS, RFU_REPLY, RFU_WAIT,
  RFU_EVENT_ACK
};

struct GBASIORFU {
  struct GBASIODriver d;
  struct GBARFURoom* room;
  int index;
  enum GBARFUPhase phase;
  uint32_t previous, input[GBA_RFU_WORDS], output[GBA_RFU_WORDS];
  unsigned command, expected, received, outputSize, outputPosition;
  unsigned eventCommand;
  bool firstWord, waitAfterReply, pendingTransfer;
  uint64_t cycles, waitStarted;
  uint32_t transferData;
  struct mTimingEvent event;
};

void linkWirelessAttach(struct GBASIORFU* radio, struct GBARFURoom* room, struct GBASIO* sio, int index);
