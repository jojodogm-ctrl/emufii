#include <libchdr/chd.h>

#include <cstdio>
#include <cstring>
#include <map>
#include <mutex>

#include "internal.h"

namespace gamemusic {

namespace {

constexpr int64_t kRaw = 2352;
constexpr int64_t kFrame = 2352 + 96;

struct Cursor {
  std::shared_ptr<Source> source;
  int64_t position = 0;
};

uint64_t fileSize(void* user) { return uint64_t(static_cast<Cursor*>(user)->source->size()); }
size_t fileRead(void* buffer, size_t size, size_t count, void* user) {
  auto* cursor = static_cast<Cursor*>(user);
  const int64_t wanted = int64_t(size * count);
  const int64_t take = std::min(wanted, cursor->source->size() - cursor->position);
  if (take <= 0 || !cursor->source->read(cursor->position, buffer, size_t(take))) return 0;
  cursor->position += take;
  return size_t(take) / (size ? size : 1);
}
int fileClose(void* user) {
  delete static_cast<Cursor*>(user);
  return 0;
}
int fileSeek(void* user, int64_t offset, int whence) {
  auto* cursor = static_cast<Cursor*>(user);
  const int64_t base = whence == SEEK_SET ? 0 : whence == SEEK_CUR ? cursor->position : cursor->source->size();
  cursor->position = base + offset;
  return 0;
}
const core_file_callbacks kCallbacks = {fileSize, fileRead, fileClose, fileSeek};

// The hunks, read one at a time: every byte of the disc in its stored order.
class ChdData {
public:
  explicit ChdData(chd_file* chd) : chd_(chd), hunk_(chd_get_header(chd)->hunkbytes) {}
  ~ChdData() { chd_close(chd_); }
  uint32_t hunkBytes() const { return uint32_t(hunk_.size()); }
  uint32_t hunks() const { return chd_get_header(chd_)->totalhunks; }
  bool read(int64_t offset, uint8_t* out, size_t length) {
    std::lock_guard<std::mutex> lock(mutex_);
    while (length > 0) {
      const int64_t number = offset / int64_t(hunk_.size());
      if (number >= hunks()) return false;
      if (number != cached_) {
        if (chd_read(chd_, uint32_t(number), hunk_.data()) != CHDERR_NONE) return false;
        cached_ = number;
      }
      const int64_t within = offset % int64_t(hunk_.size());
      const size_t take = size_t(std::min<int64_t>(int64_t(length), int64_t(hunk_.size()) - within));
      std::memcpy(out, hunk_.data() + within, take);
      out += take;
      offset += int64_t(take);
      length -= take;
    }
    return true;
  }

private:
  chd_file* chd_;
  std::vector<uint8_t> hunk_;
  std::mutex mutex_;
  int64_t cached_ = -1;
};

// One track's 2352-byte sectors, the subcode left out; audio comes back little-endian as CD-DA plays.
class TrackSource : public Source {
public:
  TrackSource(std::shared_ptr<ChdData> data, int64_t firstFrame, int64_t frames, bool audio)
      : data_(std::move(data)), first_(firstFrame), frames_(frames), audio_(audio) {}
  int64_t size() const override { return frames_ * kRaw; }
  bool read(int64_t offset, void* destination, size_t length) override {
    if (offset < 0 || offset + int64_t(length) > size()) return false;
    auto* out = static_cast<uint8_t*>(destination);
    while (length > 0) {
      const int64_t frame = offset / kRaw;
      const int64_t within = offset % kRaw;
      const size_t take = size_t(std::min<int64_t>(int64_t(length), kRaw - within));
      if (!data_->read((first_ + frame) * kFrame + within, out, take)) return false;
      if (audio_) {
        // CHD keeps CD-DA big-endian; a sample's two bytes always fall on the same side of a frame.
        for (size_t i = (within & 1) ? 1 : 0; i + 1 < take; i += 2) std::swap(out[i], out[i + 1]);
      }
      out += take;
      offset += int64_t(take);
      length -= take;
    }
    return true;
  }

private:
  std::shared_ptr<ChdData> data_;
  int64_t first_, frames_;
  bool audio_;
};

// A RIFF header ahead of raw PCM, so a CD-DA track reads as a plain WAV.
class WavSource : public Source {
public:
  explicit WavSource(std::shared_ptr<Source> pcm) : pcm_(std::move(pcm)) {
    const uint32_t bytes = uint32_t(pcm_->size());
    std::memcpy(header_, "RIFF", 4);
    put32(header_ + 4, 36 + bytes);
    std::memcpy(header_ + 8, "WAVEfmt ", 8);
    put32(header_ + 16, 16);
    put16(header_ + 20, 1);
    put16(header_ + 22, 2);
    put32(header_ + 24, 44100);
    put32(header_ + 28, 44100 * 4);
    put16(header_ + 32, 4);
    put16(header_ + 34, 16);
    std::memcpy(header_ + 36, "data", 4);
    put32(header_ + 40, bytes);
  }
  int64_t size() const override { return 44 + pcm_->size(); }
  bool read(int64_t offset, void* destination, size_t length) override {
    if (offset < 0 || offset + int64_t(length) > size()) return false;
    auto* out = static_cast<uint8_t*>(destination);
    if (offset < 44) {
      const size_t take = size_t(std::min<int64_t>(int64_t(length), 44 - offset));
      std::memcpy(out, header_ + offset, take);
      out += take;
      offset += int64_t(take);
      length -= take;
    }
    return length == 0 || pcm_->read(offset - 44, out, length);
  }

private:
  static void put16(uint8_t* p, uint16_t v) { p[0] = uint8_t(v), p[1] = uint8_t(v >> 8); }
  static void put32(uint8_t* p, uint32_t v) { put16(p, uint16_t(v)), put16(p + 2, uint16_t(v >> 16)); }
  std::shared_ptr<Source> pcm_;
  uint8_t header_[44];
};

class DiscContainer : public Container {
public:
  const char* format() const override { return "CHD"; }
  const std::vector<Entry>& files() const override { return files_; }
  std::shared_ptr<Source> open(const Entry& entry) override {
    auto audio = audio_.find(entry.path);
    if (audio != audio_.end()) return audio->second;
    return data_ ? data_->open(entry) : nullptr;
  }

  std::unique_ptr<Container> data_;
  std::map<std::string, std::shared_ptr<Source>> audio_;
  std::vector<Entry> files_;
};

} // namespace

std::unique_ptr<Container> openChd(const std::shared_ptr<Source>& image) {
  uint8_t magic[8];
  if (image->size() < 124 || !image->read(0, magic, 8) || std::memcmp(magic, "MComprHD", 8) != 0) return nullptr;
  chd_file* chd = nullptr;
  if (chd_open_core_file_callbacks(&kCallbacks, new Cursor{image, 0}, CHD_OPEN_READ, nullptr, &chd) != CHDERR_NONE) {
    return nullptr;
  }
  auto data = std::make_shared<ChdData>(chd);
  auto disc = std::make_unique<DiscContainer>();
  char meta[256];
  uint32_t length = 0;
  if (chd_get_metadata(chd, DVD_METADATA_TAG, 0, meta, sizeof meta, &length, nullptr, nullptr) == CHDERR_NONE) {
    // A DVD (PS2) is plain 2048-byte sectors, hunk after hunk.
    class Flat : public Source {
    public:
      explicit Flat(std::shared_ptr<ChdData> d) : d_(std::move(d)) {}
      int64_t size() const override { return int64_t(d_->hunks()) * d_->hunkBytes(); }
      bool read(int64_t offset, void* out, size_t n) override {
        return offset >= 0 && offset + int64_t(n) <= size() && d_->read(offset, static_cast<uint8_t*>(out), n);
      }

    private:
      std::shared_ptr<ChdData> d_;
    };
    disc->data_ = openIso9660(std::make_shared<Flat>(data));
  } else {
    int64_t frame = 0;
    for (uint32_t index = 0; index < 99; ++index) {
      if (chd_get_metadata(chd, CDROM_TRACK_METADATA2_TAG, index, meta, sizeof meta, &length, nullptr, nullptr) != CHDERR_NONE) break;
      meta[std::min<size_t>(length, sizeof meta - 1)] = 0;
      int track = 0, frames = 0, pregap = 0, postgap = 0;
      char type[32] = {}, subtype[32] = {}, pgtype[32] = {}, pgsub[32] = {};
      if (std::sscanf(meta, CDROM_TRACK_METADATA2_FORMAT, &track, type, subtype, &frames, &pregap, pgtype, pgsub, &postgap) < 4) break;
      const bool audio = std::strcmp(type, "AUDIO") == 0;
      if (audio) {
        char name[32];
        std::snprintf(name, sizeof name, "CD-DA/Track %02d.wav", track);
        auto pcm = std::make_shared<TrackSource>(data, frame, frames, true);
        auto wav = std::make_shared<WavSource>(pcm);
        disc->audio_[name] = wav;
        disc->files_.push_back({name, 0, wav->size()});
      } else if (!disc->data_ && (std::strcmp(type, "MODE2_RAW") == 0 || std::strcmp(type, "MODE1_RAW") == 0)) {
        disc->data_ = openIso9660(std::make_shared<TrackSource>(data, frame, frames, false));
      }
      // Each track starts on a multiple of four frames.
      frame += (frames + 3) / 4 * 4;
    }
  }
  if (disc->data_) {
    for (const auto& entry : disc->data_->files()) disc->files_.push_back(entry);
  }
  if (disc->files_.empty()) return nullptr;
  return disc;
}

} // namespace gamemusic
