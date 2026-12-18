#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <mutex>

namespace IOS::HLE::PlayerWii
{
struct Key final
{
  Key() = default;
  Key(const Key&) = delete;
  Key& operator=(const Key&) = delete;
  ~Key() { Clear(); }
  void Clear()
  {
    volatile std::uint8_t* p = bytes.data();
    for (std::size_t i = 0; i < bytes.size(); ++i)
      p[i] = 0;
  }
  std::array<std::uint8_t, 16> bytes{};
};

bool MatchesRetail(const Key& key);

class Session final
{
public:
  Session() = default;
  Session(const Session&) = delete;
  Session& operator=(const Session&) = delete;
  ~Session() { Close(); }

  bool Open(const std::uint8_t* data, std::size_t size, bool solo, int seats)
  {
    if (!solo || seats != 1 || !data || size != m_key.bytes.size())
      return false;
    Key candidate;
    std::memcpy(candidate.bytes.data(), data, size);
    if (!MatchesRetail(candidate))
      return false;
    std::lock_guard lock(s_mutex);
    if (s_active || s_next == UINT64_MAX)
      return false;
    m_key.bytes = candidate.bytes;
    m_serial = ++s_next;
    s_active = this;
    return true;
  }

  void Close()
  {
    std::lock_guard lock(s_mutex);
    if (s_active == this)
      s_active = nullptr;
    m_key.Clear();
    m_serial = 0;
  }

  static std::uint64_t Current()
  {
    std::lock_guard lock(s_mutex);
    return s_active ? s_active->m_serial : 0;
  }

  static bool Read(std::uint64_t session, Key& result)
  {
    std::lock_guard lock(s_mutex);
    result.Clear();
    if (!s_active || session == 0 || s_active->m_serial != session)
      return false;
    result.bytes = s_active->m_key.bytes;
    return true;
  }

  static bool CanTransferState(bool wii, bool mios)
  {
    return !wii && !mios && Current() == 0;
  }

private:
  inline static std::mutex s_mutex;
  inline static std::uint64_t s_next = 0;
  inline static Session* s_active = nullptr;
  std::uint64_t m_serial = 0;
  Key m_key;
};
}
