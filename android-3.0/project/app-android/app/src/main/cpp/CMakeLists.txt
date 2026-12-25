# The Emufii engine inside the app: the lockstep library, the JNI bridge, and the libretro cores
# it opens with dlopen. Gradle's externalNativeBuild runs this once per ABI; every shared library
# built here lands in the APK.
#
# Core sources are fetched at the commits the native/ threads pinned, into EMUFII_CORE_SRC, which
# stays outside the repository: core sources are never vendored. Nothing is downloaded at run time.
cmake_minimum_required(VERSION 3.18)
project(emufii_retro C CXX)

set(NATIVE "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../native")
get_filename_component(NATIVE "${NATIVE}" ABSOLUTE)
get_filename_component(REPO "${NATIVE}/.." ABSOLUTE)
set(EMUFII_CORE_SRC "" CACHE PATH "Where pinned core sources are checked out, outside the repository")
set(EMUFII_NATIVE_JOBS 2 CACHE STRING "Parallel jobs for nested core builds")
if(NOT EMUFII_CORE_SRC)
  message(FATAL_ERROR "EMUFII_CORE_SRC is not set (gradle passes emufii.coreSrc or ~/.cache/emufii-cores)")
endif()
get_filename_component(EMUFII_CORE_SRC "${EMUFII_CORE_SRC}" ABSOLUTE)
string(FIND "${EMUFII_CORE_SRC}/" "${REPO}/" _inside)
if(_inside EQUAL 0)
  message(FATAL_ERROR "EMUFII_CORE_SRC is inside the repository: core sources are never vendored")
endif()

set(core_bundle "${EMUFII_CORE_SRC}/android-core-sources.json")
if(EXISTS "${core_bundle}")
  if(NOT EMUFII_PERSONAL_DOLPHIN OR NOT GAMEMUSIC_RELEASE_CODECS)
    message(FATAL_ERROR "The source bundle is prepared for the Android release configuration")
  endif()
  file(READ "${core_bundle}" core_revisions)
  string(JSON format GET "${core_revisions}" format)
  if(NOT format STREQUAL "1")
    message(FATAL_ERROR "Unknown Android core source bundle")
  endif()
  set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${core_bundle}")
  set(FETCHCONTENT_FULLY_DISCONNECTED ON)
  set(FETCHCONTENT_SOURCE_DIR_ZSTD "${CMAKE_BINARY_DIR}/_deps/zstd-src")
  file(COPY "${EMUFII_CORE_SRC}/zstd/" DESTINATION "${FETCHCONTENT_SOURCE_DIR_ZSTD}")
endif()

# No build path in any library: __FILE__ and debug info name these roots instead.
foreach(root "${EMUFII_CORE_SRC}=emufii-cores" "${REPO}=emufii" "${CMAKE_BINARY_DIR}=build" "${ANDROID_NDK}=ndk")
  list(APPEND EMUFII_PATH_MAPS "-ffile-prefix-map=${root}" "-fdebug-prefix-map=${root}" "-fmacro-prefix-map=${root}")
endforeach()
add_compile_options(${EMUFII_PATH_MAPS})
list(JOIN EMUFII_PATH_MAPS " " path_maps)

# 16 KB pages (Android 15+), for every shared library of this build.
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384")

# Pinned checkout: init, fetch the one commit, detach. A checkout at another commit is refused.
function(emufii_checkout name url commit)
  set(dir "${EMUFII_CORE_SRC}/${name}")
  if(DEFINED core_revisions)
    string(JSON revision GET "${core_revisions}" revisions "${name}")
    if(NOT revision STREQUAL commit OR NOT IS_DIRECTORY "${dir}" OR EXISTS "${dir}/.git")
      message(FATAL_ERROR "Expected bundled ${name} sources at ${commit}")
    endif()
    set(${name}_DIR "${dir}" PARENT_SCOPE)
    return()
  endif()
  if(NOT EXISTS "${dir}/.git")
    execute_process(COMMAND git init -q "${dir}" RESULT_VARIABLE r)
    execute_process(COMMAND git -C "${dir}" remote add origin "${url}")
  endif()
  execute_process(COMMAND git -C "${dir}" rev-parse HEAD OUTPUT_VARIABLE head
    OUTPUT_STRIP_TRAILING_WHITESPACE ERROR_QUIET)
  if(NOT head STREQUAL commit)
    execute_process(COMMAND git -C "${dir}" fetch -q --depth 1 origin ${commit} RESULT_VARIABLE r)
    if(NOT r EQUAL 0)
      message(FATAL_ERROR "cannot fetch ${name} ${commit} from ${url}")
    endif()
    execute_process(COMMAND git -C "${dir}" -c core.autocrlf=false checkout -q --detach FETCH_HEAD)
    execute_process(COMMAND git -C "${dir}" rev-parse HEAD OUTPUT_VARIABLE head
      OUTPUT_STRIP_TRAILING_WHITESPACE)
  endif()
  if(NOT head STREQUAL commit)
    message(FATAL_ERROR "${dir} is at ${head}, not ${commit}")
  endif()
  set(${name}_DIR "${dir}" PARENT_SCOPE)
endfunction()

# Engine.
set(LOCKSTEP_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LOCKSTEP_BUILD_TESTS OFF CACHE BOOL "" FORCE)
add_subdirectory("${NATIVE}/lockstep" lockstep)

# NES: FCEUmm, native/lockstep/scripts/build-fceumm.sh's commit. The source list is
# Makefile.common's with HAVE_NTSC (Android.mk's), so the core is the one every build makes.
set(FCEUMM_COMMIT e0f3086a8104f8fbbe49a2615b10401504a9533f)
emufii_checkout(fceumm https://github.com/libretro/libretro-fceumm.git ${FCEUMM_COMMIT})
set(F "${fceumm_DIR}/src")
set(LC "${F}/drivers/libretro/libretro-common")
file(GLOB FCEUMM_BOARDS "${F}/boards/*.c" "${F}/input/*.c")
add_library(fceumm_libretro SHARED ${FCEUMM_BOARDS}
  ${F}/ntsc/nes_ntsc.c
  ${F}/drivers/libretro/libretro.c ${F}/drivers/libretro/libretro_dipswitch.c
  ${F}/cart.c ${F}/cheat.c ${F}/crc32.c ${F}/fceu-endian.c ${F}/fceu-memory.c ${F}/fceu.c
  ${F}/fds.c ${F}/fds_apu.c ${F}/file.c ${F}/filter.c ${F}/general.c ${F}/input.c ${F}/md5.c
  ${F}/nsf.c ${F}/palette.c ${F}/ppu.c ${F}/sound.c ${F}/state.c ${F}/video.c ${F}/vsuni.c
  ${F}/ines.c ${F}/unif.c ${F}/x6502.c
  ${LC}/streams/memory_stream.c
  ${LC}/compat/compat_posix_string.c ${LC}/compat/compat_snprintf.c
  ${LC}/compat/compat_strcasestr.c ${LC}/compat/compat_strl.c ${LC}/compat/fopen_utf8.c
  ${LC}/encodings/encoding_utf.c ${LC}/file/file_path.c ${LC}/file/file_path_io.c
  ${LC}/streams/file_stream.c ${LC}/streams/file_stream_transforms.c ${LC}/string/stdstring.c
  ${LC}/time/rtime.c ${LC}/vfs/vfs_implementation.c)
set_target_properties(fceumm_libretro PROPERTIES PREFIX "lib" C_VISIBILITY_PRESET default)
target_include_directories(fceumm_libretro PRIVATE ${F}/drivers/libretro ${LC}/include ${F}
  ${F}/input ${F}/boards ${F}/ntsc)
# library_version is "(SVN) e0f3086" on every platform: the handshake compares it.
target_compile_definitions(fceumm_libretro PRIVATE __LIBRETRO__ PATH_MAX=1024
  FCEU_VERSION_NUMERIC=9900 FRONTEND_SUPPORTS_RGB565 HAVE_NTSC_FILTER PSS_STYLE=1
  "GIT_VERSION=\" e0f3086\"")
target_compile_options(fceumm_libretro PRIVATE -O2 -w)
target_link_options(fceumm_libretro PRIVATE
  -Wl,--version-script=${F}/drivers/libretro/link.T -Wl,--no-undefined)
target_link_libraries(fceumm_libretro PRIVATE m)

# SNES: Supafaust through native/cores/snes, so its flags are the determinism suite's.
set(SUPAFAUST_COMMIT 642d1d1b6684aa7e306a02a89885f3f5456a5157)
emufii_checkout(supafaust https://github.com/libretro/supafaust.git ${SUPAFAUST_COMMIT})
set(SUPAFAUST_DIR "${supafaust_DIR}" CACHE PATH "" FORCE)
set(SNES_BUILD_HARNESS OFF CACHE BOOL "" FORCE)
add_subdirectory("${NATIVE}/cores/snes" snes)
set_target_properties(mednafen_supafaust_libretro PROPERTIES PREFIX "lib")
# Clang embeds unmapped source paths in anonymous C++ type names, changing the build ID.
if(CMAKE_BUILD_TYPE STREQUAL "RelWithDebInfo")
  target_compile_options(mednafen_supafaust_libretro PRIVATE -gline-directives-only)
  set(n64_debug_flags " -gline-directives-only")
endif()

# Cartridge cores run in the library's private audio-preview process.
add_subdirectory(jingle_handheld)
add_subdirectory(jingle_sega)

# N64: Mupen64Plus-Next, native/cores/n64's commit with patches 0001 (lockstep) and 0003 (no
# GLideN64, no GL), the session build: pure interpreter, cxd4, paraLLEl-RDP on Vulkan.
# Its Android.mk is the only build upstream keeps for this target, so ndk-build runs it. arm64 only:
# the session standard is arm64 against arm64 (native/cores/n64/README.md, section 6).
set(N64_COMMIT 15bada85906593376e8fd697f1b0b3af3a20f512)
set(EMUFII_N64 OFF)
if(ANDROID_ABI STREQUAL "arm64-v8a")
  set(EMUFII_N64 ON)
  emufii_checkout(adrenotools https://github.com/bylaws/libadrenotools.git 8fae8ce254dfc1344527e05301e43f37dea2df80)
  if(NOT DEFINED core_revisions)
    execute_process(COMMAND git -C "${adrenotools_DIR}" submodule update --init --recursive RESULT_VARIABLE r)
    if(NOT r EQUAL 0)
      message(FATAL_ERROR "cannot fetch adrenotools' pinned linker namespace helper")
    endif()
  endif()
  add_subdirectory("${adrenotools_DIR}" adrenotools)
  if(EMUFII_UPSTREAM_TURNIP OR (EMUFII_PERSONAL_DOLPHIN AND GAMEMUSIC_RELEASE_CODECS))
    set(turnip_driver "${EMUFII_CORE_SRC}/turnip-e9a83d530cce/libemufii_turnip.so")
    set(turnip_sha b6907c572bb8fa2631cf53e117aed670c85a18ec9eac64cf4dffde39ca88bf5d)
    if(NOT EXISTS "${turnip_driver}")
      message(FATAL_ERROR "Build the pinned Mesa Turnip driver and supply ${turnip_driver}")
    endif()
  else()
    set(turnip_archive "${EMUFII_CORE_SRC}/turnip-26.0.0-r8.zip")
    set(archive_sha e634db0f929e2205e95511c769071817d0390180ec72c8e690bc76375e813715)
    if(NOT EXISTS "${turnip_archive}")
      file(DOWNLOAD "https://github.com/K11MCH1/AdrenoToolsDrivers/releases/download/v26.0.0-rc08/Turnip_v26.0.0_R8.zip"
        "${turnip_archive}" EXPECTED_HASH "SHA256=${archive_sha}" TLS_VERIFY ON)
    endif()
    file(SHA256 "${turnip_archive}" actual)
    if(NOT actual STREQUAL archive_sha)
      message(FATAL_ERROR "Turnip archive checksum differs from the pinned release")
    endif()
    set(turnip_dir "${EMUFII_CORE_SRC}/turnip-26.0.0-r8")
    file(ARCHIVE_EXTRACT INPUT "${turnip_archive}" DESTINATION "${turnip_dir}" PATTERNS "vulkan.ad07xx.so")
    set(turnip_driver "${turnip_dir}/vulkan.ad07xx.so")
    set(turnip_sha fdd378520022f88b0363dd1f77f6989332730271712621523075fe4eb4de2a09)
  endif()
  set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${turnip_driver}")
  file(SHA256 "${turnip_driver}" driver_sha)
  if(NOT driver_sha STREQUAL turnip_sha)
    message(FATAL_ERROR "Turnip library checksum differs from the pinned release")
  endif()
  file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/turnip_stub.c" "void emufii_turnip_stub(void) {}\n")
  add_library(emufii_turnip SHARED "${CMAKE_CURRENT_BINARY_DIR}/turnip_stub.c")
  set_property(TARGET emufii_turnip APPEND PROPERTY LINK_DEPENDS "${turnip_driver}")
  add_custom_command(TARGET emufii_turnip POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy "${turnip_driver}" "$<TARGET_FILE:emufii_turnip>")
  emufii_checkout(mupen64plus https://github.com/libretro/mupen64plus-libretro-nx.git ${N64_COMMIT})
  # A reset of the shared checkout can leave the patch stamp behind.
  set(patched "")
  set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${mupen64plus_DIR}/Makefile.common")
  foreach(p 0001-emufii-lockstep 0003-drop-gliden64)
    set(patch "${NATIVE}/cores/n64/patches/${p}.patch")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${patch}")
    file(READ "${patch}" text)
    string(REPLACE "\r\n" "\n" text "${text}")
    file(CONFIGURE OUTPUT "${CMAKE_CURRENT_BINARY_DIR}/${p}.patch" CONTENT "${text}" @ONLY NEWLINE_STYLE UNIX)
    string(APPEND patched "${text}")
  endforeach()
  string(SHA256 want "${patched}")
  set(stamp "${mupen64plus_DIR}/.emufii-patches")
  set(have "")
  set(applied 1)
  if(EXISTS "${stamp}")
    file(READ "${stamp}" have)
  endif()
  if(DEFINED core_revisions)
    string(JSON have GET "${core_revisions}" n64Patches)
    if(NOT have STREQUAL want)
      message(FATAL_ERROR "Bundled Mupen64Plus patches differ from the project")
    endif()
    set(stamp "${core_bundle}")
    set(applied 0)
  elseif(have STREQUAL want)
    execute_process(COMMAND git -C "${mupen64plus_DIR}" apply --reverse --check
      "${CMAKE_CURRENT_BINARY_DIR}/0003-drop-gliden64.patch"
      "${CMAKE_CURRENT_BINARY_DIR}/0001-emufii-lockstep.patch"
      RESULT_VARIABLE applied ERROR_QUIET)
  endif()
  if(NOT applied EQUAL 0)
    if(NOT have STREQUAL want)
      execute_process(COMMAND git -C "${mupen64plus_DIR}" reset -q --hard RESULT_VARIABLE r)
      if(NOT r EQUAL 0)
        message(FATAL_ERROR "cannot reset ${mupen64plus_DIR} for a patch update")
      endif()
    endif()
    foreach(p 0001-emufii-lockstep 0003-drop-gliden64)
      execute_process(COMMAND git -C "${mupen64plus_DIR}" apply "${CMAKE_CURRENT_BINARY_DIR}/${p}.patch"
        RESULT_VARIABLE r)
      if(NOT r EQUAL 0)
        message(FATAL_ERROR "patch ${p} does not apply to ${mupen64plus_DIR}")
      endif()
    endforeach()
    file(WRITE "${stamp}" "${want}")
  endif()

  if(CMAKE_HOST_WIN32)
    set(ndk_build "${ANDROID_NDK}/ndk-build.cmd")
  else()
    set(ndk_build "${ANDROID_NDK}/ndk-build")
  endif()
  file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/n64_stub.c" "void emufii_n64_stub(void) {}\n")
  function(add_n64_core target directory parallel_rsp)
    set(out "${CMAKE_CURRENT_BINARY_DIR}/${directory}")
    set(library "${out}/libs/arm64-v8a/libretro.so")
    add_custom_command(OUTPUT "${library}"
      COMMAND "${ndk_build}" -B -C "${mupen64plus_DIR}/libretro/jni"
        "NDK_OUT=${out}/obj" "NDK_LIBS_OUT=${out}/libs"
        APP_ABI=arm64-v8a APP_PLATFORM=android-31
        HAVE_GLIDEN64=0 HAVE_THR_AL=0 HAVE_PARALLEL_RSP=${parallel_rsp} WITH_DYNAREC=
        "APP_CFLAGS=-DEMUFII_LOCKSTEP ${path_maps}" "APP_CPPFLAGS=-DEMUFII_LOCKSTEP${n64_debug_flags}"
        "APP_LDFLAGS=-Wl,-z,max-page-size=16384" "-j${EMUFII_NATIVE_JOBS}"
      DEPENDS "${stamp}" COMMENT "ndk-build ${target}" VERBATIM)
    add_custom_target(${directory}_ndk_build DEPENDS "${library}")
    add_library(${target} SHARED "${CMAKE_CURRENT_BINARY_DIR}/n64_stub.c")
    set_property(TARGET ${target} APPEND PROPERTY LINK_DEPENDS "${library}")
    set_target_properties(${target} PROPERTIES PREFIX "lib")
    add_dependencies(${target} ${directory}_ndk_build)
    add_custom_command(TARGET ${target} POST_BUILD
      COMMAND ${CMAKE_COMMAND} -E copy "${library}" "$<TARGET_FILE:${target}>")
  endfunction()
  add_n64_core(mupen64plus_next_libretro n64 0)
  add_n64_core(mupen64plus_jingle_libretro n64_jingle 1)

  # core-options.cfg goes into the bridge whole: every peer loads the file this APK was built with.
  file(READ "${NATIVE}/cores/n64/core-options.cfg" cfg)
  string(REPLACE "\r\n" "\n" cfg "${cfg}")
  file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/n64_options.h"
    "#pragma once\nstatic const char kN64Options[] = R\"cfg(${cfg})cfg\";\n")
endif()

set(EMUFII_DOLPHIN OFF)
if(ANDROID_ABI STREQUAL "arm64-v8a")
  set(EMUFII_DOLPHIN ON)
  get_filename_component(sdk "${ANDROID_NDK}/../.." ABSOLUTE)
  set(EMUFII_DOLPHIN_NDK "${sdk}/ndk/28.2.13676358" CACHE PATH "Dolphin's Clang 19 toolchain")
  set(host_suffix "")
  if(CMAKE_HOST_WIN32)
    set(host_suffix ".exe")
  endif()
  set(EMUFII_DOLPHIN_CMAKE "${sdk}/cmake/3.31.6/bin/cmake${host_suffix}" CACHE FILEPATH "Dolphin's CMake")
  find_program(EMUFII_PYTHON NAMES py python3 python REQUIRED)
  get_filename_component(python_name "${EMUFII_PYTHON}" NAME_WE)
  set(python_args "")
  if(python_name STREQUAL "py")
    set(python_args -3)
  endif()
  if(NOT EXISTS "${EMUFII_DOLPHIN_NDK}/build/cmake/android.toolchain.cmake" OR NOT EXISTS "${EMUFII_DOLPHIN_CMAKE}")
    message(FATAL_ERROR "Install SDK packages ndk;28.2.13676358 and cmake;3.31.6 for embedded Dolphin")
  endif()
  if(EMUFII_DOLPHIN_BUILD)
    set(dolphin_build "${EMUFII_DOLPHIN_BUILD}")
  else()
    set(dolphin_build "${EMUFII_CORE_SRC}/dolphin-android")
  endif()
  file(GLOB_RECURSE dolphin_inputs CONFIGURE_DEPENDS
    "${NATIVE}/cores/dolphin/android/*" "${NATIVE}/cores/dolphin/harness/*"
    "${NATIVE}/cores/dolphin/patches/*" "${NATIVE}/lockstep/include/*")
  if(EMUFII_WIIDS_COMPANION)
    file(GLOB_RECURSE companion_inputs CONFIGURE_DEPENDS "${NATIVE}/companions/wiids/*")
    list(APPEND dolphin_inputs ${companion_inputs})
  endif()
  if(EMUFII_PERSONAL_DOLPHIN)
    string(APPEND dolphin_build "-player")
    set(dolphin_args --player-keys)
    set(recipe "${NATIVE}/../tools/dolphin-personal")
    list(APPEND dolphin_inputs
      "${recipe}/prepare.py" "${recipe}/inputs.sha256" "${recipe}/overlay.sha256"
      "${recipe}/PlayerWiiKey.h" "${recipe}/../cleanroom/check_dolphin_keys.py")
  endif()
  if(NOT EMUFII_WIIDS_COMPANION)
    string(APPEND dolphin_build "-no-companion")
    list(APPEND dolphin_args --no-companion)
  endif()
  set(dolphin_library "${dolphin_build}/emufii-lib/libemufii_dolphin.so")
  add_custom_command(OUTPUT "${dolphin_library}"
    COMMAND "${EMUFII_PYTHON}" ${python_args} "${NATIVE}/cores/dolphin/android/build.py"
      --source "${EMUFII_CORE_SRC}/dolphin" --build "${dolphin_build}"
      --ndk "${EMUFII_DOLPHIN_NDK}" --cmake "${EMUFII_DOLPHIN_CMAKE}"
      --ninja "${CMAKE_MAKE_PROGRAM}" --jobs "${EMUFII_NATIVE_JOBS}" ${dolphin_args}
    DEPENDS ${dolphin_inputs} "${CMAKE_CURRENT_LIST_FILE}" VERBATIM)
  add_custom_target(dolphin_native_build DEPENDS "${dolphin_library}")
  file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/dolphin_stub.c" "void emufii_dolphin_stub(void) {}\n")
  add_library(emufii_dolphin SHARED "${CMAKE_CURRENT_BINARY_DIR}/dolphin_stub.c")
  set_property(TARGET emufii_dolphin APPEND PROPERTY LINK_DEPENDS "${dolphin_library}")
  add_dependencies(emufii_dolphin dolphin_native_build)
  add_custom_command(TARGET emufii_dolphin POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy "${dolphin_library}" "$<TARGET_FILE:emufii_dolphin>")
endif()

# The bridge. It links no core: it finds them next to itself, in the APK's native library dir.
add_library(emufii_retro SHARED retro_jni.cpp retro_audio.cpp retro_frame_generation.cpp retro_jingle.cpp ds_jingle.cpp link_host.cpp)
target_include_directories(emufii_retro PRIVATE "${NATIVE}")
target_link_libraries(emufii_retro PRIVATE lockstep_libretro android log aaudio)
if(TARGET libzstd_static)
  target_sources(emufii_retro PRIVATE zstd_jni.cpp)
  target_link_libraries(emufii_retro PRIVATE libzstd_static)
endif()
target_compile_options(emufii_retro PRIVATE -Wall -Wextra -O2)
# The cores are dlopened by name, never linked: building the bridge builds them too.
add_dependencies(emufii_retro fceumm_libretro mednafen_supafaust_libretro mgba_libretro blastem_libretro)
add_dependencies(emufii_retro emufii_gb_link emufii_gba_link)
if(EMUFII_N64)
  target_sources(emufii_retro PRIVATE "${NATIVE}/cores/n64/n64_core.cpp")
  target_include_directories(emufii_retro PRIVATE "${NATIVE}/cores/n64"
    "${mupen64plus_DIR}/libretro-common/include" "${CMAKE_CURRENT_BINARY_DIR}")
  target_compile_definitions(emufii_retro PRIVATE EMUFII_N64=1 VK_NO_PROTOTYPES)
  add_dependencies(emufii_retro mupen64plus_next_libretro mupen64plus_jingle_libretro)
  add_dependencies(emufii_retro emufii_turnip)
  target_link_libraries(emufii_retro PRIVATE adrenotools)
endif()

if(EMUFII_DOLPHIN)
  target_sources(emufii_retro PRIVATE gamecube_jingle.cpp)
  target_compile_definitions(emufii_retro PRIVATE EMUFII_DOLPHIN=1)
  if(NOT EMUFII_WIIDS_COMPANION)
    target_compile_definitions(emufii_retro PRIVATE EMUFII_NO_COMPANION=1)
  endif()
  target_include_directories(emufii_retro PRIVATE "${NATIVE}/cores/dolphin/android")
  add_dependencies(emufii_retro emufii_dolphin)
endif()

# The UI threads' core mask, loaded at start, apart from the engine.
add_library(emufii_ui SHARED ui_cores.c)
target_compile_options(emufii_ui PRIVATE -Wall -Wextra)

add_subdirectory(atrac)

# Game music: the music files inside disc and cartridge images, decoded by vgmstream r2168.
emufii_checkout(vgmstream https://github.com/vgmstream/vgmstream.git d9875b1fff307e4759dfb85e49e3d5e6fb196f7c)
emufii_checkout(libchdr https://github.com/rtissera/libchdr.git 72db197125ab29f1ef3bec4066884ec0e10851c8)
set(GAMEMUSIC_VGMSTREAM_DIR "${vgmstream_DIR}" CACHE PATH "" FORCE)
set(GAMEMUSIC_CHDR_DIR "${libchdr_DIR}" CACHE PATH "" FORCE)
# The ATRAC decoder comes from the PPSSPP checkout the cores already use.
set(GAMEMUSIC_PPSSPP_DIR "${EMUFII_CORE_SRC}/ppsspp" CACHE PATH "" FORCE)
add_subdirectory("${NATIVE}/gamemusic" gamemusic)
add_library(emufii_music SHARED music_jni.cpp)
target_link_libraries(emufii_music PRIVATE gamemusic)
target_compile_options(emufii_music PRIVATE -Wall -Wextra -O2)
