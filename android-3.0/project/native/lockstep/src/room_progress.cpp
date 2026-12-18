#include "lockstep/room_progress.h"

#include <algorithm>
#include <cerrno>
#include <filesystem>
#include <fstream>

#include "lockstep/util.h"
#include "wire.h"

namespace lockstep {

namespace {
constexpr uint32_t kRoomMagic = 0x32505245;

uint64_t digest(const std::vector<uint8_t>& data) {
  const auto id = fnv1a64(data.data(), data.size());
  return id ? id : 1;
}
}  // namespace

bool RoomProgress::open(const std::string& path) {
  const auto size = memory_.saveRamSize();
  if (!size || size > 8 * 1024 * 1024 || path.empty() || !path_.empty()) return false;
  size_ = size;
  std::vector<uint8_t> initial(size);
  if (!memory_.readSaveRam(initial.data())) return false;
  initial_ = digest(initial);
  std::ifstream file(path, std::ios::binary | std::ios::ate);
  if (!file) {
    if (errno != ENOENT) return false;
    path_ = path;
    return true;
  }
  const auto length = file.tellg();
  if (length < 8 || size_t(length) > 8 + (8 + size) * ids_.size()) return false;
  std::vector<uint8_t> bytes(static_cast<size_t>(length));
  file.seekg(0);
  if (!file.read(reinterpret_cast<char*>(bytes.data()), length)) return false;
  Reader reader(bytes.data(), bytes.size());
  if (reader.u32() != kRoomMagic || reader.u32() != size) return false;
  for (size_t i = 0; reader.left() && i < ids_.size(); ++i) {
    const auto id = reader.u64();
    const auto* data = reader.bytes(size);
    if (!data || !id) return false;
    saves_[i].assign(data, data + size);
    if (id != digest(saves_[i])) return false;
    ids_[i] = id;
  }
  if (!ids_[0] || reader.left()) return false;
  path_ = path;
  return true;
}

bool RoomProgress::restore(uint64_t id) {
  const auto i = std::find(ids_.begin(), ids_.end(), id);
  if (!id || i == ids_.end()) return false;
  const auto& save = saves_[size_t(i - ids_.begin())];
  return memory_.writeSaveRam(save.data(), save.size());
}

bool RoomProgress::capture() {
  if (path_.empty() || memory_.saveRamSize() != size_) return false;
  std::vector<uint8_t> data(size_);
  if (!memory_.readSaveRam(data.data())) return false;
  const auto id = digest(data);
  if (!ids_[0] && id == initial_) return true;
  if (id == ids_.front()) return true;
  const auto it = std::find(ids_.begin(), ids_.end(), id);
  const auto index = it == ids_.end() ? ids_.size() - 1 : size_t(it - ids_.begin());
  for (size_t i = index; i; --i) {
    ids_[i] = ids_[i - 1];
    saves_[i] = std::move(saves_[i - 1]);
  }
  ids_[0] = id;
  saves_[0] = std::move(data);
  return true;
}

bool RoomProgress::commit() {
  if (!capture()) return false;
  if (!ids_[0]) return true;
  Writer w;
  w.u32(kRoomMagic);
  w.u32(uint32_t(saves_[0].size()));
  for (size_t i = 0; i < saves_.size() && ids_[i]; ++i) {
    if (saves_[i].size() != saves_[0].size()) return false;
    w.u64(ids_[i]);
    w.bytes(saves_[i].data(), saves_[i].size());
  }
  const auto tmp = path_ + ".tmp";
  std::ofstream file(tmp, std::ios::binary | std::ios::trunc);
  file.write(reinterpret_cast<const char*>(w.b.data()), std::streamsize(w.b.size()));
  file.close();
  if (!file) return false;
  std::error_code error;
  std::filesystem::rename(tmp, path_, error);
  return !error;
}

}  // namespace lockstep
