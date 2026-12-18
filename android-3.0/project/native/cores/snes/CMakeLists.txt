# Supafaust (Mednafen snes_faust, libretro port) built as a shared library, plus the
# SnesCore wrapper and the determinism harness. The core's sources are not in this
# repository: fetch.sh clones them at the pinned commit, and SUPAFAUST_DIR points here.
#
# Linux:   cmake -S . -B build -DSUPAFAUST_DIR=<checkout> && cmake --build build -j
# Android: add -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake
#          -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-31
cmake_minimum_required(VERSION 3.16)
project(emufii_snes CXX)

set(SUPAFAUST_DIR "" CACHE PATH "Supafaust checkout made by fetch.sh")
if(NOT EXISTS "${SUPAFAUST_DIR}/mednafen/snes_faust/snes.cpp")
  message(FATAL_ERROR "SUPAFAUST_DIR does not hold a Supafaust checkout: run fetch.sh first")
endif()
option(SNES_BUILD_HARNESS "Build snes_harness" ON)

if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

set(M "${SUPAFAUST_DIR}/mednafen")
# Makefile.common of the pinned commit, POSIX threading.
set(SUPAFAUST_SOURCES
  ${M}/mednafen.cpp ${M}/endian.cpp ${M}/git.cpp ${M}/error.cpp ${M}/settings.cpp
  ${M}/mempatcher.cpp ${M}/state.cpp ${M}/string/string.cpp ${M}/Stream.cpp
  ${M}/FileStream.cpp ${M}/VirtualFS.cpp ${M}/NativeVFS.cpp ${M}/ExtMemStream.cpp
  ${M}/MemoryStream.cpp ${M}/sound/DSPUtility.cpp ${M}/sound/OwlResampler.cpp
  ${M}/video/convert.cpp ${M}/video/Deinterlacer_Blend.cpp ${M}/video/Deinterlacer_Simple.cpp
  ${M}/video/Deinterlacer.cpp ${M}/video/surface.cpp ${M}/cheat_formats/snes.cpp
  ${M}/hash/sha1.cpp ${M}/hash/sha256.cpp ${M}/MTStreamReader.cpp
  ${M}/mthreading/MThreading_POSIX.cpp
  ${M}/snes_faust/apu.cpp ${M}/snes_faust/cpu.cpp ${M}/snes_faust/ppu.cpp
  ${M}/snes_faust/ppu_mt.cpp ${M}/snes_faust/ppu_mtrender.cpp ${M}/snes_faust/cart.cpp
  ${M}/snes_faust/input.cpp ${M}/snes_faust/snes.cpp ${M}/snes_faust/cart/dsp1.cpp
  ${M}/snes_faust/cart/dsp2.cpp ${M}/snes_faust/cart/sdd1.cpp ${M}/snes_faust/cart/cx4.cpp
  ${M}/snes_faust/cart/superfx.cpp ${M}/snes_faust/cart/sa1.cpp
  ${M}/snes_faust/cart/sa1cpu.cpp ${M}/snes_faust/msu1.cpp ${M}/snes_faust/ppu_st.cpp
  ${SUPAFAUST_DIR}/libretro.cpp)

# The libretro name the frontends use; RetroArch would load the same file.
add_library(mednafen_supafaust_libretro SHARED ${SUPAFAUST_SOURCES})
set_target_properties(mednafen_supafaust_libretro PROPERTIES PREFIX "" CXX_STANDARD 11
  CXX_VISIBILITY_PRESET hidden)
target_include_directories(mednafen_supafaust_libretro PRIVATE
  ${SUPAFAUST_DIR} ${M} ${M}/include)
# Upstream flags. No -ffast-math/-Ofast: the classic_* targets use it, we do not.
target_compile_definitions(mednafen_supafaust_libretro PRIVATE
  LSB_FIRST PSS_STYLE=1 __LIBRETRO__ WANT_SNES_FAUST_EMU _GNU_SOURCE=1
  "GIT_VERSION=\" 642d1d1\"")
target_compile_options(mednafen_supafaust_libretro PRIVATE -fsigned-char -fwrapv -O2)
find_package(Threads REQUIRED)
target_link_libraries(mednafen_supafaust_libretro PRIVATE Threads::Threads)
target_link_options(mednafen_supafaust_libretro PRIVATE
  -Wl,--no-undefined -Wl,--version-script=${SUPAFAUST_DIR}/link.T)
if(ANDROID)
  # 16 KB pages, Android 15+.
  target_link_options(mednafen_supafaust_libretro PRIVATE -Wl,-z,max-page-size=16384)
endif()

# Wrapper, linked into the engine; it dlopens the core above.
add_library(snes_core STATIC snes_core.cpp)
set_target_properties(snes_core PROPERTIES CXX_STANDARD 17 POSITION_INDEPENDENT_CODE ON)
target_include_directories(snes_core PUBLIC ${CMAKE_CURRENT_SOURCE_DIR} ${SUPAFAUST_DIR})
target_link_libraries(snes_core PUBLIC ${CMAKE_DL_LIBS})

if(SNES_BUILD_HARNESS)
  add_executable(snes_harness harness.cpp)
  set_target_properties(snes_harness PROPERTIES CXX_STANDARD 17)
  target_link_libraries(snes_harness PRIVATE snes_core)
endif()
