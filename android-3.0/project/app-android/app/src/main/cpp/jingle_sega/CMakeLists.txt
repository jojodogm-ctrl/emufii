# BlastEm's upstream libretro target for Android uses its portable 68K and Z80 interpreters.
emufii_checkout(blastem https://github.com/libretro/blastem.git 1935a96634f89ff43ee43bcdbeb1d7257c70afdb)
find_package(Python3 REQUIRED COMPONENTS Interpreter)

set(blastem_generated)
foreach(cpu m68k z80 sh2 upd78k2)
  set(output "${CMAKE_CURRENT_BINARY_DIR}/${cpu}")
  # Upstream's function-table dispatch keeps the Z80 instructions in separate functions.
  # Clang can optimize these independently when building for Android.
  add_custom_command(OUTPUT "${output}.c" "${output}.h"
    COMMAND "${CMAKE_COMMAND}" "-DPYTHON=${Python3_EXECUTABLE}" "-DSOURCE=${blastem_DIR}"
      "-DCPU=${cpu}" -DDISPATCH=call -P "${CMAKE_CURRENT_SOURCE_DIR}/generate_cpu.cmake"
    DEPENDS "${blastem_DIR}/${cpu}.cpu" "${blastem_DIR}/cpu_dsl.py" "${CMAKE_CURRENT_SOURCE_DIR}/generate_cpu.cmake"
    VERBATIM)
  # A single generated interpreter contains tens of thousands of opcode bodies.
  set_source_files_properties("${output}.c" PROPERTIES COMPILE_OPTIONS "-g0;-w")
  list(APPEND blastem_generated "${output}.c" "${output}.h")
endforeach()

# The libretro entry point reads these two immutable tables from the library.
foreach(data rom.db systems.cfg)
  file(READ "${blastem_DIR}/${data}" contents)
  string(REPLACE "\\" "\\\\" contents "${contents}")
  string(REPLACE "\"" "\\\"" contents "${contents}")
  string(REPLACE "\n" "\\n\"\n\"" contents "${contents}")
  string(REPLACE "." "_" symbol "${data}")
  set(output "${CMAKE_CURRENT_BINARY_DIR}/${data}.c")
  file(GENERATE OUTPUT "${output}" CONTENT "const char ${symbol}_data[] =\n\"${contents}\";\n")
  list(APPEND blastem_generated "${output}")
endforeach()

# LIBOBJS in BlastEm's Makefile, with Android's zlib.
set(blastem_sources
  system genesis vdp io romdb hash xband realtec i2c nor 68kinst disasm
  sega_mapper multi_game megawifi net serialize terminal config tern util paths gst
  gen backend mem arena ym2612 ymf262 ym_common psg wave flac vgm event_log render_audio rf5c164
  saves jcart gen_player coleco pico_pcm ymz263b segacd lc8951 cdimage chdimage
  libchdr/libchdr_bitstream libchdr/libchdr_cdrom libchdr/libchdr_chd libchdr/libchdr_flac
  libchdr/libchdr_huffman libchdr/zstd_stub lzma/LzmaDec cdd_mcu cd_graphics cdd_fader
  sft_mapper mediaplayer laseractive upd78k2_dis pd0178 radica 32x 32x_video
  sh2_decode sh7095 sms i8255 korean_sms_multi z80inst libblastem lib_stubs vfs_file)
list(TRANSFORM blastem_sources PREPEND "${blastem_DIR}/")
list(TRANSFORM blastem_sources APPEND ".c")
set(laser_font "${CMAKE_CURRENT_SOURCE_DIR}/laser_osd.c")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${laser_font}")
file(READ "${laser_font}" laser_source)
string(REPLACE "\r\n" "\n" laser_source "${laser_source}")
string(SHA256 laser_hash "${laser_source}")
if(NOT laser_hash STREQUAL "6abb0d3d1c7c3c8f3bfe3e52e41129251e6aeec9934fd134d5a70795cbc8f33c")
  message(FATAL_ERROR "Review the LaserActive glyphs and update the core bundle")
endif()
if(DEFINED core_revisions)
  set(bundled_font "${blastem_DIR}/osd_font.c")
  set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${bundled_font}")
  file(SHA256 "${bundled_font}" bundled_hash)
  if(NOT bundled_hash STREQUAL laser_hash)
    message(FATAL_ERROR "The BlastEm display source does not match the Android project")
  endif()
endif()
list(APPEND blastem_sources "${laser_font}")
add_library(blastem_libretro SHARED ${blastem_sources} ${blastem_generated})
target_include_directories(blastem_libretro PRIVATE "${blastem_DIR}" "${CMAKE_CURRENT_BINARY_DIR}"
  "${blastem_DIR}/libchdr/include" "${blastem_DIR}/libchdr" "${blastem_DIR}/lzma")
target_compile_definitions(blastem_libretro PRIVATE IS_LIB DISABLE_NUKLEAR NEW_CORE NEW_Z80 HAVE_UNISTD_H HAS_PROC)
target_compile_options(blastem_libretro PRIVATE -std=gnu99 -O2)
target_link_options(blastem_libretro PRIVATE "-Wl,--version-script=${blastem_DIR}/link.T" -Wl,-Bsymbolic)
target_link_libraries(blastem_libretro PRIVATE z m)
