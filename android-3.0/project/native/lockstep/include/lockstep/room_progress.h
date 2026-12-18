#pragma once

#include <array>
#include <cstdint>
#include <string>
#include <vector>

#include "lockstep/core.h"

namespace lockstep {

class RoomProgress {
 public:
  using Choices = std::array<uint64_t, 3>;

  explicit RoomProgress(SaveRam& memory) : memory_(memory) {}
  bool open(const std::string& path);
  const Choices& choices() const { return ids_; }
  bool restore(uint64_t id);
  bool capture();
  bool commit();

 private:
  SaveRam& memory_;
  std::string path_;
  size_t size_ = 0;
  uint64_t initial_ = 0;
  Choices ids_{};
  std::array<std::vector<uint8_t>, 3> saves_;
};

}  // namespace lockstep
