#include "internal.h"

#include <cstring>
#include <mutex>

#include "aes.h"

namespace gamemusic {

namespace {

// The FST is a flat array of 12-byte entries, directories naming the index past their last child. Wii partitions
// store offsets and sizes divided by 4.
bool fstFiles(Source& image, uint32_t fstOffset, uint32_t fstSize, int shift, std::vector<Entry>& files) {
  if (fstSize < 12 || fstSize > 64u << 20 || int64_t(fstOffset) + fstSize > image.size()) return false;
  std::vector<uint8_t> fst(fstSize);
  if (!image.read(fstOffset, fst.data(), fst.size())) return false;
  const uint32_t count = be32(fst.data() + 8);
  if (count == 0 || uint64_t(count) * 12 > fstSize) return false;
  const size_t names = size_t(count) * 12;

  auto name = [&](uint32_t index) -> std::string {
    const uint32_t at = be32(fst.data() + index * 12) & 0xFFFFFF;
    if (names + at >= fst.size()) return {};
    const char* text = reinterpret_cast<const char*>(fst.data() + names + at);
    return std::string(text, strnlen(text, fst.size() - names - at));
  };

  std::vector<std::pair<uint32_t, std::string>> parents{{count, ""}};
  for (uint32_t i = 1; i < count; ++i) {
    while (parents.size() > 1 && i >= parents.back().first) parents.pop_back();
    const uint8_t* e = fst.data() + i * 12;
    const std::string path = parents.back().second + name(i);
    if (e[0] & 1) {
      const uint32_t next = be32(e + 8);
      if (next <= i || next > count) return false;
      parents.emplace_back(next, path + "/");
    } else {
      const int64_t offset = int64_t(be32(e + 4)) << shift;
      const int64_t size = be32(e + 8);
      if (offset + size <= image.size()) files.push_back({path, offset, size});
    }
  }
  return true;
}

// A Wii partition's clusters: 0x400 bytes of hashes, then 0x7C00 of data in AES-CBC under the title key, the IV
// being the last 16 bytes of the still-encrypted hash area.
class WiiPartition : public Source {
public:
  WiiPartition(std::shared_ptr<Source> image, int64_t start, int64_t size, const uint8_t key[16])
      : image_(std::move(image)), start_(start), clusters_(size / kCluster), aes_(key) {}
  int64_t size() const override { return clusters_ * kData; }
  bool read(int64_t offset, void* destination, size_t length) override {
    if (offset < 0 || offset + int64_t(length) > size()) return false;
    std::lock_guard<std::mutex> lock(mutex_);
    auto* out = static_cast<uint8_t*>(destination);
    while (length > 0) {
      const int64_t cluster = offset / kData;
      if (cluster != cached_) {
        if (!image_->read(start_ + cluster * kCluster, raw_, kCluster)) return false;
        aes_.decryptCbc(raw_ + 0x3D0, raw_ + 0x400, kData);
        cached_ = cluster;
      }
      const int64_t within = offset % kData;
      const size_t take = size_t(std::min<int64_t>(int64_t(length), kData - within));
      std::memcpy(out, raw_ + 0x400 + within, take);
      out += take;
      offset += int64_t(take);
      length -= take;
    }
    return true;
  }

private:
  static constexpr int64_t kCluster = 0x8000;
  static constexpr int64_t kData = 0x7C00;
  std::shared_ptr<Source> image_;
  int64_t start_, clusters_;
  Aes128 aes_;
  std::mutex mutex_;
  uint8_t raw_[kCluster];
  int64_t cached_ = -1;
};

} // namespace

std::unique_ptr<Container> openGameCube(const std::shared_ptr<Source>& image) {
  uint8_t header[0x440];
  if (image->size() < int64_t(sizeof header) || !image->read(0, header, sizeof header)) return nullptr;
  if (be32(header + 0x1c) != 0xC2339F3Du) return nullptr;
  std::vector<Entry> files;
  if (!fstFiles(*image, be32(header + 0x424), be32(header + 0x428), 0, files)) return nullptr;
  return std::make_unique<ListedContainer>("GameCube", image, std::move(files));
}

std::unique_ptr<Container> openWii(const std::shared_ptr<Source>& image) {
  uint8_t header[0x20], table[8];
  if (image->size() < 0x50000 || !image->read(0, header, sizeof header) || be32(header + 0x18) != 0x5D1C9EA3u) return nullptr;
  uint8_t common[16];
  if (!wiiCommonKey(common)) return std::make_unique<ListedContainer>("Wii (keys missing)", image, std::vector<Entry>{});
  if (!image->read(0x40000, table, sizeof table)) return nullptr;
  const uint32_t count = std::min<uint32_t>(be32(table), 16);
  const int64_t entries = int64_t(be32(table + 4)) << 2;
  for (uint32_t i = 0; i < count; ++i) {
    uint8_t entry[8];
    if (!image->read(entries + i * 8, entry, sizeof entry) || be32(entry + 4) != 0) continue;
    const int64_t partition = int64_t(be32(entry)) << 2;
    uint8_t ticket[0x2C0];
    if (!image->read(partition, ticket, sizeof ticket)) return nullptr;
    // Korean discs use another common key; only the retail one is taken from the player's keys.
    if (ticket[0x1F1] != 0) return nullptr;
    uint8_t iv[16] = {}, key[16];
    std::memcpy(iv, ticket + 0x1DC, 8);
    std::memcpy(key, ticket + 0x1BF, 16);
    Aes128(common).decryptCbc(iv, key, 16);
    const int64_t dataStart = partition + (int64_t(be32(ticket + 0x2B8)) << 2);
    const int64_t dataSize = int64_t(be32(ticket + 0x2BC)) << 2;
    if (dataStart + dataSize > image->size()) return nullptr;
    auto data = std::make_shared<WiiPartition>(image, dataStart, dataSize, key);
    uint8_t inner[0x440];
    if (!data->read(0, inner, sizeof inner)) return nullptr;
    std::vector<Entry> files;
    if (!fstFiles(*data, be32(inner + 0x424) << 2, be32(inner + 0x428) << 2, 2, files)) return nullptr;
    return std::make_unique<ListedContainer>("Wii", data, std::move(files));
  }
  return nullptr;
}

// A GBA cartridge has no file system: the whole ROM is its one entry.
std::unique_ptr<Container> openGba(const std::shared_ptr<Source>& image) {
  uint8_t header[0xC0];
  if (image->size() < 0x200 || image->size() > (32 << 20) || !image->read(0, header, sizeof header) || header[0xB2] != 0x96) {
    return nullptr;
  }
  return std::make_unique<ListedContainer>("Game Boy Advance", image, std::vector<Entry>{{"rom.gba", 0, image->size()}});
}

std::unique_ptr<Container> openContainer(std::shared_ptr<Source> image) {
  if (!image) return nullptr;
  if (auto cso = openCso(image)) image = cso;
  for (auto open : {openChd, openGameCube, openWii, openNintendoDs, openNintendo3ds, openWiiU, openIso9660, openGba}) {
    if (auto container = open(image)) return container;
  }
  return nullptr;
}

} // namespace gamemusic
