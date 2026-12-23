#include "link.h"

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
  uint64_t cycles;
  uint8_t save[SIZE_CART_FLASH1M];
  color_t pixels[240 * 160];
  color_t completed[240 * 160];
};

static struct Player players[2];
static struct GBASIOLockstep cable;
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
  (void)lock;
  if (!id && players[1].node.d.p->mode > SIO_MULTI) return;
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

static bool initPlayer(struct Player* p, const uint8_t* rom, size_t size) {
  struct mCore* core = GBACoreCreate();
  if (!core) return false;
  p->core = core;
  mCoreInitConfig(core, NULL);
  if (!core->init(core)) return false;
  struct mCoreOptions options = {.volume = 0x100, .skipBios = true};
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

  struct VFile* game = VFileMemChunk(rom, size);
  if (!game) return false;
  if (!core->loadROM(core, game)) {
    game->close(game);
    return false;
  }
  memset(p->save, 0xff, sizeof(p->save));
  struct VFile* save = VFileFromMemory(p->save, sizeof(p->save));
  if (!save) return false;
  if (!core->loadSave(core, save)) {
    save->close(save);
    return false;
  }
  core->reset(core);
  GBASIOLockstepNodeCreate(&p->node);
  if (!GBASIOLockstepAttachNode(&cable, &p->node)) return false;
  struct GBA* gba = core->board;
  GBASIOSetDriver(&gba->sio, &p->node.d, SIO_MULTI);
  GBASIOSetDriver(&gba->sio, &p->node.d, SIO_NORMAL_32);
  // Installing the first driver also selects it while the port is still in GPIO mode.
  GBASIOReset(&gba->sio);
  return true;
}

bool linkOpen(const uint8_t* rom, size_t size) {
  if (size < 0xc0 || size > SIZE_CART0) return false;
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
  return initPlayer(&players[0], rom, size) && initPlayer(&players[1], rom, size);
}

void linkClose(void) {
  for (int i = 1; i >= 0; --i) {
    struct mCore* core = players[i].core;
    if (!core) continue;
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
    players[i].core = NULL;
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

bool linkRun(const uint16_t keys[2], unsigned view, struct LinkFrame* frame) {
  static const unsigned buttons[] = {8, 0, 2, 3, 7, 6, 4, 5, 11, 10};
  for (int i = 0; i < 2; ++i) {
    unsigned mask = 0;
    for (unsigned k = 0; k < 10; ++k)
      mask |= ((keys[i] >> buttons[k]) & 1) << k;
    players[i].core->setKeys(players[i].core, mask);
  }
  if (!advance() || fatal) return false;
  frame->pixels = players[view].completed;
  for (unsigned i = 0; i < 2; ++i) {
    struct mCore* core = players[i].core;
    int16_t discard[LINK_SAMPLES * 2];
    int16_t* out = i == view ? frame->samples : discard;
    blip_t* left = core->getAudioChannel(core, 0);
    blip_t* right = core->getAudioChannel(core, 1);
    int count = blip_read_samples(left, out, LINK_SAMPLES, true);
    if (blip_read_samples(right, out + 1, LINK_SAMPLES, true) != count) return false;
    if (i == view) frame->count = count;
  }
  return true;
}

struct CableState {
  uint64_t deadline, cycles[2];
  int32_t phase, transferCycles, attachedMulti, attachedNormal, credit, waiting, sleeping;
  uint16_t multi[4];
  uint32_t normal[4];
  struct {
    int32_t mode, next, diff, finished, normalSO, scheduled;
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
    state->nodes[i].scheduled = mTimingIsScheduled(p->core->timing, &node->event)
        ? mTimingUntil(p->core->timing, &node->event) : -1;
    state->nodes[i].rcnt = node->d.p->rcnt;
    state->nodes[i].siocnt = node->d.p->siocnt;
    if (!p->core->saveState(p->core, out)) return false;
    out += p->core->stateSize(p->core);
    memcpy(out, p->save, sizeof(p->save));
    out += sizeof(p->save);
  }
  return true;
}

void* linkRam(unsigned player, size_t* size) {
  *size = sizeof(players[player].save);
  return players[player].save;
}
