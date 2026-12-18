#include "gba_mp2k.h"
#include "sequence_seek.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <map>

namespace gamemusic {

namespace {

constexpr uint32_t kBase = 0x08000000;
constexpr double kFrameRate = 59.7275;
constexpr double kSamplesPerFrame = Mp2kPlayer::kRate / kFrameRate;
const uint8_t kLengths[49] = {0,  1,  2,  3,  4,  5,  6,  7,  8,  9,  10, 11, 12, 13, 14, 15, 16,
                              17, 18, 19, 20, 21, 22, 23, 24, 28, 30, 32, 36, 40, 42, 44, 48, 52,
                              54, 56, 60, 64, 66, 68, 72, 76, 78, 80, 84, 88, 90, 92, 96};

struct Image {
  std::vector<uint8_t> data;
  bool pointer(uint32_t p) const { return p >= kBase && p - kBase < data.size(); }
  uint32_t at(uint32_t p) const { return p - kBase; }
  uint8_t u8(uint32_t o) const { return o < data.size() ? data[o] : 0; }
  uint32_t u32(uint32_t o) const { return o + 4 <= data.size() ? le32(data.data() + o) : 0; }

  bool load(Source& source) {
    if (source.size() < 0x200 || source.size() > (32 << 20)) return false;
    data.resize(size_t(source.size()));
    return source.read(0, data.data(), data.size()) && data[0xB2] == 0x96;
  }

  bool song(uint32_t p, bool allowEmpty) const {
    if (!pointer(p) || (p & 3)) return false;
    const uint32_t o = at(p);
    if (o + 8 > data.size()) return false;
    const uint8_t tracks = data[o];
    if (tracks > 16) return false;
    if (tracks == 0) return allowEmpty;
    if (!pointer(u32(o + 4)) || o + 8 + tracks * 4u > data.size()) return false;
    for (uint32_t i = 0; i < tracks; ++i) {
      const uint32_t track = u32(o + 8 + i * 4);
      if (!pointer(track) || u8(at(track)) < 0x80) return false;
    }
    return true;
  }
};

struct Voice {
  int type = 0, key = 60, pan = 0;
  uint32_t data = 0;
  int attack = 255, decay = 0, sustain = 255, release = 0;
  bool drum = false;
};

bool voiceAt(const Image& rom, uint32_t group, int program, int key, Voice& out, int depth = 0) {
  if (depth > 2 || !rom.pointer(group) || program < 0 || program > 127) return false;
  const uint32_t o = rom.at(group) + uint32_t(program) * 12;
  if (o + 12 > rom.data.size()) return false;
  const int type = rom.u8(o);
  if (type == 0x40) {
    const uint32_t map = rom.u32(o + 8);
    if (!rom.pointer(map)) return false;
    return voiceAt(rom, rom.u32(o + 4), rom.u8(rom.at(map) + uint32_t(key & 0x7F)), key, out, depth + 1);
  }
  if (type == 0x80) {
    if (!voiceAt(rom, rom.u32(o + 4), key, key, out, depth + 1)) return false;
    out.drum = true;
    return true;
  }
  out.type = type;
  out.key = rom.u8(o + 1);
  const int pan = rom.u8(o + 3);
  out.pan = pan & 0x80 ? (pan & 0x7F) - 64 : 0;
  out.data = rom.u32(o + 4);
  out.attack = rom.u8(o + 8);
  out.decay = rom.u8(o + 9);
  out.sustain = rom.u8(o + 10);
  out.release = rom.u8(o + 11);
  return true;
}

enum class Phase { Off, Attack, Decay, Sustain, Release };

struct Channel {
  Phase phase = Phase::Off;
  int kind = 0;  // 0 DirectSound, 1-2 square, 3 wave, 4 noise
  uint32_t sample = 0, length = 0, loopStart = 0;
  bool loops = false, fixed = false;
  double baseRate = 0, position = 0;
  int track = -1, key = 60, velocity = 127, voicePan = 0;
  int gate = 0;
  int env = 0, attack = 255, decay = 0, sustain = 255, release = 0;
  int duty = 2;
  uint32_t wave = 0, lfsr = 0x7FFF;
  uint32_t age = 0;
  // Pitch and level as of the last frame: the engine updates them at 60 Hz, not per sample.
  double advance = 0, gainLeft = 0, gainRight = 0;
};

struct SongTrack {
  bool active = false;
  uint32_t pos = 0;
  std::array<uint32_t, 3> returns{};
  int depth = 0;
  int wait = 0, last = 0;
  int key = 60, velocity = 127, voice = 0;
  int volume = 100, pan = 0, bend = 0, bendRange = 2, keyShift = 0, tune = 0;
  int lfoSpeed = 22, lfoDelay = 0, mod = 0, modType = 0, lfoPhase = 0, lfoWait = 0;
  int repeat = 0;
};

} // namespace

std::vector<uint32_t> mp2kSongs(Source& source) {
  Image rom;
  std::vector<uint32_t> songs;
  if (!rom.load(source)) return songs;
  uint32_t bestStart = 0, bestCount = 0, bestValid = 0;
  for (uint32_t o = 0; o + 8 <= rom.data.size(); o += 4) {
    if (!rom.song(rom.u32(o), false)) continue;
    uint32_t j = o, valid = 0;
    while (j + 8 <= rom.data.size() && rom.song(rom.u32(j), true)) {
      if (rom.u8(rom.at(rom.u32(j))) != 0) ++valid;
      j += 8;
    }
    if (valid > bestValid) {
      bestValid = valid;
      bestStart = o;
      bestCount = (j - o) / 8;
    }
    o = std::max(o, j - 4);
  }
  if (bestValid < 2) return songs;
  for (uint32_t i = 0; i < bestCount; ++i) songs.push_back(rom.u32(bestStart + i * 8));
  return songs;
}

struct Mp2kPlayback {
  std::vector<SongTrack> tracks;
  std::array<Channel, 16> channels;
  int tempo = 150, tempoCounter = 0;
  double frameClock = 0;
  int64_t produced = 0;
  uint32_t ages = 0;
  bool finished = false;
};

struct Mp2kPlayer::State : Mp2kPlayback {
  Image rom;
  uint32_t header = 0, group = 0;
  int64_t stopAt = -1, fadeFrom = -1, fadeSamples = 0;
  bool ok = false;
  bool measuring = false;
  int64_t frames = 0, loopStartFrame = -1, loopEndFrame = -1;
  std::map<std::pair<size_t, uint32_t>, int64_t> firstSeen;

  bool load(std::shared_ptr<Source> source, uint32_t song) {
    if (!rom.load(*source) || !rom.song(song, false)) return false;
    header = rom.at(song);
    group = rom.u32(header + 4);
    startTracks();
    return true;
  }

  void startTracks() {
    tracks.resize(rom.u8(header));
    for (size_t i = 0; i < tracks.size(); ++i) {
      tracks[i].active = true;
      tracks[i].pos = rom.at(rom.u32(header + 8 + uint32_t(i) * 4));
    }
  }

  int allocate(int kind) {
    if (kind != 0) return 11 + kind;
    int chosen = -1;
    for (int i = 0; i < 12; ++i) {
      const Channel& c = channels[size_t(i)];
      if (c.phase == Phase::Off) return i;
      if (chosen < 0 || (c.phase == Phase::Release && channels[size_t(chosen)].phase != Phase::Release) ||
          ((c.phase == Phase::Release) == (channels[size_t(chosen)].phase == Phase::Release) && c.age < channels[size_t(chosen)].age)) {
        chosen = i;
      }
    }
    return chosen;
  }

  void noteOn(size_t index, int key, int velocity, int gate) {
    SongTrack& t = tracks[index];
    Voice v;
    if (!voiceAt(rom, group, t.voice, key, v)) return;
    const int kind = v.type & 0x07;
    const int slotKind = kind == 0 ? 0 : std::min(kind, 4);
    const int slot = allocate(slotKind);
    if (slot < 0) return;
    Channel& c = channels[size_t(slot)];
    c = Channel{};
    c.kind = slotKind;
    c.track = int(index);
    c.key = v.drum ? v.key : key;
    c.velocity = velocity;
    c.voicePan = v.pan;
    c.gate = gate;
    c.attack = v.attack;
    c.decay = v.decay;
    c.sustain = v.sustain;
    c.release = v.release;
    c.age = ++ages;
    if (slotKind == 0) {
      if (!rom.pointer(v.data)) return;
      const uint32_t o = rom.at(v.data);
      if (o + 16 > rom.data.size()) return;
      c.loops = (rom.u8(o + 3) & 0x40) != 0;
      c.baseRate = rom.u32(o + 4) / 1024.0;
      c.loopStart = rom.u32(o + 8);
      c.length = std::min<uint32_t>(rom.u32(o + 12), uint32_t(rom.data.size() - o - 16));
      c.sample = o + 16;
      c.fixed = (v.type & 0x08) != 0;
      if (c.length == 0 || c.baseRate <= 0) return;
      c.loopStart = std::min(c.loopStart, c.length - 1);
    } else {
      c.duty = int(v.data & 3);
      c.wave = rom.pointer(v.data) ? rom.at(v.data) : 0;
      // CGB envelopes count in 0..15 steps per frame: scaled here onto the DirectSound 0..255 range.
      c.attack = v.attack == 0 ? 255 : std::max(1, 255 / (v.attack * 4));
      c.decay = v.decay;
      c.sustain = std::min(255, v.sustain * 17);
      c.release = v.release;
    }
    c.phase = Phase::Attack;
  }

  void releaseNotes(size_t index, int key) {
    for (auto& c : channels) {
      if (c.track == int(index) && c.phase != Phase::Off && c.phase != Phase::Release && (key < 0 || c.key == key || c.gate < 0)) {
        c.phase = Phase::Release;
      }
    }
  }

  bool step(size_t index) {
    SongTrack& t = tracks[index];
    uint8_t cmd = rom.u8(t.pos);
    if (cmd >= 0x80) ++t.pos;
    else cmd = uint8_t(t.last);
    auto arg = [&]() { return rom.u8(t.pos++); };
    auto pointerArg = [&]() {
      const uint32_t p = rom.u32(t.pos);
      t.pos += 4;
      return rom.pointer(p) ? rom.at(p) : 0u;
    };
    if (cmd >= 0x80 && cmd <= 0xB0) {
      t.wait = kLengths[cmd - 0x80];
      return true;
    }
    if (cmd >= 0xBD) t.last = cmd;
    if (cmd >= 0xCF) {
      if (rom.u8(t.pos) < 0x80) {
        t.key = arg();
        if (rom.u8(t.pos) < 0x80) {
          t.velocity = arg();
          if (rom.u8(t.pos) < 0x80) arg();
        }
      }
      const int length = cmd == 0xCF ? -1 : kLengths[cmd - 0xCF];
      noteOn(index, std::clamp(t.key + t.keyShift, 0, 127), t.velocity, length);
      return true;
    }
    switch (cmd) {
      case 0xB1:
        releaseNotes(index, -1);
        return false;
      case 0xB2: {
        const uint32_t to = pointerArg();
        if (measuring && to < t.pos && loopEndFrame < 0) {
          auto seen = firstSeen.find({index, to});
          loopStartFrame = seen != firstSeen.end() ? seen->second : 0;
          loopEndFrame = frames;
        }
        if (to) t.pos = to;
        else return false;
        return true;
      }
      case 0xB3: {
        const uint32_t to = pointerArg();
        if (to && t.depth < 3) {
          t.returns[size_t(t.depth++)] = t.pos;
          t.pos = to;
        }
        return true;
      }
      case 0xB4:
        if (t.depth > 0) t.pos = t.returns[size_t(--t.depth)];
        return true;
      case 0xB5: {
        const int count = arg();
        const uint32_t to = pointerArg();
        if (count == 0 || ++t.repeat < count) {
          if (to) t.pos = to;
        } else {
          t.repeat = 0;
        }
        return true;
      }
      case 0xB9: t.pos += 3; return true;
      case 0xBA: arg(); return true;
      case 0xBB: tempo = std::max(1, arg() * 2); return true;
      case 0xBC: t.keyShift = int8_t(arg()); return true;
      case 0xBD: t.voice = arg(); return true;
      case 0xBE: t.volume = arg(); return true;
      case 0xBF: t.pan = arg() - 64; return true;
      case 0xC0: t.bend = arg() - 64; return true;
      case 0xC1: t.bendRange = arg(); return true;
      case 0xC2: t.lfoSpeed = arg(); return true;
      case 0xC3: t.lfoDelay = arg(); return true;
      case 0xC4: t.mod = arg(); return true;
      case 0xC5: t.modType = arg(); return true;
      case 0xC8: t.tune = arg() - 64; return true;
      case 0xCD: t.pos += 2; return true;
      case 0xCE: {
        const int key = rom.u8(t.pos) < 0x80 ? arg() : -1;
        releaseNotes(index, key >= 0 ? std::clamp(key + t.keyShift, 0, 127) : -1);
        return true;
      }
      default:
        return false;
    }
  }

  void tick() {
    for (auto& c : channels) {
      if (c.phase != Phase::Off && c.phase != Phase::Release && c.gate > 0 && --c.gate == 0) c.phase = Phase::Release;
    }
    for (size_t i = 0; i < tracks.size(); ++i) {
      SongTrack& t = tracks[i];
      if (!t.active) continue;
      if (t.wait > 0) --t.wait;
      int guard = 0;
      while (t.active && t.wait == 0 && guard++ < 10000) {
        if (measuring) firstSeen.emplace(std::make_pair(i, t.pos), frames);
        if (!step(i)) t.active = false;
      }
      if (guard >= 10000) t.active = false;
    }
  }

  void frame() {
    ++frames;
    for (auto& c : channels) {
      switch (c.phase) {
        case Phase::Attack:
          c.env = std::min(255, c.env + c.attack);
          if (c.env >= 255) c.phase = Phase::Decay;
          break;
        case Phase::Decay:
          c.env = c.kind == 0 ? c.env * c.decay / 256 : std::max(0, c.env - (c.decay ? 17 / std::max(1, c.decay) + 1 : 255));
          if (c.env <= c.sustain) {
            c.env = c.sustain;
            c.phase = Phase::Sustain;
          }
          break;
        case Phase::Release:
          c.env = c.kind == 0 ? c.env * c.release / 256 : std::max(0, c.env - (c.release ? 17 / std::max(1, c.release) + 1 : 255));
          if (c.env <= 0) c.phase = Phase::Off;
          break;
        default:
          break;
      }
    }
    for (auto& t : tracks) {
      if (t.mod == 0) continue;
      if (t.lfoWait < t.lfoDelay) ++t.lfoWait;
      else t.lfoPhase = (t.lfoPhase + t.lfoSpeed) & 0xFF;
    }
    tempoCounter += tempo;
    while (tempoCounter >= 150) {
      tempoCounter -= 150;
      tick();
    }
    bool any = false;
    for (const auto& t : tracks) any |= t.active;
    for (const auto& c : channels) any |= c.phase != Phase::Off;
    if (!any) finished = true;
    if (!measuring) refresh();
  }

  void refresh() {
    for (auto& c : channels) {
      if (c.phase == Phase::Off || c.track < 0) continue;
      const SongTrack& t = tracks[size_t(c.track)];
      double vibrato = 0;
      if (t.mod && t.modType == 0) vibrato = std::sin(t.lfoPhase * (6.283185307179586 / 256.0)) * t.mod / 32.0;
      const double semitones = c.key - 60 + (t.bend * t.bendRange) / 64.0 + t.tune / 64.0 + vibrato;
      if (c.kind == 0) {
        c.advance = (c.fixed ? c.baseRate : c.baseRate * std::exp2(semitones / 12.0)) / Mp2kPlayer::kRate;
      } else {
        const double frequency = 261.6255653 * std::exp2(semitones / 12.0);
        c.advance = frequency * (c.kind == 3 ? 32.0 : 8.0) / Mp2kPlayer::kRate;
      }
      const double volume = (c.env / 255.0) * (c.velocity / 127.0) * (t.volume / 127.0);
      const int pan = std::clamp(t.pan + c.voicePan, -64, 63);
      c.gainLeft = volume * (64 - pan) / 128.0;
      c.gainRight = volume * (64 + pan) / 128.0;
    }
  }

  void mix(int32_t& left, int32_t& right, int frames = 1) {
    static const int highSteps[4] = {1, 2, 4, 6};
    for (auto& c : channels) {
      if (c.phase == Phase::Off || c.track < 0) continue;
      double sample = 0;
      if (c.kind == 0) {
        const uint32_t i = uint32_t(c.position);
        if (i >= c.length) {
          c.phase = Phase::Off;
          continue;
        }
        const double fraction = c.position - i;
        const uint32_t next = i + 1 < c.length ? i + 1 : (c.loops ? c.loopStart : i);
        const double a = int8_t(rom.u8(c.sample + i)), b = int8_t(rom.u8(c.sample + next));
        sample = (a + (b - a) * fraction) * 256.0;
        c.position += c.advance * frames;
        if (c.position >= c.length) {
          if (c.loops && c.length > c.loopStart) c.position = c.loopStart + std::fmod(c.position - c.length, double(c.length - c.loopStart));
          else c.phase = Phase::Off;
        }
      } else if (c.kind <= 2) {
        c.position += c.advance * frames;
        if (c.position >= 8.0) c.position -= 8.0 * std::floor(c.position / 8.0);
        sample = int(c.position) < highSteps[c.duty & 3] ? 0x1800 : -0x1800;
      } else if (c.kind == 3) {
        c.position += c.advance * frames;
        if (c.position >= 32.0) c.position -= 32.0 * std::floor(c.position / 32.0);
        const int nibbleIndex = int(c.position);
        const uint8_t byte = rom.u8(c.wave + uint32_t(nibbleIndex / 2));
        sample = ((nibbleIndex & 1 ? byte & 0xF : byte >> 4) - 8) * 0x300;
      } else {
        c.position += c.advance * frames;
        while (c.position >= 1.0) {
          c.position -= 1.0;
          c.lfsr = (c.lfsr & 1) ? ((c.lfsr >> 1) ^ 0x6000) : (c.lfsr >> 1);
        }
        sample = (c.lfsr & 1) ? 0x1800 : -0x1800;
      }
      left += int32_t(sample * c.gainLeft);
      right += int32_t(sample * c.gainRight);
    }
  }
};

Mp2kPlayer::Mp2kPlayer(std::shared_ptr<Source> rom, uint32_t songHeader, int loops, double fadeSeconds)
    : state_(std::make_unique<State>()) {
  state_->ok = state_->load(rom, songHeader);
  if (!state_->ok || loops <= 0) return;
  int64_t length = 0, loopStart = 0, loopEnd = 0;
  {
    Mp2kPlayer probe(rom, songHeader, 0, 0);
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

Mp2kPlayer::~Mp2kPlayer() = default;

bool Mp2kPlayer::ok() const { return state_->ok; }

int64_t Mp2kPlayer::position() const { return state_->produced; }

void Mp2kPlayer::seek(int64_t sample) {
  State& s = *state_;
  if (!s.ok) return;
  if (sample < s.produced) {
    static_cast<Mp2kPlayback&>(s) = Mp2kPlayback{};
    s.startTracks();
  }
  seekSequence(s, sample, s.frameClock, kSamplesPerFrame, &State::frame);
}

void Mp2kPlayer::measure(int64_t& length, int64_t& loopStart, int64_t& loopEnd) {
  State& s = *state_;
  length = loopStart = loopEnd = -1;
  if (!s.ok) return;
  s.measuring = true;
  const int64_t limit = int64_t(20 * 60 * kFrameRate);
  while (!s.finished && s.loopEndFrame < 0 && s.frames < limit) s.frame();
  if (s.loopEndFrame >= 0) {
    loopStart = int64_t(s.loopStartFrame * kSamplesPerFrame);
    loopEnd = int64_t(s.loopEndFrame * kSamplesPerFrame);
    length = loopEnd;
  } else if (s.finished) {
    length = int64_t(s.frames * kSamplesPerFrame);
  }
}

int Mp2kPlayer::render(int16_t* stereo, int frames) {
  State& s = *state_;
  if (!s.ok) return 0;
  int written = 0;
  while (written < frames) {
    if (s.stopAt >= 0 && s.produced >= s.stopAt) break;
    if (s.finished && s.stopAt < 0) break;
    while (s.frameClock <= 0) {
      s.frame();
      s.frameClock += kSamplesPerFrame;
    }
    s.frameClock -= 1;
    int32_t left = 0, right = 0;
    s.mix(left, right);
    double gain = 1.3;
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
