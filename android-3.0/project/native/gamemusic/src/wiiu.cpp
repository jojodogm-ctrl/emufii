#include <zstd.h>

#include <algorithm>
#include <charconv>
#include <cstring>
#include <mutex>
#include <string_view>

#include "internal.h"

namespace gamemusic {

namespace {

uint64_t be64(const uint8_t* p) { return uint64_t(be32(p)) << 32 | be32(p + 4); }
uint16_t be16(const uint8_t* p) { return uint16_t(p[0] << 8 | p[1]); }

constexpr uint64_t kNodeSize = 16;
constexpr uint64_t kRecordSize = 8 + 2 * 16;
constexpr uint64_t kBlockSize = 65536;

struct Section {
  uint64_t offset;
  uint64_t size;

  bool contains(uint64_t start, uint64_t length) const { return start <= size && length <= size - start; }
};

struct ArchiveHeader {
  Section data, records, names, tree;
};

bool readHeader(Source& image, ArchiveHeader& header, bool& recognized) {
  constexpr int64_t kFooter = 144;
  const int64_t start = image.size() - kFooter;
  uint8_t footer[kFooter];
  if (start < 0 || !image.read(start, footer, sizeof footer)) return false;
  recognized = be32(footer + 140) == 0x169f52d6u && be32(footer + 136) == 0x61bf3a01u;
  if (!recognized || be64(footer + 128) != uint64_t(image.size())) return false;
  const Section body{0, uint64_t(start)};
  const auto section = [&](size_t at) { return Section{be64(footer + at), be64(footer + at + 8)}; };
  header = {section(0), section(16), section(32), section(48)};
  for (const Section& part : {header.data, header.records, header.names, header.tree}) {
    if (!body.contains(part.offset, part.size)) return false;
  }
  return header.tree.size % kNodeSize == 0 && header.records.size % kRecordSize == 0 &&
      header.records.size / kRecordSize <= uint64_t(INT64_MAX) / (16 * kBlockSize);
}

// ZArchive (.wua): 64 KiB blocks, zstd-compressed unless stored whole, located through records of sixteen.
class ZArchive : public Source {
public:
  static constexpr int64_t kBlock = kBlockSize;

  ZArchive(std::shared_ptr<Source> image, const ArchiveHeader& header)
      : image_(std::move(image)), data_(header.data), records_(header.records) {}

  // The archive's logical bytes: every file is a range of the decompressed stream.
  int64_t size() const override { return int64_t(records_.size / kRecordSize * 16) * kBlock; }

  bool read(int64_t offset, void* destination, size_t length) override {
    if (offset < 0 || offset > size() || length > uint64_t(size() - offset)) return false;
    std::lock_guard<std::mutex> lock(mutex_);
    auto* out = static_cast<uint8_t*>(destination);
    while (length > 0) {
      const int64_t block = offset / kBlock;
      if (!load(block)) return false;
      const int64_t within = offset % kBlock;
      const size_t take = size_t(std::min<int64_t>(int64_t(length), kBlock - within));
      std::memcpy(out, cached_.data() + within, take);
      out += take;
      offset += int64_t(take);
      length -= take;
    }
    return true;
  }

private:
  bool load(int64_t block) {
    if (block == cachedBlock_) return true;
    const uint64_t record = uint64_t(block) / 16;
    uint8_t r[kRecordSize];
    if (!records_.contains(record * kRecordSize, sizeof r) ||
        !image_->read(int64_t(records_.offset + record * kRecordSize), r, sizeof r)) return false;
    const uint64_t at = be64(r);
    uint64_t skipped = 0;
    for (int i = 0; i < block % 16; ++i) skipped += be16(r + 8 + i * 2) + 1u;
    const size_t stored = be16(r + 8 + (block % 16) * 2) + 1u;
    if (!data_.contains(at, skipped + stored)) return false;
    packed_.resize(stored);
    if (!image_->read(int64_t(data_.offset + at + skipped), packed_.data(), stored)) return false;
    cachedBlock_ = -1;
    cached_.resize(kBlock);
    if (stored == size_t(kBlock)) {
      std::memcpy(cached_.data(), packed_.data(), stored);
    } else if (ZSTD_decompress(cached_.data(), cached_.size(), packed_.data(), stored) != cached_.size()) {
      return false;
    }
    cachedBlock_ = block;
    return true;
  }

  std::shared_ptr<Source> image_;
  Section data_, records_;
  std::mutex mutex_;
  std::vector<uint8_t> packed_, cached_;
  int64_t cachedBlock_ = -1;
};

struct ArchiveNode {
  std::string name;
  bool file;
  uint64_t offset, size;
};

class ShallowDirectory {
public:
  ShallowDirectory(Source& image, const ArchiveHeader& header) : image_(image), header_(header) {}

  bool read(uint64_t first, uint64_t count, std::vector<ArchiveNode>& nodes) {
    if (count > 4096 || !header_.tree.contains(first * kNodeSize, count * kNodeSize)) return false;
    std::vector<uint8_t> entries(count * kNodeSize);
    if (count && !image_.read(int64_t(header_.tree.offset + first * kNodeSize), entries.data(), entries.size())) return false;
    nodes.clear();
    for (size_t i = 0; i < entries.size(); i += kNodeSize) {
      const uint8_t* entry = entries.data() + i;
      const uint32_t tag = be32(entry), high = be32(entry + 12);
      const uint32_t nameOffset = tag & 0x7FFFFFFFu;
      ArchiveNode node{{}, (tag & 0x80000000u) != 0, be32(entry + 4), be32(entry + 8)};
      if (nameOffset != 0x7FFFFFFFu && !name(nameOffset, node.name)) return false;
      if (node.file) {
        node.offset |= uint64_t(high & 0xFFFFu) << 32;
        node.size |= uint64_t(high >> 16) << 32;
      }
      nodes.push_back(std::move(node));
    }
    return true;
  }

  JingleReadResult sound(const std::vector<ArchiveNode>& nodes, ArchiveNode& result) {
    const auto meta = std::find_if(nodes.begin(), nodes.end(),
      [](const ArchiveNode& node) { return !node.file && node.name == "meta"; });
    if (meta == nodes.end()) return JingleReadResult::Missing;
    std::vector<ArchiveNode> children;
    if (!read(meta->offset, meta->size, children)) return JingleReadResult::Error;
    const auto sound = std::find_if(children.begin(), children.end(),
      [](const ArchiveNode& node) { return node.file && node.name == "bootsound.btsnd"; });
    if (sound == children.end()) return JingleReadResult::Missing;
    result = *sound;
    return JingleReadResult::Found;
  }

private:
  bool name(uint32_t offset, std::string& value) {
    uint8_t buffer[64];
    if (offset >= header_.names.size) return false;
    const size_t count = size_t(std::min<uint64_t>(sizeof buffer, header_.names.size - offset));
    if (!image_.read(int64_t(header_.names.offset + offset), buffer, count)) return false;
    const uint8_t length = buffer[0];
    if (length >= count) return true;
    value.assign(reinterpret_cast<const char*>(buffer + 1), length);
    for (char& byte : value) {
      if (byte >= 'A' && byte <= 'Z') byte += 'a' - 'A';
    }
    return true;
  }

  Source& image_;
  const ArchiveHeader& header_;
};

struct TitleFolder {
  const ArchiveNode* node;
  int version;

  std::string_view type() const { return std::string_view(node->name).substr(0, 8); }
  std::string_view id() const { return std::string_view(node->name).substr(8, 8); }
  bool update() const { return type() == "0005000e"; }
};

JingleReadResult findBootSound(ShallowDirectory& directory, ArchiveNode& sound) {
  std::vector<ArchiveNode> root, children;
  if (!directory.read(0, 1, root) || root[0].file ||
      !directory.read(root[0].offset, root[0].size, children)) return JingleReadResult::Error;

  std::vector<TitleFolder> titles;
  for (const ArchiveNode& node : children) {
    const std::string& name = node.name;
    if (node.file || name.size() < 19 || name.compare(16, 2, "_v") != 0) continue;
    if (name.find_first_not_of("0123456789abcdef") < 16 || name[18] < '0' || name[18] > '9') continue;
    int version = 0;
    const char* end = name.data() + name.size();
    const auto parsed = std::from_chars(name.data() + 18, end, version);
    if (parsed.ec == std::errc{} && parsed.ptr == end) titles.push_back({&node, version});
  }
  const auto base = std::find_if(titles.begin(), titles.end(),
    [](const TitleFolder& title) { return !title.update() && title.type() != "0005000c"; });
  if (base != titles.end()) {
    const auto type = base->type(), id = base->id();
    std::stable_sort(titles.begin(), titles.end(), [](const TitleFolder& a, const TitleFolder& b) {
      return a.update() != b.update() ? a.update() : a.version > b.version;
    });
    std::vector<ArchiveNode> entries;
    for (const TitleFolder& title : titles) {
      if (title.id() != id || (title.type() != type && !title.update())) continue;
      if (!directory.read(title.node->offset, title.node->size, entries)) return JingleReadResult::Error;
      const auto result = directory.sound(entries, sound);
      if (result != JingleReadResult::Missing) return result;
    }
  }
  return directory.sound(children, sound);
}

} // namespace

JingleReadResult readWiiUJingle(const std::shared_ptr<Source>& image, std::vector<uint8_t>& bytes) {
  ArchiveHeader header{};
  bool recognized = false;
  if (!readHeader(*image, header, recognized)) {
    return recognized ? JingleReadResult::Error : JingleReadResult::Unsupported;
  }
  ShallowDirectory directory(*image, header);
  ArchiveNode sound{};
  const auto result = findBootSound(directory, sound);
  if (result != JingleReadResult::Found) return result;
  constexpr uint64_t kMaxBootSound = 8 + 48000 * 20 * 4;
  ZArchive archive(image, header);
  if (!sound.size || sound.size > kMaxBootSound || sound.offset > uint64_t(archive.size())) {
    return JingleReadResult::Error;
  }
  std::vector<uint8_t> output(sound.size);
  if (!archive.read(int64_t(sound.offset), output.data(), output.size())) return JingleReadResult::Error;
  bytes = std::move(output);
  return JingleReadResult::Found;
}

std::unique_ptr<Container> openWiiU(const std::shared_ptr<Source>& image) {
  ArchiveHeader header{};
  bool recognized = false;
  if (!readHeader(*image, header, recognized)) return nullptr;
  if (header.tree.size > (256u << 20) || header.names.size > (256u << 20)) return nullptr;
  std::vector<uint8_t> tree(header.tree.size), names(header.names.size);
  if (!image->read(int64_t(header.tree.offset), tree.data(), tree.size()) ||
      !image->read(int64_t(header.names.offset), names.data(), names.size())) {
    return nullptr;
  }
  auto name = [&](uint32_t at) -> std::string {
    if (at >= names.size()) return {};
    size_t length = names[at];
    size_t start = at + 1;
    if (length & 0x80) {
      if (at + 1 >= names.size()) return {};
      length = (length & 0x7F) | size_t(names[at + 1]) << 7;
      start = at + 2;
    }
    if (start + length > names.size()) return {};
    return std::string(reinterpret_cast<const char*>(names.data() + start), length);
  };
  const size_t nodes = tree.size() / 16;
  std::vector<Entry> files;
  std::vector<std::pair<uint32_t, std::string>> pending{{0, ""}};
  while (!pending.empty() && files.size() < 2000000) {
    const auto [index, prefix] = pending.back();
    pending.pop_back();
    if (index >= nodes) continue;
    const uint8_t* n = tree.data() + size_t(index) * 16;
    if (be32(n) & 0x80000000u) continue;
    const uint32_t first = be32(n + 4), count = be32(n + 8);
    for (uint32_t i = 0; i < count && first + i < nodes; ++i) {
      const uint8_t* child = tree.data() + size_t(first + i) * 16;
      const uint32_t tag = be32(child);
      const std::string childName = (tag & 0x7FFFFFFF) == 0x7FFFFFFF ? "" : name(tag & 0x7FFFFFFF);
      if (tag & 0x80000000u) {
        const uint32_t high = be32(child + 12);
        const int64_t offset = int64_t(uint64_t(high & 0xFFFF) << 32 | be32(child + 4));
        const int64_t size = int64_t(uint64_t(high >> 16) << 32 | be32(child + 8));
        files.push_back({prefix + childName, offset, size});
      } else {
        pending.emplace_back(first + i, prefix + childName + "/");
      }
    }
  }
  auto archive = std::make_shared<ZArchive>(image, header);
  return std::make_unique<ListedContainer>("Wii U", archive, std::move(files));
}

} // namespace gamemusic
