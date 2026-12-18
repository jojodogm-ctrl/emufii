#include <zlib.h>

#include <algorithm>
#include <cctype>
#include <tuple>
#include <cstring>
#include <mutex>

#include "internal.h"

namespace gamemusic {

namespace {

constexpr int64_t kSector = 2048;
constexpr int64_t kRawSector = 2352;

// Mode 1 / Mode 2 Form 1 user data out of raw 2352-byte sectors.
class CookedSource : public Source {
public:
  CookedSource(std::shared_ptr<Source> raw, int dataOffset)
      : raw_(std::move(raw)), dataOffset_(dataOffset), size_(raw_->size() / kRawSector * kSector) {}
  int64_t size() const override { return size_; }
  bool read(int64_t offset, void* destination, size_t length) override {
    if (offset < 0 || offset + int64_t(length) > size_) return false;
    auto* out = static_cast<uint8_t*>(destination);
    while (length > 0) {
      const int64_t sector = offset / kSector;
      const int64_t within = offset % kSector;
      const size_t take = size_t(std::min<int64_t>(int64_t(length), kSector - within));
      if (!raw_->read(sector * kRawSector + dataOffset_ + within, out, take)) return false;
      out += take;
      offset += int64_t(take);
      length -= take;
    }
    return true;
  }

private:
  std::shared_ptr<Source> raw_;
  int dataOffset_;
  int64_t size_;
};

class CsoSource : public Source {
public:
  CsoSource(std::shared_ptr<Source> image, int64_t size, uint32_t block, uint32_t align, std::vector<uint32_t> index)
      : image_(std::move(image)), size_(size), block_(block), align_(align), index_(std::move(index)) {}
  int64_t size() const override { return size_; }
  bool read(int64_t offset, void* destination, size_t length) override {
    if (offset < 0 || offset + int64_t(length) > size_) return false;
    std::lock_guard<std::mutex> lock(mutex_);
    auto* out = static_cast<uint8_t*>(destination);
    while (length > 0) {
      const int64_t number = offset / block_;
      if (!load(number)) return false;
      const int64_t within = offset % block_;
      const size_t take = size_t(std::min<int64_t>(int64_t(length), block_ - within));
      std::memcpy(out, cached_.data() + within, take);
      out += take;
      offset += int64_t(take);
      length -= take;
    }
    return true;
  }

private:
  bool load(int64_t number) {
    if (number == cachedNumber_) return true;
    if (number + 1 >= int64_t(index_.size())) return false;
    const bool plain = index_[number] & 0x80000000u;
    const int64_t start = int64_t(index_[number] & 0x7FFFFFFFu) << align_;
    const int64_t end = int64_t(index_[number + 1] & 0x7FFFFFFFu) << align_;
    if (end < start || end - start > int64_t(block_) * 2) return false;
    packed_.resize(size_t(end - start));
    if (!image_->read(start, packed_.data(), packed_.size())) return false;
    cached_.assign(block_, 0);
    if (plain) {
      std::memcpy(cached_.data(), packed_.data(), std::min(packed_.size(), cached_.size()));
    } else {
      z_stream z{};
      if (inflateInit2(&z, -15) != Z_OK) return false;
      z.next_in = packed_.data();
      z.avail_in = uInt(packed_.size());
      z.next_out = cached_.data();
      z.avail_out = uInt(cached_.size());
      const int status = inflate(&z, Z_FINISH);
      inflateEnd(&z);
      if (status != Z_STREAM_END && status != Z_OK && status != Z_BUF_ERROR) return false;
    }
    cachedNumber_ = number;
    return true;
  }

  std::shared_ptr<Source> image_;
  int64_t size_;
  uint32_t block_;
  uint32_t align_;
  std::vector<uint32_t> index_;
  std::mutex mutex_;
  std::vector<uint8_t> packed_;
  std::vector<uint8_t> cached_;
  int64_t cachedNumber_ = -1;
};

// A named callable keeps Clang from embedding the lambda's absolute source path in its debug type.
struct RawIsoOpener {
  std::shared_ptr<Source> image;
  std::shared_ptr<Source> cooked;

  std::shared_ptr<Source> operator()(const Entry& entry) const {
    std::string lower = entry.path;
    std::transform(lower.begin(), lower.end(), lower.begin(), [](unsigned char c) { return char(std::tolower(c)); });
    const bool xa = lower.size() > 3 && (lower.compare(lower.size() - 3, 3, ".xa") == 0 ||
                                         lower.compare(lower.size() - 4, 4, ".str") == 0);
    if (!xa) return slice(cooked, entry.offset, entry.size);
    const int64_t sectors = (entry.size + kSector - 1) / kSector;
    const int64_t start = entry.offset / kSector * kRawSector;
    return slice(image, start, std::min(sectors * kRawSector, image->size() - start));
  }
};

bool isPvd(const uint8_t* sector) { return sector[0] == 1 && std::memcmp(sector + 1, "CD001", 5) == 0; }

std::string isoName(const uint8_t* record) {
  std::string name(reinterpret_cast<const char*>(record + 33), record[32]);
  const size_t version = name.find(';');
  if (version != std::string::npos) name.resize(version);
  if (!name.empty() && name.back() == '.') name.pop_back();
  return name;
}

} // namespace

std::shared_ptr<Source> openCso(const std::shared_ptr<Source>& image) {
  uint8_t header[0x18];
  if (image->size() < 0x18 || !image->read(0, header, sizeof header) || std::memcmp(header, "CISO", 4) != 0) {
    return nullptr;
  }
  const int64_t size = int64_t(le64(header + 0x08));
  const uint32_t block = le32(header + 0x10);
  const uint32_t align = header[0x15];
  if (size <= 0 || block < 0x800 || block > (1u << 20) || align > 16) return nullptr;
  const int64_t blocks = (size + block - 1) / block;
  if (blocks > (64 << 20)) return nullptr;
  std::vector<uint8_t> raw(size_t(blocks + 1) * 4);
  if (!image->read(0x18, raw.data(), raw.size())) return nullptr;
  std::vector<uint32_t> index(size_t(blocks + 1));
  for (size_t i = 0; i < index.size(); ++i) index[i] = le32(raw.data() + i * 4);
  return std::make_shared<CsoSource>(image, size, block, align, std::move(index));
}

// ISO 9660 as PSP UMDs and PlayStation discs carry it. Raw-sector images keep XA streams whole: their
// Form 2 sectors hold 2324 bytes each and need the subheaders the cooked view would strip.
std::unique_ptr<Container> openIso9660(const std::shared_ptr<Source>& image) {
  std::shared_ptr<Source> cooked;
  bool raw = false;
  uint8_t sector[kSector];
  if (image->size() > 17 * kSector && image->read(16 * kSector, sector, kSector) && isPvd(sector)) {
    cooked = image;
  } else {
    static const uint8_t sync[12] = {0, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0};
    uint8_t head[12];
    if (image->size() < 17 * kRawSector || !image->read(0, head, sizeof head) || std::memcmp(head, sync, 12) != 0) {
      return nullptr;
    }
    for (int offset : {24, 16}) {
      if (image->read(16 * kRawSector + offset, sector, kSector) && isPvd(sector)) {
        cooked = std::make_shared<CookedSource>(image, offset);
        raw = true;
        break;
      }
    }
    if (!cooked) return nullptr;
  }

  std::vector<Entry> files;
  std::vector<std::tuple<uint32_t, uint32_t, std::string>> pending{{le32(sector + 156 + 2), le32(sector + 156 + 10), ""}};
  std::vector<uint8_t> dir;
  size_t guard = 0;
  while (!pending.empty() && guard++ < 20000) {
    const auto [lba, size, prefix] = pending.back();
    pending.pop_back();
    if (size == 0 || size > (16u << 20) || !cooked->read(int64_t(lba) * kSector, (dir.resize(size), dir.data()), size)) {
      continue;
    }
    for (uint32_t at = 0; at < size;) {
      const uint8_t length = dir[at];
      if (length == 0) {
        at = (at / kSector + 1) * kSector;
        continue;
      }
      if (at + length > size || length < 34) break;
      const uint8_t* record = dir.data() + at;
      at += length;
      if (record[32] == 1 && (record[33] == 0 || record[33] == 1)) continue;
      const std::string name = isoName(record);
      const uint32_t extent = le32(record + 2);
      const uint32_t bytes = le32(record + 10);
      if (record[25] & 2) {
        pending.emplace_back(extent, bytes, prefix + name + "/");
      } else {
        files.push_back({prefix + name, int64_t(extent) * kSector, bytes});
      }
    }
  }
  if (!raw) return std::make_unique<ListedContainer>("ISO 9660", image, std::move(files));
  return std::make_unique<ListedContainer>("ISO 9660 (raw)", image, std::move(files), RawIsoOpener{image, cooked});
}

} // namespace gamemusic
