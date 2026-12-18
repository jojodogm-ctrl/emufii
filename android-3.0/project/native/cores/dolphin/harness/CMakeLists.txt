# Built from inside Dolphin's tree: configure Dolphin with
#   -DEMUFII_LOCKSTEP_HARNESS_DIR=<this directory>
# after applying ../patches/*.patch.
get_filename_component(EMUFII_NATIVE "${CMAKE_CURRENT_LIST_DIR}/../../.." ABSOLUTE)

add_library(emufii_dolphin_core STATIC DolphinCore.cpp DolphinCore.h dolphin_input.h)
target_include_directories(emufii_dolphin_core PUBLIC
  ${CMAKE_CURRENT_LIST_DIR}
  ${EMUFII_NATIVE}/lockstep/include)
target_link_libraries(emufii_dolphin_core PUBLIC core uicommon xxhash::xxhash)

if(MSVC)
  set_source_files_properties(../android/embedded.cpp PROPERTIES COMPILE_OPTIONS /EHsc)
else()
  set_source_files_properties(../android/embedded.cpp PROPERTIES COMPILE_OPTIONS -fexceptions)
endif()

if(ANDROID)
  add_library(emufii_dolphin SHARED ../android/embedded.cpp ../android/wii_banner.cpp)
  set_source_files_properties(../android/wii_banner.cpp PROPERTIES COMPILE_OPTIONS -fexceptions)
  target_link_libraries(emufii_dolphin PRIVATE emufii_dolphin_core androidcommon android log)
  if(EMUFII_NO_COMPANION)
    target_compile_definitions(emufii_dolphin PRIVATE EMUFII_NO_COMPANION=1)
    get_target_property(video_source videocommon SOURCE_DIR)
    set_source_files_properties("${video_source}/CompanionCapture.cpp" TARGET_DIRECTORY videocommon
      PROPERTIES HEADER_FILE_ONLY TRUE)
    target_include_directories(videocommon BEFORE PRIVATE "${CMAKE_CURRENT_LIST_DIR}/../android/no-companion")
  else()
    set(WIIDS_ART_ZLIB_TARGET ZLIB::ZLIB)
    add_subdirectory("${EMUFII_NATIVE}/companions/wiids/art" "${CMAKE_CURRENT_BINARY_DIR}/wiids-art")
    target_compile_options(wiids_art PRIVATE -fexceptions)
    set_source_files_properties(../android/companion_assets.cpp PROPERTIES COMPILE_OPTIONS -fexceptions)
    target_sources(emufii_dolphin PRIVATE ../android/companion_assets.cpp)
    target_link_libraries(emufii_dolphin PRIVATE wiids_art)
  endif()
  target_link_options(emufii_dolphin PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
  set_target_properties(emufii_dolphin PROPERTIES CXX_VISIBILITY_PRESET hidden
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/emufii-lib")
elseif(IOS)
  # iPhone: the same module as a dylib the app embeds as emufii_dolphin.framework and opens with dlopen.
  # The host hands it a CAMetalLayer; Dolphin's Metal backend draws and presents into it.
  add_library(emufii_dolphin SHARED ../android/embedded.cpp)
  target_link_libraries(emufii_dolphin PRIVATE emufii_dolphin_core
    "-framework Foundation" "-framework CoreFoundation" "-framework Metal" "-framework QuartzCore"
    "-framework Security" "-framework SystemConfiguration" "-framework CoreAudio" "-framework AudioToolbox"
    iconv resolv)
  target_link_options(emufii_dolphin PRIVATE -Wl,-dead_strip)
  set_target_properties(emufii_dolphin PROPERTIES CXX_VISIBILITY_PRESET hidden
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/emufii-lib")
else()
  add_executable(dolphin-plugin-smoke ../android/embedded.cpp ../android/smoke.cpp)
  target_link_libraries(dolphin-plugin-smoke PRIVATE emufii_dolphin_core)
  add_executable(dolphin-lockstep-probe probe_main.cpp host_stubs.cpp)
  target_link_libraries(dolphin-lockstep-probe PRIVATE emufii_dolphin_core)
  set(LOCKSTEP_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
  set(LOCKSTEP_BUILD_TESTS OFF CACHE BOOL "" FORCE)
  add_subdirectory("${EMUFII_NATIVE}/lockstep" "${CMAKE_CURRENT_BINARY_DIR}/engine")
  add_executable(dolphin-lockstep-session "${EMUFII_NATIVE}/lockstep/tools/headless.cpp" host_stubs.cpp)
  target_compile_definitions(dolphin-lockstep-session PRIVATE LOCKSTEP_HAVE_DOLPHIN=1)
  target_link_libraries(dolphin-lockstep-session PRIVATE emufii_dolphin_core lockstep_libretro)
endif()
