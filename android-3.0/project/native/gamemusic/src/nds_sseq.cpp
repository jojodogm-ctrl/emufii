#include "nds_sseq.h"
#include "sequence_seek.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstring>
#include <map>

namespace gamemusic {

namespace {

constexpr int kSilenceDb = -723;
constexpr int kAmplMin = kSilenceDb * 128;
// The sound driver's update: every 64 * 2728 cycles of the 33.51 MHz ARM7.
constexpr double kSamplesPerTick = SseqPlayer::kRate * (64.0 * 2728.0 / 33513982.0);

// Volume 0..127 to tenths of a decibel: the driver's curve is close to (v/127)^2.
int volumeDb(int v) {
  if (v <= 0) return kSilenceDb;
  return std::max(kSilenceDb, int(std::lround(400.0 * std::log10(v / 127.0))));
}

int attackRate(int a) {
  static const uint8_t lut[19] = {0x00, 0x01, 0x05, 0x0E, 0x1A, 0x26, 0x33, 0x3F, 0x49, 0x54,
                                  0x5C, 0x64, 0x6D, 0x74, 0x7B, 0x7F, 0x84, 0x89, 0x8F};
  a &= 0x7F;
  return a >= 0x6D ? lut[0x7F - a] : 0xFF - a;
}

int fallRate(int f) {
  f &= 0x7F;
  if (f == 0x7F) return 0xFFFF;
  if (f == 0x7E) return 0x3C00;
  if (f < 0x32) return f * 2 + 1;
  return 0x1E00 / (0x7E - f);
}

struct Block {
  std::vector<uint8_t> data;
  uint8_t u8(size_t at) const { return at < data.size() ? data[at] : 0; }
  uint16_t u16(size_t at) const { return at + 2 <= data.size() ? le16(data.data() + at) : 0; }
  uint32_t u32(size_t at) const { return at + 4 <= data.size() ? le32(data.data() + at) : 0; }
};

struct Sdat {
  std::shared_ptr<Source> source;
  Block symb, info, fat;

  bool load() {
    uint8_t h[0x40];
    if (source->size() < 0x40 || !source->read(0, h, sizeof h) || std::memcmp(h, "SDAT", 4) != 0) return false;
    auto read = [&](uint32_t offset, uint32_t size, Block& out) {
      if (size == 0 || size > (16u << 20) || int64_t(offset) + size > source->size()) return false;
      out.data.resize(size);
      return source->read(offset, out.data.data(), size);
    };
    read(le32(h + 0x10), le32(h + 0x14), symb);
    return read(le32(h + 0x18), le32(h + 0x1C), info) && read(le32(h + 0x20), le32(h + 0x24), fat);
  }

  uint32_t count(int record) const { return info.u32(info.u32(8 + record * 4)); }
  uint32_t entry(int record, uint32_t i) const {
    const uint32_t base = info.u32(8 + record * 4);
    return i < count(record) ? info.u32(base + 4 + i * 4) : 0;
  }
  std::string name(int record, uint32_t i) const {
    if (symb.data.size() < 0x28) return {};
    const uint32_t base = symb.u32(8 + record * 4);
    if (i >= symb.u32(base)) return {};
    const uint32_t at = symb.u32(base + 4 + i * 4);
    if (at == 0 || at >= symb.data.size()) return {};
    const char* p = reinterpret_cast<const char*>(symb.data.data() + at);
    return std::string(p, strnlen(p, symb.data.size() - at));
  }
  bool file(uint32_t id, Block& out) const {
    if (id >= fat.u32(8)) return false;
    const uint32_t offset = fat.u32(12 + id * 16);
    const uint32_t size = fat.u32(12 + id * 16 + 4);
    if (size == 0 || size > (32u << 20) || int64_t(offset) + size > source->size()) return false;
    out.data.resize(size);
    return source->read(offset, out.data.data(), size);
  }
};

struct Wave {
  std::vector<int16_t> pcm;
  int rate = 0;
  bool loops = false;
  size_t loopStart = 0;
};

const int kAdpcmIndex[8] = {-1, -1, -1, -1, 2, 4, 6, 8};
const int kAdpcmStep[89] = {7,     8,     9,     10,    11,    12,    13,    14,    16,    17,    19,    21,    23,
                            25,    28,    31,    34,    37,    41,    45,    50,    55,    60,    66,    73,    80,
                            88,    97,    107,   118,   130,   143,   157,   173,   190,   209,   230,   253,   279,
                            307,   337,   371,   408,   449,   494,   544,   598,   658,   724,   796,   876,   963,
                            1060,  1166,  1282,  1411,  1552,  1707,  1878,  2066,  2272,  2499,  2749,  3024,  3327,
                            3660,  4026,  4428,  4871,  5358,  5894,  6484,  7132,  7845,  8630,  9493,  10442, 11487,
                            12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767};

bool decodeSwav(const Block& swar, uint32_t index, Wave& out) {
  if (swar.data.size() < 0x3C || index >= swar.u32(0x38)) return false;
  const uint32_t at = swar.u32(0x3C + index * 4);
  if (at + 0xC > swar.data.size()) return false;
  const int type = swar.u8(at);
  out.loops = swar.u8(at + 1) != 0;
  out.rate = swar.u16(at + 2);
  const uint32_t loopWords = swar.u16(at + 6);
  const uint32_t restWords = swar.u32(at + 8);
  const size_t bytes = std::min<size_t>(size_t(loopWords + restWords) * 4, swar.data.size() - at - 0xC);
  const uint8_t* p = swar.data.data() + at + 0xC;
  out.pcm.clear();
  if (type == 0) {
    for (size_t i = 0; i < bytes; ++i) out.pcm.push_back(int16_t(int8_t(p[i]) * 256));
    out.loopStart = loopWords * 4;
  } else if (type == 1) {
    for (size_t i = 0; i + 1 < bytes; i += 2) out.pcm.push_back(int16_t(le16(p + i)));
    out.loopStart = loopWords * 2;
  } else if (type == 2) {
    if (bytes < 4) return false;
    int sample = int16_t(le16(p));
    int step = std::clamp(int(p[2] & 0x7F), 0, 88);
    for (size_t i = 4; i < bytes; ++i) {
      for (int nibbleIndex = 0; nibbleIndex < 2; ++nibbleIndex) {
        const int nibble = nibbleIndex ? p[i] >> 4 : p[i] & 0xF;
        const int s = kAdpcmStep[step];
        int diff = s >> 3;
        if (nibble & 1) diff += s >> 2;
        if (nibble & 2) diff += s >> 1;
        if (nibble & 4) diff += s;
        sample = std::clamp(nibble & 8 ? sample - diff : sample + diff, -32767, 32767);
        step = std::clamp(step + kAdpcmIndex[nibble & 7], 0, 88);
        out.pcm.push_back(int16_t(sample));
      }
    }
    out.loopStart = loopWords > 0 ? (loopWords * 4 - 4) * 2 : 0;
  } else {
    return false;
  }
  if (out.rate <= 0 || out.pcm.empty()) return false;
  out.loopStart = std::min(out.loopStart, out.pcm.size() - 1);
  return true;
}

struct Instrument {
  int type = 0;  // 1 sample, 2 PSG square, 3 noise
  int swav = 0, swar = 0, key = 60;
  int attack = 127, decay = 127, sustain = 127, release = 127, pan = 64;
};

struct SeqTrack {
  bool active = false;
  uint32_t pos = 0;
  int wait = 0;
  std::array<uint32_t, 3> stack{};
  std::array<int, 3> loops{};
  int sp = 0;
  int program = 0, volume = 127, expression = 127, pan = 64;
  int transpose = 0, bend = 0, bendRange = 2, priority = 64;
  bool noteWait = true, tie = false, condition = true;
  int attack = -1, decay = -1, sustain = -1, release = -1;
  int modDepth = 0, modSpeed = 16, modType = 0, modRange = 1, modDelay = 0;
  std::array<int16_t, 16> locals{};
  int tieChannel = -1;
};

enum class Phase { Off, Attack, Decay, Sustain, Release };

struct Channel {
  Phase phase = Phase::Off;
  int kind = 1;
  const Wave* wave = nullptr;
  double position = 0, step = 0;
  int track = -1, key = 60, velocity = 127, baseKey = 60, instrumentPan = 64;
  int duration = 0;
  int ampl = kAmplMin, attack = 0, decay = 0, sustain = 0, release = 0;
  int duty = 0;
  uint32_t lfsr = 0x7FFF;
  int priority = 0;
  uint32_t age = 0;
  int modCounter = 0, modDelayLeft = 0;
  // Pitch and level as of the last tick: the console updates them 192 times a second, not per sample.
  double advance = 0;
  double gainLeft = 0, gainRight = 0;
};

} // namespace

std::vector<SdatSequence> sdatSequences(Source& sdatSource) {
  Sdat sdat{std::shared_ptr<Source>(&sdatSource, [](Source*) {})};
  std::vector<SdatSequence> out;
  if (!sdat.load()) return out;
  for (uint32_t i = 0; i < sdat.count(0); ++i) {
    const uint32_t at = sdat.entry(0, i);
    if (at == 0 || at + 9 > sdat.info.data.size()) continue;
    SdatSequence seq;
    seq.index = int(i);
    seq.name = sdat.name(0, i);
    if (seq.name.empty()) seq.name = "SEQ_" + std::to_string(i);
    seq.volume = sdat.info.u8(at + 6);
    seq.file = sdat.info.u16(at);
    seq.bank = sdat.info.u16(at + 4);
    out.push_back(seq);
  }
  return out;
}

struct SseqPlayback {
  std::array<SeqTrack, 16> tracks;
  std::array<Channel, 16> channels;
  std::array<int16_t, 16> globals{};
  int tempo = 120, tempoCounter = 0;
  double tickClock = 0;
  int64_t produced = 0;
  uint32_t ageCounter = 0, random = 0x12345678;
  bool finished = false;

  SseqPlayback() { tracks[0].active = true; }
};

struct SseqPlayer::State : SseqPlayback {
  Sdat sdat;
  Block sseq, bank;
  std::array<Block, 4> swars;
  std::map<std::pair<int, int>, Wave> waves;
  uint32_t dataStart = 0;
  int sequenceVolume = 127;
  int64_t stopAt = -1, fadeFrom = -1, fadeSamples = 0;
  bool ok = false;

  // Dry-run bookkeeping.
  bool measuring = false;
  int64_t ticks = 0, loopStartTick = -1, loopEndTick = -1;
  std::map<std::pair<int, uint32_t>, int64_t> firstSeen;

  int nextRandom() {
    random = random * 1664525u + 1013904223u;
    return int(random >> 16);
  }

  uint32_t u24(SeqTrack& t) {
    const uint32_t v = sseq.u8(dataStart + t.pos) | sseq.u8(dataStart + t.pos + 1) << 8 | sseq.u8(dataStart + t.pos + 2) << 16;
    t.pos += 3;
    return v;
  }
  int vlv(SeqTrack& t) {
    int v = 0;
    for (int i = 0; i < 4; ++i) {
      const uint8_t b = sseq.u8(dataStart + t.pos++);
      v = v << 7 | (b & 0x7F);
      if (!(b & 0x80)) break;
    }
    return v;
  }
  uint8_t u8(SeqTrack& t) { return sseq.u8(dataStart + t.pos++); }
  int16_t s16(SeqTrack& t) {
    const int16_t v = int16_t(sseq.u16(dataStart + t.pos));
    t.pos += 2;
    return v;
  }

  int16_t& variable(int track, int index) {
    return index < 16 ? tracks[size_t(track)].locals[size_t(index)] : globals[size_t(index - 16) & 15];
  }

  bool instrument(int program, int key, Instrument& out) {
    if (bank.data.size() < 0x3C || program < 0 || uint32_t(program) >= bank.u32(0x38)) return false;
    const uint32_t record = 0x3C + uint32_t(program) * 4;
    int type = bank.u8(record);
    uint32_t at = bank.u16(record + 1);
    if (type == 16) {
      const int low = bank.u8(at), high = bank.u8(at + 1);
      if (key < low || key > high) return false;
      at += 2 + uint32_t(key - low) * 12;
      type = bank.u8(at);
      at += 2;
    } else if (type == 17) {
      int region = 0;
      while (region < 8 && bank.u8(at + region) != 0 && key > bank.u8(at + region)) ++region;
      if (region >= 8 || bank.u8(at + region) == 0) return false;
      at += 8 + uint32_t(region) * 12;
      type = bank.u8(at);
      at += 2;
    }
    if (type < 1 || type > 3) return false;
    out.type = type;
    out.swav = bank.u16(at);
    out.swar = bank.u16(at + 2);
    out.key = bank.u8(at + 4);
    out.attack = bank.u8(at + 5);
    out.decay = bank.u8(at + 6);
    out.sustain = bank.u8(at + 7);
    out.release = bank.u8(at + 8);
    out.pan = bank.u8(at + 9);
    return true;
  }

  const Wave* wave(int swar, int swav) {
    if (swar < 0 || swar > 3) return nullptr;
    auto found = waves.find({swar, swav});
    if (found != waves.end()) return found->second.pcm.empty() ? nullptr : &found->second;
    Wave& w = waves[{swar, swav}];
    if (!decodeSwav(swars[size_t(swar)], uint32_t(swav), w)) w.pcm.clear();
    return w.pcm.empty() ? nullptr : &w;
  }

  int allocate(int kind, int priority) {
    int first = 0, last = 15;
    if (kind == 2) first = 8, last = 13;
    if (kind == 3) first = 14, last = 15;
    int chosen = -1;
    for (int i = first; i <= last; ++i) {
      const Channel& c = channels[size_t(i)];
      if (c.phase == Phase::Off) return i;
      const bool better = chosen < 0 || (c.phase == Phase::Release) > (channels[size_t(chosen)].phase == Phase::Release) ||
                          ((c.phase == Phase::Release) == (channels[size_t(chosen)].phase == Phase::Release) &&
                           (c.priority < channels[size_t(chosen)].priority ||
                            (c.priority == channels[size_t(chosen)].priority && c.age < channels[size_t(chosen)].age)));
      if (better) chosen = i;
    }
    if (chosen >= 0 && channels[size_t(chosen)].phase != Phase::Release && channels[size_t(chosen)].priority > priority) return -1;
    return chosen;
  }

  void noteOn(int index, int key, int velocity, int length) {
    SeqTrack& t = tracks[size_t(index)];
    key = std::clamp(key + t.transpose, 0, 127);
    if (t.tie && t.tieChannel >= 0 && channels[size_t(t.tieChannel)].phase != Phase::Off &&
        channels[size_t(t.tieChannel)].track == index) {
      Channel& c = channels[size_t(t.tieChannel)];
      c.key = key;
      c.velocity = velocity;
      return;
    }
    Instrument inst;
    if (!instrument(t.program, key, inst)) return;
    const Wave* w = inst.type == 1 ? wave(inst.swar, inst.swav) : nullptr;
    if (inst.type == 1 && !w) return;
    const int slot = allocate(inst.type, t.priority);
    if (slot < 0) return;
    Channel& c = channels[size_t(slot)];
    c = Channel{};
    c.kind = inst.type;
    c.wave = w;
    c.track = index;
    c.key = key;
    c.velocity = velocity;
    c.baseKey = inst.key;
    c.instrumentPan = inst.pan;
    c.duty = inst.swav & 7;
    c.duration = t.tie ? -1 : length;
    c.attack = attackRate(t.attack >= 0 ? t.attack : inst.attack);
    c.decay = fallRate(t.decay >= 0 ? t.decay : inst.decay);
    c.sustain = volumeDb(t.sustain >= 0 ? t.sustain : inst.sustain) * 128;
    c.release = fallRate(t.release >= 0 ? t.release : inst.release);
    c.phase = Phase::Attack;
    c.priority = t.priority;
    c.age = ++ageCounter;
    c.modDelayLeft = t.modDelay;
    if (t.tie) t.tieChannel = slot;
  }

  void releaseTrackNotes(int index) {
    for (auto& c : channels) {
      if (c.track == index && c.phase != Phase::Off && c.phase != Phase::Release) c.phase = Phase::Release;
    }
  }

  // Executes one command; returns false when the track ended.
  bool command(int index) {
    SeqTrack& t = tracks[size_t(index)];
    uint8_t cmd = u8(t);
    int mode = 0;  // 1 random last argument, 2 variable last argument
    bool skip = false;
    if (cmd == 0xA2) {
      skip = !t.condition;
      cmd = u8(t);
    }
    if (cmd == 0xA0 || cmd == 0xA1) {
      mode = cmd == 0xA0 ? 1 : 2;
      cmd = u8(t);
    }
    auto last = [&](int normal) -> int {
      if (mode == 1) {
        const int low = s16(t), high = s16(t);
        return low + (high > low ? nextRandom() % (high - low + 1) : 0);
      }
      if (mode == 2) return variable(index, u8(t));
      return normal;
    };
    auto lastU8 = [&]() { return mode ? last(0) : u8(t); };
    auto lastS8 = [&]() { return mode ? last(0) : int(int8_t(u8(t))); };
    auto lastS16 = [&]() { return mode ? last(0) : int(s16(t)); };
    auto lastVlv = [&]() { return mode ? last(0) : vlv(t); };

    if (cmd < 0x80) {
      const int velocity = u8(t);
      const int length = lastVlv();
      if (skip) return true;
      noteOn(index, cmd, velocity, length);
      if (t.noteWait) t.wait = length;
      return true;
    }
    switch (cmd) {
      case 0x80: { const int v = lastVlv(); if (!skip) t.wait = v; return true; }
      case 0x81: { const int v = lastVlv(); if (!skip) t.program = v; return true; }
      case 0x93: {
        const int which = u8(t);
        const uint32_t to = mode ? uint32_t(last(0)) : u24(t);
        if (!skip && which < 16 && !tracks[size_t(which)].active) {
          SeqTrack& n = tracks[size_t(which)];
          n = SeqTrack{};
          n.active = true;
          n.pos = to;
        }
        return true;
      }
      case 0x94: {
        const uint32_t to = mode ? uint32_t(last(0)) : u24(t);
        if (skip) return true;
        if (measuring && to < t.pos && loopEndTick < 0) {
          auto seen = firstSeen.find({index, to});
          loopStartTick = seen != firstSeen.end() ? seen->second : 0;
          loopEndTick = ticks;
        }
        t.pos = to;
        return true;
      }
      case 0x95: {
        const uint32_t to = mode ? uint32_t(last(0)) : u24(t);
        if (!skip && t.sp < 3) {
          t.stack[size_t(t.sp++)] = t.pos;
          t.pos = to;
        }
        return true;
      }
      case 0xC0: { const int v = lastU8(); if (!skip) t.pan = v; return true; }
      case 0xC1: { const int v = lastU8(); if (!skip) t.volume = v; return true; }
      case 0xC2: lastU8(); return true;
      case 0xC3: { const int v = lastS8(); if (!skip) t.transpose = v; return true; }
      case 0xC4: { const int v = lastS8(); if (!skip) t.bend = v; return true; }
      case 0xC5: { const int v = lastU8(); if (!skip) t.bendRange = v; return true; }
      case 0xC6: { const int v = lastU8(); if (!skip) t.priority = v; return true; }
      case 0xC7: { const int v = lastU8(); if (!skip) t.noteWait = v != 0; return true; }
      case 0xC8: {
        const int v = lastU8();
        if (!skip) {
          t.tie = v != 0;
          releaseTrackNotes(index);
          t.tieChannel = -1;
        }
        return true;
      }
      case 0xC9: case 0xCE: case 0xCF: lastU8(); return true;
      case 0xCA: { const int v = lastU8(); if (!skip) t.modDepth = v; return true; }
      case 0xCB: { const int v = lastU8(); if (!skip) t.modSpeed = v; return true; }
      case 0xCC: { const int v = lastU8(); if (!skip) t.modType = v; return true; }
      case 0xCD: { const int v = lastU8(); if (!skip) t.modRange = v; return true; }
      case 0xD0: { const int v = lastU8(); if (!skip) t.attack = v; return true; }
      case 0xD1: { const int v = lastU8(); if (!skip) t.decay = v; return true; }
      case 0xD2: { const int v = lastU8(); if (!skip) t.sustain = v; return true; }
      case 0xD3: { const int v = lastU8(); if (!skip) t.release = v; return true; }
      case 0xD4: {
        const int count = lastU8();
        if (!skip && t.sp < 3) {
          t.stack[size_t(t.sp)] = t.pos;
          t.loops[size_t(t.sp)] = count;
          ++t.sp;
        }
        return true;
      }
      case 0xD5: { const int v = lastU8(); if (!skip) t.expression = v; return true; }
      case 0xD6: lastU8(); return true;
      case 0xE0: { const int v = lastS16(); if (!skip) t.modDelay = v; return true; }
      case 0xE1: { const int v = lastS16(); if (!skip) tempo = std::max(1, v); return true; }
      case 0xE3: lastS16(); return true;
      case 0xFC: {
        if (skip || t.sp == 0) return true;
        int& count = t.loops[size_t(t.sp - 1)];
        if (count == 0 || --count > 0) t.pos = t.stack[size_t(t.sp - 1)];
        else --t.sp;
        return true;
      }
      case 0xFD:
        if (!skip && t.sp > 0) t.pos = t.stack[size_t(--t.sp)];
        return true;
      case 0xFE: s16(t); return true;
      case 0xFF:
        if (skip) return true;
        releaseTrackNotes(index);
        return false;
      default:
        break;
    }
    if (cmd >= 0xB0 && cmd <= 0xBD) {
      const int var = u8(t);
      const int value = lastS16();
      if (skip) return true;
      int16_t& v = variable(index, var);
      switch (cmd) {
        case 0xB0: v = int16_t(value); break;
        case 0xB1: v = int16_t(v + value); break;
        case 0xB2: v = int16_t(v - value); break;
        case 0xB3: v = int16_t(v * value); break;
        case 0xB4: if (value) v = int16_t(v / value); break;
        case 0xB5: v = int16_t(value >= 0 ? v << value : v >> -value); break;
        case 0xB6: v = int16_t(value ? nextRandom() % (std::abs(value) + 1) : 0); break;
        case 0xB8: t.condition = v == value; break;
        case 0xB9: t.condition = v >= value; break;
        case 0xBA: t.condition = v > value; break;
        case 0xBB: t.condition = v <= value; break;
        case 0xBC: t.condition = v < value; break;
        case 0xBD: t.condition = v != value; break;
        default: break;
      }
      return true;
    }
    // An unknown byte: the sequence is not one this player reads.
    return false;
  }

  void stepSequencer() {
    for (auto& c : channels) {
      if (c.phase != Phase::Off && c.phase != Phase::Release && c.duration > 0 && --c.duration == 0) c.phase = Phase::Release;
    }
    for (int i = 0; i < 16; ++i) {
      SeqTrack& t = tracks[size_t(i)];
      if (!t.active) continue;
      if (t.wait > 0) --t.wait;
      int guard = 0;
      while (t.active && t.wait == 0 && guard++ < 10000) {
        if (measuring) firstSeen.emplace(std::make_pair(i, t.pos), ticks);
        if (!command(i)) t.active = false;
      }
      if (guard >= 10000) t.active = false;
    }
  }

  void tick() {
    ++ticks;
    for (auto& c : channels) {
      switch (c.phase) {
        case Phase::Attack:
          c.ampl = -((c.attack * -c.ampl) >> 8);
          if (c.ampl >= -128 || c.attack == 0) {
            c.ampl = 0;
            c.phase = Phase::Decay;
          }
          break;
        case Phase::Decay:
          c.ampl -= c.decay;
          if (c.ampl <= c.sustain) {
            c.ampl = c.sustain;
            c.phase = Phase::Sustain;
          }
          break;
        case Phase::Release:
          c.ampl -= c.release;
          if (c.ampl <= kAmplMin) c.phase = Phase::Off;
          break;
        default:
          break;
      }
      if (c.modDelayLeft > 0) --c.modDelayLeft;
      else if (c.track >= 0) c.modCounter = (c.modCounter + tracks[size_t(c.track)].modSpeed) & 0x7FFF;
    }
    tempoCounter += tempo;
    while (tempoCounter >= 240) {
      tempoCounter -= 240;
      stepSequencer();
    }
    bool any = false;
    for (const auto& t : tracks) any |= t.active;
    for (const auto& c : channels) any |= c.phase != Phase::Off;
    if (!any) finished = true;
    if (!measuring) refresh();
  }

  double modulation(const Channel& c, int type) const {
    if (c.track < 0 || c.modDelayLeft > 0) return 0;
    const SeqTrack& t = tracks[size_t(c.track)];
    if (t.modDepth == 0 || t.modType != type) return 0;
    return std::sin(c.modCounter * (6.283185307179586 / 256.0)) * t.modDepth * t.modRange / 128.0;
  }

  void refresh() {
    for (auto& c : channels) {
      if (c.phase == Phase::Off || c.track < 0) continue;
      const SeqTrack& t = tracks[size_t(c.track)];
      const double bend = t.bend * t.bendRange / 128.0 + modulation(c, 0);
      if (c.kind == 1) {
        c.advance = c.wave->rate * std::exp2((c.key - c.baseKey + bend) / 12.0) / SseqPlayer::kRate;
      } else {
        // PSG: an eighth of a period per step.
        c.advance = 440.0 * std::exp2((c.key - 69 + bend) / 12.0) * 8.0 / SseqPlayer::kRate;
      }
      int db = volumeDb(c.velocity) + volumeDb(t.volume) + volumeDb(t.expression) + volumeDb(sequenceVolume) + (c.ampl >> 7);
      db += int(modulation(c, 1) * 10);
      const double gain = db <= kSilenceDb ? 0.0 : std::pow(10.0, db / 200.0);
      const int pan = std::clamp(t.pan + c.instrumentPan - 64 + int(modulation(c, 2) * 64), 0, 127);
      c.gainLeft = gain * (127 - pan) / 127.0;
      c.gainRight = gain * pan / 127.0;
    }
  }

  void mix(int32_t& left, int32_t& right, int frames = 1) {
    for (auto& c : channels) {
      if (c.phase == Phase::Off || c.track < 0) continue;
      double sample = 0;
      if (c.kind == 1) {
        const Wave& w = *c.wave;
        const size_t index = size_t(c.position);
        if (index >= w.pcm.size()) {
          c.phase = Phase::Off;
          continue;
        }
        const double fraction = c.position - double(index);
        const size_t next = index + 1 < w.pcm.size() ? index + 1 : (w.loops ? w.loopStart : index);
        sample = w.pcm[index] + (w.pcm[next] - w.pcm[index]) * fraction;
        c.position += c.advance * frames;
        if (c.position >= double(w.pcm.size())) {
          if (w.loops && w.pcm.size() > w.loopStart) {
            c.position = double(w.loopStart) + std::fmod(c.position - double(w.pcm.size()), double(w.pcm.size() - w.loopStart));
          } else {
            c.phase = Phase::Off;
          }
        }
      } else if (c.kind == 2) {
        // Duty 0..6 holds high for 1..7 of the 8 steps.
        c.position += c.advance * frames;
        if (c.position >= 8.0) c.position -= 8.0 * std::floor(c.position / 8.0);
        sample = int(c.position) <= c.duty ? 0x2000 : -0x2000;
      } else {
        c.step += c.advance * frames;
        while (c.step >= 1.0) {
          c.step -= 1.0;
          c.lfsr = (c.lfsr & 1) ? ((c.lfsr >> 1) ^ 0x6000) : (c.lfsr >> 1);
        }
        sample = (c.lfsr & 1) ? 0x2000 : -0x2000;
      }
      left += int32_t(sample * c.gainLeft);
      right += int32_t(sample * c.gainRight);
    }
  }

  bool load(std::shared_ptr<Source> source, int sequence) {
    sdat.source = std::move(source);
    if (!sdat.load()) return false;
    const uint32_t seq = sdat.entry(0, uint32_t(sequence));
    if (seq == 0) return false;
    const uint16_t sseqFile = sdat.info.u16(seq);
    const uint16_t bankId = sdat.info.u16(seq + 4);
    sequenceVolume = sdat.info.u8(seq + 6);
    if (!sdat.file(sseqFile, sseq) || sseq.data.size() < 0x1C || std::memcmp(sseq.data.data(), "SSEQ", 4) != 0) return false;
    dataStart = sseq.u32(0x18);
    const uint32_t bankEntry = sdat.entry(2, bankId);
    if (bankEntry == 0 || !sdat.file(sdat.info.u16(bankEntry), bank)) return false;
    for (int i = 0; i < 4; ++i) {
      const uint16_t arc = sdat.info.u16(bankEntry + 4 + i * 2);
      if (arc == 0xFFFF) continue;
      const uint32_t arcEntry = sdat.entry(3, arc);
      if (arcEntry) sdat.file(sdat.info.u16(arcEntry), swars[size_t(i)]);
    }
    return true;
  }
};

SseqPlayer::SseqPlayer(std::shared_ptr<Source> sdat, int sequence, int loops, double fadeSeconds) : state_(std::make_unique<State>()) {
  state_->ok = state_->load(std::move(sdat), sequence);
  if (!state_->ok || loops <= 0) return;
  int64_t length = 0, loopStart = 0, loopEnd = 0;
  {
    SseqPlayer probe(state_->sdat.source, sequence, 0, 0);
    probe.measure(length, loopStart, loopEnd);
  }
  if (loopEnd > loopStart && loopStart >= 0) {
    state_->fadeSamples = int64_t(fadeSeconds * kRate);
    state_->fadeFrom = loopEnd + (loopEnd - loopStart) * (loops - 1);
    state_->stopAt = state_->fadeFrom + state_->fadeSamples;
  } else {
    state_->stopAt = length > 0 ? length : -1;
  }
}

SseqPlayer::~SseqPlayer() = default;

bool SseqPlayer::ok() const { return state_->ok; }

int64_t SseqPlayer::position() const { return state_->produced; }

void SseqPlayer::seek(int64_t sample) {
  State& s = *state_;
  if (!s.ok) return;
  if (sample < s.produced) static_cast<SseqPlayback&>(s) = SseqPlayback{};
  seekSequence(s, sample, s.tickClock, kSamplesPerTick, &State::tick);
}

void SseqPlayer::measure(int64_t& length, int64_t& loopStart, int64_t& loopEnd) {
  State& s = *state_;
  length = loopStart = loopEnd = -1;
  if (!s.ok) return;
  s.measuring = true;
  const int64_t limit = int64_t(20 * 60 * kRate / kSamplesPerTick);
  while (!s.finished && s.loopEndTick < 0 && s.ticks < limit) s.tick();
  if (s.loopEndTick >= 0) {
    loopStart = int64_t(s.loopStartTick * kSamplesPerTick);
    loopEnd = int64_t(s.loopEndTick * kSamplesPerTick);
    length = loopEnd;
  } else if (s.finished) {
    length = int64_t(s.ticks * kSamplesPerTick);
  }
}

int SseqPlayer::render(int16_t* stereo, int frames) {
  State& s = *state_;
  if (!s.ok) return 0;
  int written = 0;
  while (written < frames) {
    if (s.stopAt >= 0 && s.produced >= s.stopAt) break;
    if (s.finished && s.stopAt < 0) break;
    while (s.tickClock <= 0) {
      s.tick();
      s.tickClock += kSamplesPerTick;
    }
    s.tickClock -= 1;
    int32_t left = 0, right = 0;
    s.mix(left, right);
    double gain = 0.55;
    if (s.fadeFrom >= 0 && s.produced > s.fadeFrom && s.fadeSamples > 0) {
      gain *= std::max(0.0, 1.0 - double(s.produced - s.fadeFrom) / double(s.fadeSamples));
    }
    stereo[written * 2] = int16_t(std::clamp(int32_t(left * gain), -32768, 32767));
    stereo[written * 2 + 1] = int16_t(std::clamp(int32_t(right * gain), -32768, 32767));
    ++s.produced;
    ++written;
  }
  return written;
}

} // namespace gamemusic
