#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <span>

namespace emufii_dolphin {

struct PointerMemory {
  std::span<const uint8_t> mem1, mem2;

  const uint8_t* get(uint32_t address, size_t size) const {
    const auto region = address >= 0x90000000 ? mem2 : mem1;
    const uint32_t base = address >= 0x90000000 ? 0x90000000 : 0x80000000;
    if (address < base || size > region.size() || address - base > region.size() - size)
      return nullptr;
    return region.data() + address - base;
  }
  uint32_t word(uint32_t address) const {
    const auto* p = get(address, 4);
    return p ? uint32_t(p[0]) << 24 | uint32_t(p[1]) << 16 | uint32_t(p[2]) << 8 | p[3] : 0;
  }
  float number(uint32_t address) const {
    const auto bits = word(address);
    float value;
    std::memcpy(&value, &bits, sizeof(value));
    return value;
  }
};

struct PointerProjection {
  bool valid = false;
  float gain = 1, offset = 0;
};

class WiiPointerSdk {
 public:
  void reset() { *this = {}; }

  std::array<PointerProjection, 4> update(const PointerMemory& m, uint32_t sda, int seats) {
    std::array<PointerProjection, 4> result{};
    discover(m);
    if (!manager_ || !manager(m, manager_) || !projection_code_ || !ray_vtable_)
      return result;
    bool missing = false;
    for (int seat = 0; seat < std::clamp(seats, 1, 4); ++seat) {
      if (!ray(m, rays_[seat], seat)) { rays_[seat] = 0; missing = true; }
    }
    if (missing) discoverRays(m);
    if (m.word(manager_ + 8) & 1) {
      for (auto& p : result) p.valid = true;
      return result;
    }
    const uint32_t aspect = m.word(sda + aspect_offset_);
    if (aspect > 1) return result;
    const auto* height_data = m.get(sda + height_offset_ + aspect * 2, 2);
    if (!height_data) return result;
    const unsigned height = unsigned(height_data[0]) << 8 | height_data[1];
    const uint32_t root = m.word(sda + camera_offset_);
    const uint32_t camera = m.word(root + 0x14);
    const uint32_t projection = m.word(camera + 0x10);
    if (!m.get(projection, 0x28) || height < 200 || height > 4096) return result;
    const float tan_half_fov = m.number(projection + 0x14);
    const float near_distance = m.number(projection + 0x18);
    const float camera_offset = m.number(projection + 0x24);
    if (!std::isfinite(tan_half_fov) || tan_half_fov <= 0 || tan_half_fov > 10 ||
        !std::isfinite(near_distance) || near_distance <= 0 || !std::isfinite(camera_offset))
      return result;
    for (int seat = 0; seat < 4; ++seat) {
      if (!ray(m, rays_[seat], seat)) continue;
      const float scale = m.number(rays_[seat] + 0x44);
      const float gain = height / (2 * scale), offset = -camera_offset / scale;
      if (gain >= .1f && gain <= 4 && std::abs(offset) < 1)
        result[seat] = {true, gain, offset};
    }
    return result;
  }

  static bool project(const PointerProjection& p, float u, float v, uint8_t* record) {
    if (!record || !p.valid || !std::isfinite(u) || !std::isfinite(v) || u < 0 || u > 1 || v < 0 || v > 1 ||
        !std::isfinite(p.gain) || !std::isfinite(p.offset)) return false;
    // KPAD's normalized DPD range is 0.24 * 1024; its top-bar pitch bias is 0.075 * 1024.
    const int x = int(std::lround(511.5 - 245.76 * (2 * u - 1)));
    const int y = int(std::lround(460.3 + 245.76 * ((2 * v - 1) * p.gain + p.offset)));
    if (x < 40 || x > 983 || y < 0 || y > 767) return false;
    for (int i = 0; i < 4; ++i) {
      const int px = i < 2 ? x + (i ? 40 : -40) : 1023;
      const int py = i < 2 ? y : 1023;
      record[18 + i * 3] = uint8_t(px);
      record[19 + i * 3] = uint8_t(py);
      record[20 + i * 3] = uint8_t(5 | ((px >> 8) << 4) | ((py >> 8) << 6));
    }
    return true;
  }

 private:
  static bool code(uint32_t address) {
    return address >= 0x80004000 && address < 0x81800000 && !(address & 3);
  }
  static bool effect(const PointerMemory& m, uint32_t address, int seat, int kind) {
    const auto* p = m.get(address, 0x80);
    if (!p || !code(m.word(address)) || m.word(address + 0x24) != 15 ||
        m.word(address + 0x28) != 1) return false;
    char expected[32] = "def_cursor_normal_1p";
    expected[18] += char(seat);
    if (kind == 1) std::strcat(expected, "_blur");
    if (kind == 2) std::strcpy(expected, "def_cursor_normal_sd");
    const char* name = reinterpret_cast<const char*>(p + 4);
    if (std::memcmp(name, expected, std::strlen(expected) + 1) == 0) return true;
    if (kind == 0) {
      std::strcat(expected, "_n");
      return std::memcmp(name, expected, std::strlen(expected) + 1) == 0;
    }
    return false;
  }
  static bool manager(const PointerMemory& m, uint32_t address) {
    if (!m.get(address, 0xb8) || !code(m.word(address)) ||
        m.word(address + 8) > 0xfff || m.word(address + 0x60) > 1000 ||
        m.word(address + 0x60) == 0) return false;
    for (int seat = 0; seat < 4; ++seat) {
      const int32_t index = int32_t(m.word(address + 0x20 + seat * 4));
      if (index < -1 || index > 3 || m.word(address + 0x30 + seat * 4) > 2) return false;
      for (int kind = 0; kind < 3; ++kind)
        if (!effect(m, m.word(address + 0x88 + kind * 16 + seat * 4), seat, kind)) return false;
    }
    return true;
  }
  static bool constructor(const PointerMemory& m, uint32_t address) {
    constexpr std::array<uint32_t, 15> words{
      0x9421ffd0, 0x7c0802a6, 0x90010034, 0xbf010010, 0x7c7f1b78, 0x38600028,
      0x48000001, 0x2c030000, 0x41820010, 0x38800000, 0x38a0000a, 0x48000001,
      0x907f0040, 0x38600018, 0x48000001};
    if (!code(address) || !m.get(address, words.size() * 4)) return false;
    for (size_t i = 0; i < words.size(); ++i) {
      const uint32_t mask = i == 6 || i == 11 || i == 14 ? 0xfc000003 : 0xffffffff;
      if ((m.word(address + uint32_t(i) * 4) & mask) != words[i]) return false;
    }
    return true;
  }
  bool projectionCode(const PointerMemory& m, uint32_t address) {
    constexpr std::array<uint32_t, 18> words{
      0x808d0000, 0x3c004330, 0x80ad0000, 0x386d0000, 0x5484083c, 0x90010050,
      0x7c63222e, 0x80a50014, 0x90610054, 0x80850010, 0xc0420000, 0xc0640018,
      0xc8220000, 0xc8010050, 0xefa3102a, 0xc0440014, 0xec200828, 0xc0020000};
    for (size_t i = 0; i < words.size(); ++i) {
      const bool immediate = i == 0 || i == 2 || i == 3 || i == 10 || i == 12 || i == 17;
      if ((m.word(address + uint32_t(i) * 4) & (immediate ? 0xffff0000 : 0xffffffff)) != words[i])
        return false;
    }
    aspect_offset_ = int16_t(m.word(address));
    camera_offset_ = int16_t(m.word(address + 8));
    height_offset_ = int16_t(m.word(address + 12));
    return true;
  }
  void discover(const PointerMemory& m) {
    if (projection_code_ && !projectionCode(m, projection_code_)) { projection_code_ = 0; scan_ = 0x4000; }
    if (ray_vtable_ && !constructor(m, m.word(ray_vtable_ + 12))) { ray_vtable_ = 0; rays_ = {}; scan_ = 0x4000; }
    if (manager_ && manager(m, manager_) && projection_code_ && ray_vtable_) return;
    if (manager_ && !manager(m, manager_)) { manager_ = 0; scan_ = 0x4000; retry_ = 0; }
    if (retry_) { --retry_; return; }
    const uint32_t end = uint32_t(std::min<size_t>(m.mem1.size(), scan_ + 512 * 1024));
    for (uint32_t at = scan_; at + 0xb8 < end; at += 4) {
      const uint32_t address = 0x80000000 + at;
      const uint32_t word = m.word(address);
      if (!manager_ && code(word) && manager(m, address)) {
        manager_candidate_ = address; ++manager_matches_;
      }
      if (!projection_code_ && (word & 0xffff0000) == 0x808d0000 && projectionCode(m, address)) {
        projection_candidate_ = address; ++projection_matches_;
      }
      if (!ray_vtable_ && word == 0 && m.word(address + 4) == 0 &&
          code(m.word(address + 8)) && constructor(m, m.word(address + 12))) {
        vtable_candidate_ = address; ++vtable_matches_;
      }
    }
    scan_ = end > 0xb8 ? end - 0xb8 : end;
    if (end != m.mem1.size()) return;
    if (manager_matches_ == 1) manager_ = manager_candidate_;
    if (projection_matches_ == 1) projection_code_ = projection_candidate_;
    if (vtable_matches_ == 1) ray_vtable_ = vtable_candidate_;
    manager_matches_ = projection_matches_ = vtable_matches_ = 0;
    scan_ = 0x4000;
    retry_ = 240;
  }
  bool ray(const PointerMemory& m, uint32_t address, int seat) const {
    if (!address || !m.get(address, 0x78) || m.word(address) != ray_vtable_) return false;
    const uint32_t samples = m.word(address + 0x40);
    if (!m.get(samples, 0x28) || m.word(samples) != uint32_t(seat)) return false;
    const unsigned count = m.word(samples + 4);
    if (count == 0 || count > 64 || !m.get(m.word(samples + 0x18), count * 8)) return false;
    const float scale = m.number(address + 0x44);
    return std::isfinite(scale) && scale >= 100 && scale < 4096;
  }
  void discoverRays(const PointerMemory& m) {
    if (ray_retry_) { --ray_retry_; return; }
    const auto region = ray_scan_mem2_ ? m.mem2 : m.mem1;
    const uint32_t base = ray_scan_mem2_ ? 0x90000000 : 0x80000000;
    const uint32_t end = uint32_t(std::min<size_t>(region.size(), ray_scan_ + 2 * 1024 * 1024));
    for (uint32_t at = ray_scan_; at + 4 <= end; at += 4) {
      const uint32_t address = base + at;
      if (m.word(address) != ray_vtable_) continue;
      for (int seat = 0; seat < 4; ++seat) {
        if (ray(m, address, seat)) {
          ray_candidates_[seat] = address; ++ray_matches_[seat];
        }
      }
    }
    ray_scan_ = end;
    if (end != region.size()) return;
    ray_scan_ = 0;
    ray_scan_mem2_ = !ray_scan_mem2_;
    if (ray_scan_mem2_) return;
    for (int seat = 0; seat < 4; ++seat) {
      rays_[seat] = ray_matches_[seat] == 1 ? ray_candidates_[seat] : 0;
      ray_matches_[seat] = 0;
    }
    ray_retry_ = 60;
  }

  uint32_t manager_ = 0, projection_code_ = 0, ray_vtable_ = 0;
  uint32_t scan_ = 0x4000, ray_scan_ = 0;
  bool ray_scan_mem2_ = false;
  uint32_t manager_candidate_ = 0, projection_candidate_ = 0, vtable_candidate_ = 0;
  unsigned manager_matches_ = 0, projection_matches_ = 0, vtable_matches_ = 0;
  unsigned retry_ = 0, ray_retry_ = 0;
  int16_t aspect_offset_ = 0, height_offset_ = 0, camera_offset_ = 0;
  std::array<uint32_t, 4> rays_{}, ray_candidates_{};
  std::array<unsigned, 4> ray_matches_{};
};
}
