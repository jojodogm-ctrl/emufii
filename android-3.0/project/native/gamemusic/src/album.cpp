#include "gamemusic/gamemusic.h"
#include "at3.h"
#include "gba_mp2k.h"
#include "internal.h"
#include "loudness.h"
#include "nds_sseq.h"

#include <algorithm>
#include <cmath>
#include <cctype>
#include <cstring>

extern "C" {
#include "libvgmstream.h"
}

namespace gamemusic {

namespace {

struct FileData {
  Container* container;
  std::shared_ptr<Source> source;
  std::string name;
};

libstreamfile_t* openEntry(Container* container, const Entry& entry);

int readFile(void* user, uint8_t* destination, int64_t offset, int length) {
  auto* data = static_cast<FileData*>(user);
  const int64_t size = data->source->size();
  if (offset < 0 || offset >= size || length <= 0) return 0;
  const int count = int(std::min<int64_t>(length, size - offset));
  return data->source->read(offset, destination, size_t(count)) ? count : 0;
}

int64_t fileSize(void* user) { return static_cast<FileData*>(user)->source->size(); }

const char* fileName(void* user) { return static_cast<FileData*>(user)->name.c_str(); }

// vgmstream opens companions (headers next to bodies, .sch next to .str) by name next to the current file.
libstreamfile_t* openSibling(void* user, const char* filename) {
  auto* data = static_cast<FileData*>(user);
  const Entry* entry = data->container->find(filename ? filename : "");
  return entry ? openEntry(data->container, *entry) : nullptr;
}

void closeFile(libstreamfile_t* file) {
  delete static_cast<FileData*>(file->user_data);
  delete file;
}

libstreamfile_t* openEntry(Container* container, const Entry& entry) {
  auto source = container->open(entry);
  if (!source) return nullptr;
  auto* file = new libstreamfile_t{};
  file->user_data = new FileData{container, std::move(source), entry.path};
  file->read = readFile;
  file->get_size = fileSize;
  file->get_name = fileName;
  file->open = openSibling;
  file->close = closeFile;
  return file;
}

libstreamfile_t* openBuffered(Container& container, const Entry& entry) {
  libstreamfile_t* raw = openEntry(&container, entry);
  if (!raw) return nullptr;
  libstreamfile_t* buffered = libstreamfile_open_buffered(raw);
  if (!buffered) libstreamfile_close(raw);
  return buffered;
}

std::string lower(std::string text) {
  for (char& c : text) c = char(std::tolower(static_cast<unsigned char>(c)));
  return text;
}

std::string baseName(const std::string& path) {
  const size_t slash = path.find_last_of('/');
  std::string name = slash == std::string::npos ? path : path.substr(slash + 1);
  const size_t dot = name.find_last_of('.');
  return dot == std::string::npos || dot == 0 ? name : name.substr(0, dot);
}

bool endsWith(const std::string& text, const char* suffix) {
  const size_t n = std::strlen(suffix);
  return text.size() >= n && lower(text.substr(text.size() - n)) == suffix;
}

bool soundEffectName(const std::string& path) {
  std::string name = lower(baseName(path));
  // Placeholders games leave in their banks: silent or a stub, never a song.
  if (name.find("dummy") != std::string::npos || name.find("silent") != std::string::npos) return true;
  if (name.rfind("seq_", 0) == 0) name = name.substr(4);
  for (const char* prefix : {"sfx", "voice", "vo_", "snd_se", "jingle_se", "env_", "amb_", "ambience", "ambient", "bootsound"}) {
    if (name.rfind(prefix, 0) == 0) return true;
  }
  // se_, se-, se00: a sound effect bank, not a song that happens to start with "se".
  return name.size() > 2 && name[0] == 's' && name[1] == 'e' &&
         (name[2] == '_' || name[2] == '-' || std::isdigit(static_cast<unsigned char>(name[2])));
}

libvgmstream_config_t config(bool loopForever) {
  libvgmstream_config_t cfg{};
  cfg.allow_play_forever = loopForever;
  cfg.play_forever = loopForever;
  cfg.loop_count = 2;
  cfg.fade_time = 8;
  cfg.auto_downmix_channels = 2;
  cfg.force_sfmt = LIBVGMSTREAM_SFMT_PCM16;
  return cfg;
}

// What the player shows and plays: a loop twice then an 8 s fade, or the stream once. Under 40 s it is a fanfare.
double playSeconds(const Track& t) {
  if (t.sampleRate <= 0) return 0;
  return t.loops ? double(t.loopEnd + (t.loopEnd - t.loopStart)) / t.sampleRate + 8 : double(t.samples) / t.sampleRate;
}
constexpr double kMinPlaySeconds = 40;
// The app's music level, the jingles' as well; quieter tracks are raised, never past 1 dB under full scale.
constexpr double kTargetLufs = -16;
constexpr int kMaxSubsongs = 2000;

struct ScdStream {
  uint32_t codec;
  int64_t offset, size, loopStart, loopEnd;
};

std::vector<ScdStream> scdStreams(Container& container, const Entry& entry, int limit = kMaxSubsongs) {
  if (!endsWith(entry.path, ".scd")) return {};
  auto file = container.open(entry);
  uint8_t header[32];
  if (!file || !file->read(0, header, sizeof header) || std::memcmp(header, "SEDBSSCF", 8) ||
      header[12] > 1 || header[13] != 4) return {};
  const bool big = header[12] == 1;
  auto u16 = [big](const uint8_t* p) { return big ? (p[0] << 8) | p[1] : le16(p); };
  const auto u32 = big ? be32 : le32;
  const int table = u16(header + 14);
  const uint32_t version = u32(header + 8);
  if (version < 2 || version > 4 || table < 16 || !file->read(table, header, sizeof header)) return {};
  const int count = u16(header + 4);
  const uint32_t index = u32(header + 12);
  if (count < 1 || count > 32767 || index + 4LL * count > file->size()) return {};
  std::vector<uint8_t> offsets(count * 4);
  if (!file->read(index, offsets.data(), offsets.size())) return {};
  std::vector<ScdStream> streams;
  for (int i = 0; i < count && int(streams.size()) < limit; ++i) {
    const uint32_t pos = u32(offsets.data() + 4 * i);
    if (!file->read(pos, header, sizeof header)) return {};
    const uint32_t codec = u32(header + 12);
    if (codec == UINT32_MAX) continue;
    streams.push_back({codec, pos + 32LL + u32(header + 24), u32(header), u32(header + 16), u32(header + 20)});
  }
  return streams;
}

#ifdef GAMEMUSIC_ATRAC
std::shared_ptr<Source> openAt3(Container& container, const Entry& entry, const ScdStream* stream, At3Info& info) {
  auto file = container.open(entry);
  if (file && stream) file = slice(file, stream->offset, stream->size);
  if (!file || !at3Info(*file, info)) return {};
  if (stream) {
    info.loopStart = info.loopEnd = -1;
    if (stream->loopStart < stream->loopEnd && stream->loopEnd < info.samples) {
      info.loopStart = stream->loopStart;
      info.loopEnd = stream->loopEnd + 1;  // SCD includes the last sample in the loop.
    }
  }
  return file;
}

void addAt3(Container& container, const Entry& entry, std::vector<Track>& tracks,
            const ScdStream* stream = nullptr, int subsong = 0) {
  At3Info info;
  if (!openAt3(container, entry, stream, info)) return;
  Track track;
  track.file = entry.path;
  track.subsong = subsong;
  track.title = baseName(entry.path);
  track.sampleRate = info.rate;
  track.channels = info.channels;
  track.samples = info.samples;
  track.loops = info.loopEnd > info.loopStart && info.loopStart >= 0;
  track.loopStart = info.loopStart;
  track.loopEnd = info.loopEnd;
  track.codec = info.plus ? "ATRAC3plus" : "ATRAC3";
  if (playSeconds(track) >= kMinPlaySeconds) tracks.push_back(track);
}
#endif

// vgmstream only reports a bank's size after it opens a playable subsong.
int bankLimit(Container& container, const Entry& entry) {
  const bool awb = endsWith(entry.path, ".awb") || endsWith(entry.path, ".afs2") || endsWith(entry.path, ".awx");
  const bool nus = endsWith(entry.path, ".nus3bank") || endsWith(entry.path, ".nub2");
  if (!awb && !nus) return 0;
  auto file = container.open(entry);
  uint8_t header[24];
  if (!file || !file->read(0, header, sizeof header)) return 0;
  const int64_t size = file->size();
  if (awb && std::memcmp(header, "AFS2", 4) == 0) {
    const unsigned offset = header[5], id = le16(header + 6);
    if ((offset != 2 && offset != 4) || id < 2 || !le16(header + 12)) return 0;
    const uint32_t count = le32(header + 8);
    return count <= (size - 16 - offset) / (id + offset) ? std::min<uint32_t>(count, kMaxSubsongs) : 0;
  }
  if (nus && std::memcmp(header, "NUS3", 4) == 0 && std::memcmp(header + 8, "BANKTOC ", 8) == 0) {
    const uint32_t chunks = le32(header + 20);
    int64_t pos = 20LL + le32(header + 16);
    if (chunks > kMaxSubsongs || pos < 24 + 8 * chunks || pos > size) return 0;
    for (uint32_t i = 0; i < chunks; ++i) {
      uint8_t chunk[8];
      if (!file->read(24 + 8 * i, chunk, sizeof chunk)) return 0;
      const uint32_t bytes = le32(chunk + 4);
      if (pos + 8 + bytes > size) return 0;
      if (std::memcmp(chunk, "TONE", 4) == 0) {
        uint8_t tone[12];
        if (bytes < 4 || !file->read(pos, tone, sizeof tone) || std::memcmp(tone, chunk, sizeof chunk)) return 0;
        const uint32_t count = le32(tone + 8);
        return count <= (bytes - 4) / 8 ? std::min<uint32_t>(count, kMaxSubsongs) : 0;
      }
      pos += 8LL + bytes;
    }
  }
  return 0;
}

} // namespace

namespace {

void addSequences(Container& container, const Entry& entry, std::vector<Track>& tracks) {
  auto source = container.open(entry);
  if (!source) return;
  std::vector<std::pair<int, int>> seen;
  for (const SdatSequence& seq : sdatSequences(*source)) {
    if (soundEffectName(seq.name)) continue;
    if (std::find(seen.begin(), seen.end(), std::make_pair(seq.file, seq.bank)) != seen.end()) continue;
    seen.emplace_back(seq.file, seq.bank);
    int64_t length = 0, loopStart = 0, loopEnd = 0;
    SseqPlayer(source, seq.index, 0, 0).measure(length, loopStart, loopEnd);
    Track track;
    track.file = entry.path;
    track.subsong = seq.index + 1;
    track.title = seq.name;
    track.sampleRate = SseqPlayer::kRate;
    track.samples = length;
    track.loops = loopEnd > loopStart && loopStart >= 0;
    track.loopStart = loopStart;
    track.loopEnd = loopEnd;
    track.codec = "NDS sequence";
    if (playSeconds(track) >= kMinPlaySeconds) tracks.push_back(track);
  }
}

void addSongs(Container& container, const Entry& entry, std::vector<Track>& tracks) {
  auto source = container.open(entry);
  if (!source) return;
  const auto songs = mp2kSongs(*source);
  for (size_t i = 0; i < songs.size(); ++i) {
    int64_t length = 0, loopStart = 0, loopEnd = 0;
    Mp2kPlayer(source, songs[i], 0, 0).measure(length, loopStart, loopEnd);
    Track track;
    track.file = entry.path;
    track.subsong = int(i) + 1;
    track.title = "Song " + std::to_string(i + 1);
    track.sampleRate = Mp2kPlayer::kRate;
    track.samples = length;
    track.loops = loopEnd > loopStart && loopStart >= 0;
    track.loopStart = loopStart;
    track.loopEnd = loopEnd;
    track.codec = "GBA MP2K";
    if (playSeconds(track) >= kMinPlaySeconds) tracks.push_back(track);
  }
}

} // namespace

namespace {

// Plays a track's first 30 s into a loudness meter: silence leaves the album, the rest gets its gain.
bool measure(Container& container, Track& track) {
  Player player(container, track, false);
  if (!player.ok()) return false;
  LoudnessMeter meter(player.sampleRate());
  std::vector<int16_t> block(2 * 4096);
  int64_t left = int64_t(player.sampleRate()) * 30;
  while (left > 0) {
    const int frames = player.render(block.data(), int(std::min<int64_t>(4096, left)));
    if (frames <= 0) break;
    meter.add(block.data(), frames);
    left -= frames;
  }
  const double lufs = meter.lufs();
  if (std::isnan(lufs) || lufs < -60 || meter.peak() < 0.003) return false;
  const double raise = std::pow(10.0, (kTargetLufs - lufs) / 20.0);
  const double ceiling = std::pow(10.0, -1.0 / 20.0) / meter.peak();
  track.gain = float(std::min({raise, ceiling, 8.0}));
  return true;
}

} // namespace

std::vector<Track> scanAlbum(Container& container) {
  libvgmstream_set_log(LIBVGMSTREAM_LOG_LEVEL_NONE, nullptr);
  libvgmstream_valid_t valid{};
  // CD-DA tracks come out as .wav, a format vgmstream counts as common.
  valid.accept_common = true;
  std::vector<Track> tracks;
#ifdef _WIN32
  const bool wii = std::strcmp(container.format(), "Wii") == 0;
#endif
  for (const Entry& entry : container.files()) {
    if (endsWith(entry.path, ".sdat")) {
      addSequences(container, entry, tracks);
      continue;
    }
    if (endsWith(entry.path, ".gba")) {
      addSongs(container, entry, tracks);
      continue;
    }
#ifdef GAMEMUSIC_ATRAC
    if (endsWith(entry.path, ".at3")) {
      if (!soundEffectName(entry.path)) addAt3(container, entry, tracks);
      continue;
    }
#endif
    if (entry.size < 0x800 || soundEffectName(entry.path)) continue;
    if (!libvgmstream_is_valid(entry.path.c_str(), &valid) && !endsWith(entry.path, ".fda")) continue;
    const auto scd = scdStreams(container, entry);
    int count = std::max(1, int(scd.size()));
    for (int subsong = 1; subsong <= count && subsong <= kMaxSubsongs; ++subsong) {
      if (subsong <= int(scd.size())) {
        const auto& stream = scd[subsong - 1];
        if (stream.codec == 6) continue;  // Vorbis is disabled.
#ifdef GAMEMUSIC_ATRAC
        if (stream.codec == 0x0E) {
          addAt3(container, entry, tracks, &stream, scd.size() > 1 ? subsong : 0);
          continue;
        }
#endif
      }
      libstreamfile_t* file = openBuffered(container, entry);
      if (!file) break;
      libvgmstream_config_t cfg = config(false);
      libvgmstream_t* lib = libvgmstream_create(file, subsong, &cfg);
      libstreamfile_close(file);
      if (!lib) {
        if (subsong == 1 && scd.empty()) count = bankLimit(container, entry);
        continue;
      }
      const libvgmstream_format_t& format = *lib->format;
      count = std::max(1, format.subsong_count);
      Track track;
      track.file = entry.path;
      track.subsong = format.subsong_count > 1 ? subsong : 0;
      track.sampleRate = format.sample_rate;
      track.channels = format.channels;
      track.samples = format.stream_samples;
      track.loops = format.loop_flag && format.loop_end > format.loop_start;
      track.loopStart = format.loop_start;
      track.loopEnd = format.loop_end;
      track.codec = format.codec_name;
      const std::string stream = format.stream_name;
      track.title = stream.empty() || track.subsong == 0 ? baseName(entry.path) : stream;
      libvgmstream_free(lib);
      if (soundEffectName(track.title)) continue;
      if (playSeconds(track) >= kMinPlaySeconds) tracks.push_back(track);
    }
  }
  std::vector<Track> heard;
  for (Track& track : tracks) {
#ifdef _WIN32
    if (wii && endsWith(track.file, ".brstm")) {
      heard.push_back(track);
      continue;
    }
#endif
    if (measure(container, track)) heard.push_back(track);
  }
  return heard;
}

struct Player::State {
  libvgmstream_t* lib = nullptr;
  std::unique_ptr<SseqPlayer> sequence;
  std::unique_ptr<Mp2kPlayer> song;
#ifdef GAMEMUSIC_ATRAC
  std::unique_ptr<At3Player> atrac;
#endif
  std::vector<int16_t> scratch;
  int rate = 0;
};

Player::Player(Container& container, const Track& track, bool loopForever) : state_(std::make_unique<State>()) {
  const Entry* entry = container.find(track.file);
  if (!entry) return;
#ifdef GAMEMUSIC_ATRAC
  const int index = track.subsong > 0 ? track.subsong - 1 : 0;
  const auto scd = scdStreams(container, *entry, std::min(index + 1, kMaxSubsongs));
  const auto* stream = index < int(scd.size()) && scd[index].codec == 0x0E ? &scd[index] : nullptr;
  if (stream || endsWith(track.file, ".at3")) {
    At3Info info;
    if (auto source = openAt3(container, *entry, stream, info)) {
      state_->atrac = std::make_unique<At3Player>(source, info, loopForever ? 100000 : 2, 8.0);
      state_->rate = info.rate;
      if (!state_->atrac->ok()) state_->atrac.reset();
    }
    return;
  }
#endif
  if (endsWith(track.file, ".gba")) {
    auto source = container.open(*entry);
    const auto songs = source ? mp2kSongs(*source) : std::vector<uint32_t>{};
    if (track.subsong >= 1 && size_t(track.subsong) <= songs.size()) {
      state_->song = std::make_unique<Mp2kPlayer>(source, songs[size_t(track.subsong - 1)], loopForever ? 100000 : 2, 8.0);
      if (!state_->song->ok()) state_->song.reset();
    }
    return;
  }
  if (endsWith(track.file, ".sdat")) {
    state_->sequence = std::make_unique<SseqPlayer>(container.open(*entry), track.subsong - 1, loopForever ? 100000 : 2, 8.0);
    if (!state_->sequence->ok()) state_->sequence.reset();
    return;
  }
  libstreamfile_t* file = openBuffered(container, *entry);
  if (!file) return;
  libvgmstream_config_t cfg = config(loopForever);
  state_->lib = libvgmstream_create(file, track.subsong, &cfg);
  libstreamfile_close(file);
}

Player::~Player() {
  if (state_->lib) libvgmstream_free(state_->lib);
}

bool Player::ok() const {
#ifdef GAMEMUSIC_ATRAC
  if (state_->atrac) return true;
#endif
  return state_->lib != nullptr || state_->sequence != nullptr || state_->song != nullptr;
}

int Player::sampleRate() const {
#ifdef GAMEMUSIC_ATRAC
  if (state_->atrac) return state_->rate;
#endif
  if (state_->sequence) return SseqPlayer::kRate;
  if (state_->song) return Mp2kPlayer::kRate;
  return state_->lib ? state_->lib->format->sample_rate : 0;
}

int Player::render(int16_t* stereo, int frames) {
#ifdef GAMEMUSIC_ATRAC
  if (state_->atrac) return frames > 0 ? state_->atrac->render(stereo, frames) : 0;
#endif
  if (state_->sequence) return frames > 0 ? state_->sequence->render(stereo, frames) : 0;
  if (state_->song) return frames > 0 ? state_->song->render(stereo, frames) : 0;
  if (!state_->lib || frames <= 0 || state_->lib->decoder->done) return 0;
  const int channels = state_->lib->format->channels;
  state_->scratch.resize(size_t(frames) * channels);
  if (libvgmstream_fill(state_->lib, state_->scratch.data(), frames) < 0) return 0;
  const int produced = state_->lib->decoder->buf_samples;
  for (int i = 0; i < produced; ++i) {
    const int16_t left = state_->scratch[size_t(i) * channels];
    stereo[i * 2] = left;
    stereo[i * 2 + 1] = channels > 1 ? state_->scratch[size_t(i) * channels + 1] : left;
  }
  return produced;
}

void Player::seek(int64_t sample) {
#ifdef GAMEMUSIC_ATRAC
  if (state_->atrac) return state_->atrac->seek(sample);
#endif
  if (state_->sequence) return state_->sequence->seek(sample);
  if (state_->song) return state_->song->seek(sample);
  if (!state_->lib) return;
  if (state_->lib->decoder->done) libvgmstream_reset(state_->lib);
  libvgmstream_seek(state_->lib, std::max<int64_t>(0, sample));
}

int64_t Player::position() const {
#ifdef GAMEMUSIC_ATRAC
  if (state_->atrac) return state_->atrac->position();
#endif
  if (state_->sequence) return state_->sequence->position();
  if (state_->song) return state_->song->position();
  return state_->lib ? libvgmstream_get_play_position(state_->lib) : 0;
}

} // namespace gamemusic
