#include "link.h"
#include "wireless.h"

#include <mgba/core/blip_buf.h>
#include <mgba/core/core.h>
#include <mgba/core/log.h>
#include <mgba/gba/core.h>
#include <mgba/internal/gba/gba.h>
#include <mgba/internal/gba/sio/lockstep.h>
#include <mgba-util/vfs.h>

#include <string.h>

_Static_assert(sizeof(color_t) == 2, "Game Link requires the RGB565 mGBA build");

struct Player {
  struct mCore* core;
  struct GBASIOLockstepNode node;
  struct GBASIORFU radio;
  struct mTimingEvent slice;
  uint64_t cycles;
  uint8_t save[SIZE_CART_FLASH1M];
  color_t pixels[240 * 160];
  color_t completed[240 * 160];
};

static struct Player players[2];
static struct GBASIOLockstep cable;
static struct GBARFURoom room;
static enum LinkMode linkMode;
static uint64_t deadline;
static unsigned waiting;
static bool sleeping;
static int32_t credit;
static bool fatal;

static void onLog(struct mLogger* logger, int category, enum mLogLevel level, const char* format, va_list args) {
  (void)logger;
  (void)category;
  (void)format;
  (void)args;
  if (level == mLOG_FATAL) fatal = true;
}

static struct mLogger logger = {.log = onLog};

static void frameEnded(void* context) {
  struct Player* p = context;
  memcpy(p->completed, p->pixels, sizeof(p->pixels));
}

// During multiboot the two ports switch modes independently. Bound the skew even when no cable event fires.
static void endSlice(struct mTiming* timing, void* context, uint32_t late) {
  struct Player* p = context;
  struct GBA* gba = p->core->board;
  gba->earlyExit = true;
  mTimingSchedule(timing, &p->slice, VIDEO_HORIZONTAL_LENGTH - (int32_t)late);
}

static bool signalPeer(struct mLockstep* lock, unsigned mask) {
  (void)lock;
  waiting &= ~mask;
  return !waiting;
}

static bool waitForPeer(struct mLockstep* lock, unsigned mask) {
  (void)lock;
  waiting |= mask;
  return true;
}

static void addCycles(struct mLockstep* lock, int id, int32_t cycles) {
  struct GBASIO* host = players[0].node.d.p;
  struct GBASIO* guest = players[1].node.d.p;
  if (!id && host->mode == SIO_MULTI && lock->transferActive == TRANSFER_IDLE) {
    // The clock idles high. During a multiboot handoff the guest briefly leaves SD as a GPIO input.
    host->rcnt |= 1;
    if (linkMode == LINK_SINGLE_PAK) {
      if (guest->mode == SIO_GPIO && !(guest->rcnt & (1 << 5)))
        host->siocnt = GBASIOMultiplayerFillReady(host->siocnt);
      host->rcnt = (host->rcnt & ~2) | (GBASIOMultiplayerIsReady(host->siocnt) ? 2 : 0);
    }
  }
  if (!id && guest->mode > SIO_MULTI) return;
  credit += cycles;
  if (sleeping) players[1].node.nextEvent += credit;
  sleeping = false;
}

static int32_t useCycles(struct mLockstep* lock, int id, int32_t cycles) {
  (void)lock;
  (void)id;
  credit -= cycles;
  sleeping = credit <= 0;
  return credit;
}

static int32_t unusedCycles(struct mLockstep* lock, int id) {
  (void)lock;
  (void)id;
  return credit;
}

static void unload(struct mLockstep* lock, int id) {
  (void)lock;
  if (id) {
    credit = 0;
    waiting = 0;
  } else {
    credit += players[0].node.eventDiff;
    if (sleeping) players[1].node.nextEvent += credit;
  }
  sleeping = false;
}

static bool initPlayer(int index, const struct LinkCart* cart, const uint8_t* bios) {
  struct Player* p = &players[index];
  struct mCore* core = GBACoreCreate();
  if (!core) return false;
  p->core = core;
  mCoreInitConfig(core, NULL);
  if (!core->init(core)) return false;
  struct mCoreOptions options = {.volume = 0x100, .skipBios = cart->rom != NULL};
  mCoreConfigLoadDefaults(&core->config, &options);
  mCoreLoadConfig(core);
  core->rtc.override = RTC_FAKE_EPOCH;
  core->rtc.value = 946684800000LL;
  core->setVideoBuffer(core, p->pixels, 240);
  struct mCoreCallbacks callbacks = {.context = p, .videoFrameEnded = frameEnded};
  core->addCoreCallbacks(core, &callbacks);
  core->setAudioBufferSize(core, LINK_SAMPLES);
  for (int c = 0; c < 2; ++c)
    blip_set_rates(core->getAudioChannel(core, c), core->frequency(core), LINK_AUDIO_RATE);

  struct GBA* gba = core->board;
  if (bios) {
    struct VFile* image = VFileMemChunk(bios, SIZE_BIOS);
    if (!image) return false;
    if (!core->loadBIOS(core, image, 0)) {
      image->close(image);
      return false;
    }
  }
  if (cart->rom) {
    struct VFile* game = VFileMemChunk(cart->rom, cart->size);
    if (!game) return false;
    if (!core->loadROM(core, game)) {
      game->close(game);
      return false;
    }
    memset(p->save, 0xff, sizeof(p->save));
    if (cart->saveSize) memcpy(p->save, cart->save, cart->saveSize);
    struct VFile* save = VFileFromMemory(p->save, sizeof(p->save));
    if (!save) return false;
    if (!core->loadSave(core, save)) {
      save->close(save);
      return false;
    }
  }
  core->reset(core);
  if (linkMode == LINK_WIRELESS) {
    linkWirelessAttach(&p->radio, &room, &gba->sio, index);
    GBASIOReset(&gba->sio);
    return true;
  }
  GBASIOLockstepNodeCreate(&p->node);
  if (!GBASIOLockstepAttachNode(&cable, &p->node)) return false;
  GBASIOSetDriver(&gba->sio, &p->node.d, SIO_MULTI);
  GBASIOSetDriver(&gba->sio, &p->node.d, SIO_NORMAL_32);
  // Installing the first driver also selects it while the port is still in GPIO mode.
  GBASIOReset(&gba->sio);
  if (linkMode == LINK_SINGLE_PAK) {
    p->slice = (struct mTimingEvent){.context = p, .callback = endSlice, .name = "Single-Pak slice"};
    mTimingSchedule(core->timing, &p->slice, VIDEO_HORIZONTAL_LENGTH);
  }
  return true;
}

bool linkOpen(const struct LinkCart carts[2], enum LinkMode mode, const uint8_t* bios) {
  linkMode = mode;
  memset(&room, 0, sizeof(room));
  room.nextId = 0x1000;
  mLogSetDefaultLogger(&logger);
  fatal = false;
  memset(players, 0, sizeof(players));
  memset(&cable, 0, sizeof(cable));
  mLockstepInit(&cable.d);
  GBASIOLockstepInit(&cable);
  cable.d.signal = signalPeer;
  cable.d.wait = waitForPeer;
  cable.d.addCycles = addCycles;
  cable.d.useCycles = useCycles;
  cable.d.unusedCycles = unusedCycles;
  cable.d.unload = unload;
  waiting = 0;
  sleeping = false;
  credit = 0;
  deadline = 0;
  for (int i = 0; i < 2; ++i) {
    const struct LinkCart* cart = &carts[i];
    if (i == 1 && mode == LINK_SINGLE_PAK) {
      if (!bios || cart->rom || cart->size || cart->saveSize) return false;
    } else if (!cart->rom || cart->size < 0xc0 || cart->size > SIZE_CART0) {
      return false;
    }
    if (cart->saveSize && cart->saveSize != sizeof(players[i].save)) return false;
    if (!initPlayer(i, cart, bios)) return false;
  }
  return true;
}

void linkClose(void) {
  for (int i = 1; i >= 0; --i) {
    struct mCore* core = players[i].core;
    if (!core) continue;
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
    players[i].core = NULL;
    memset(players[i].save, 0, sizeof(players[i].save));
  }
  mLockstepDeinit(&cable.d);
  mLogSetDefaultLogger(NULL);
}

static bool advance(void) {
  deadline += players[0].core->frameCycles(players[0].core);
  for (unsigned steps = 0; steps < 100000; ++steps) {
    if (players[0].cycles >= deadline && players[1].cycles >= deadline) return true;
    if (waiting && sleeping) return false;
    // The peer that can release a cable wait must keep running past its frame boundary.
    int id = waiting || (!sleeping && players[1].cycles < players[0].cycles);
    struct Player* p = &players[id];
    struct mCore* core = p->core;
    uint32_t before = mTimingCurrentTime(core->timing);
    core->runLoop(core);
    p->cycles += (uint32_t)mTimingCurrentTime(core->timing) - before;
  }
  return false;
}

bool linkRun(const uint16_t keys[2], struct LinkFrame* first, struct LinkFrame* second) {
  static const unsigned buttons[] = {8, 0, 2, 3, 7, 6, 4, 5, 11, 10};
  for (int i = 0; i < 2; ++i) {
    unsigned mask = 0;
    for (unsigned k = 0; k < 10; ++k)
      mask |= ((keys[i] >> buttons[k]) & 1) << k;
    players[i].core->setKeys(players[i].core, mask);
  }
  if (!advance() || fatal) return false;
  for (unsigned i = 0; i < 2; ++i) {
    struct mCore* core = players[i].core;
    int16_t discard[LINK_SAMPLES * 2];
    struct LinkFrame* frame = i ? second : first;
    int16_t* out = frame ? frame->samples : discard;
    blip_t* left = core->getAudioChannel(core, 0);
    blip_t* right = core->getAudioChannel(core, 1);
    int count = blip_read_samples(left, out, LINK_SAMPLES, true);
    if (blip_read_samples(right, out + 1, LINK_SAMPLES, true) != count) return false;
    if (frame) {
      frame->pixels = players[i].completed;
      frame->count = count;
    }
  }
  return true;
}

enum { RADIO_BYTES = offsetof(struct GBASIORFU, event) - offsetof(struct GBASIORFU, index) };

struct CableState {
  uint32_t mode;
  struct GBARFURoom room;
  uint8_t radios[2][RADIO_BYTES];
  uint64_t deadline, cycles[2];
  int32_t phase, transferCycles, attachedMulti, attachedNormal, credit, waiting, sleeping;
  uint16_t multi[4];
  uint32_t normal[4];
  struct {
    int32_t mode, next, diff, finished, normalSO, scheduled, slice;
    uint16_t rcnt, siocnt;
  } nodes[2];
};

size_t linkStateSize(void) {
  size_t size = sizeof(struct CableState);
  for (int i = 0; i < 2; ++i)
    size += players[i].core->stateSize(players[i].core) + sizeof(players[i].save);
  return size;
}

bool linkState(uint8_t* out) {
  struct CableState* state = (struct CableState*)out;
  out += sizeof(*state);
  state->mode = linkMode;
  state->room = room;
  state->deadline = deadline;
  state->phase = cable.d.transferActive;
  state->transferCycles = cable.d.transferCycles;
  state->attachedMulti = cable.attachedMulti;
  state->attachedNormal = cable.attachedNormal;
  state->credit = credit;
  state->waiting = waiting;
  state->sleeping = sleeping;
  memcpy(state->multi, cable.multiRecv, sizeof(state->multi));
  memcpy(state->normal, cable.normalRecv, sizeof(state->normal));
  for (int i = 0; i < 2; ++i) {
    struct Player* p = &players[i];
    struct GBASIOLockstepNode* node = &p->node;
    state->cycles[i] = p->cycles;
    state->nodes[i].mode = node->mode;
    state->nodes[i].next = node->nextEvent;
    state->nodes[i].diff = node->eventDiff;
    state->nodes[i].finished = node->transferFinished;
    state->nodes[i].normalSO = node->normalSO;
    struct GBA* gba = p->core->board;
    struct mTimingEvent* event = &node->event;
    if (linkMode == LINK_WIRELESS) {
      event = &p->radio.event;
      memcpy(state->radios[i], (const uint8_t*)&p->radio + offsetof(struct GBASIORFU, index), RADIO_BYTES);
    }
    state->nodes[i].scheduled = mTimingIsScheduled(p->core->timing, event)
        ? mTimingUntil(p->core->timing, event) : -1;
    state->nodes[i].slice = linkMode == LINK_SINGLE_PAK ? mTimingUntil(p->core->timing, &p->slice) : -1;
    state->nodes[i].rcnt = gba->sio.rcnt;
    state->nodes[i].siocnt = gba->sio.siocnt;
    if (!p->core->saveState(p->core, out)) return false;
    out += p->core->stateSize(p->core);
    memcpy(out, p->save, sizeof(p->save));
    out += sizeof(p->save);
  }
  return true;
}

void* linkRam(unsigned player, size_t* size) {
  if (player == 1 && linkMode == LINK_SINGLE_PAK) {
    *size = 0;
    return NULL;
  }
  *size = sizeof(players[player].save);
  return players[player].save;
}
