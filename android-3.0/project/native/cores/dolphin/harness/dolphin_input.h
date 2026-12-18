// Seat input records for the Dolphin core. Plain bytes, no Dolphin types, so the
// engine and the app can build and check them without linking Dolphin.
//
// An all-zero record is a connected, idle controller: centred sticks, no button,
// a Wii Remote at rest with no extension and no IR point seen.
#pragma once

#include <cstddef>
#include <cstdint>

namespace dolphin_input {

// GameCube controller, 8 bytes.
//   0-1  u16 LE  buttons, Dolphin's PAD_BUTTON_* / PAD_TRIGGER_* bits:
//                0x0001 Left 0x0002 Right 0x0004 Down 0x0008 Up 0x0010 Z 0x0020 R 0x0040 L
//                0x0100 A 0x0200 B 0x0400 X 0x0800 Y 0x1000 Start
//                0x8000 not connected; 0x0080, 0x2000, 0x4000 must be zero
//   2    i8      main stick X, offset from centre (0x80 + value)
//   3    i8      main stick Y
//   4    i8      C-stick X
//   5    i8      C-stick Y
//   6    u8      L analog
//   7    u8      R analog
// The analog A and B bytes Dolphin carries are derived (0xFF when pressed), as its own
// emulated pad does; the origin bits are Dolphin's to raise, never the wire's.
constexpr size_t GC_SIZE = 8;
constexpr uint16_t GC_BUTTON_MASK = 0x1F7F;
constexpr uint16_t GC_DISCONNECTED = 0x8000;

// Wii Remote as the emulated device will report it, 36 bytes. Not a raw HID report:
// the state Dolphin's mapping produced on the owner's device, so no peer recomputes
// IR or motion from a stick (host floating point and libm differ across devices).
//   0     flags: bits 0-3 extension (0 none, 1 Nunchuk, 2 Classic, 3 Guitar, 4 Drums,
//         5 Turntable, 6 uDraw, 7 Drawsome, 8 Taiko, 9 Shinkansen; Dolphin's
//         DesiredExtensionState variant order), bit 4 MotionPlus present,
//         bit 5 IR camera sees something; bits 6-7 zero
//   1     zero
//   2-3   u16 LE buttons: 0x0001 A 0x0002 B 0x0004 Plus 0x0008 Minus 0x0010 One
//         0x0020 Two 0x0040 Home 0x0100 Up 0x0200 Down 0x0400 Left 0x0800 Right
//   4-9   3 x i16 LE accelerometer X, Y, Z, offset from the remote at rest
//         (Dolphin's DEFAULT_ACCELERATION), 10-bit result clamped to 0..1023
//   10-21 4 x IR point, 3 bytes each, the remote's extended IR format:
//         x low byte, y low byte, then size (bits 0-3) | x high (4-5) | y high (6-7);
//         x = y = 0x3FF means that point is not seen. Ignored when bit 5 is clear.
//   22-27 3 x u16 LE MotionPlus pitch, roll, yaw: bits 0-13 rate, bit 15 slow mode.
//         Ignored when bit 4 is clear.
//   28-33 extension controller data, unencrypted, the extension's 6-byte report
//         (Nunchuk: SX SY AX AY AZ, then buttons and accel low bits). Zero when none.
//   34-35 zero
constexpr size_t WII_SIZE = 36;

// A Wii seat carries both, GameCube pad first: Wii games that take GameCube pads
// (Brawl, Mario Kart Wii) read SI like a GameCube game.
constexpr size_t WII_SEAT_SIZE = GC_SIZE + WII_SIZE;

inline uint16_t rd16(const uint8_t* p) { return uint16_t(p[0] | (p[1] << 8)); }
inline void wr16(uint8_t* p, uint16_t v) { p[0] = uint8_t(v); p[1] = uint8_t(v >> 8); }

// Rejects what a peer must never send: reserved bits set, an unknown extension.
inline bool validGc(const uint8_t* r) {
  return (rd16(r) & ~(GC_BUTTON_MASK | GC_DISCONNECTED)) == 0;
}

inline bool validWii(const uint8_t* r) {
  if ((r[0] & 0xC0) || r[1] || r[34] || r[35])
    return false;
  if ((r[0] & 0x0F) > 9)
    return false;
  if (rd16(r + 2) & ~0x0F7Fu)
    return false;
  for (int i = 0; i < 3; ++i)
    if (rd16(r + 22 + 2 * i) & 0x4000)
      return false;
  return true;
}

}  // namespace dolphin_input
