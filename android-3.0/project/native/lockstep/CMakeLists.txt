cmake_minimum_required(VERSION 3.18)
project(lockstep LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
if(NOT CMAKE_BUILD_TYPE AND NOT CMAKE_CONFIGURATION_TYPES)
  set(CMAKE_BUILD_TYPE RelWithDebInfo)
endif()

option(LOCKSTEP_WITH_ZSTD "Compress snapshots with zstd (fetched); off falls back to zero-run" ON)
option(LOCKSTEP_BUILD_TOOLS "Build lockstep-headless" ON)
option(LOCKSTEP_BUILD_TESTS "Build the tests" ON)
option(LOCKSTEP_FETCH_FCEUMM "Clone and build FCEUmm into the build tree for the NES tests" OFF)
set(LOCKSTEP_FCEUMM_CORE "" CACHE FILEPATH "Absolute FCEUmm library path for the NES tests")
set(LOCKSTEP_FCEUMM_COMMIT "e0f3086a8104f8fbbe49a2615b10401504a9533f" CACHE STRING "FCEUmm commit the scout read")

include(FetchContent)

if(LOCKSTEP_WITH_ZSTD)
  set(ZSTD_BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
  set(ZSTD_BUILD_SHARED OFF CACHE BOOL "" FORCE)
  set(ZSTD_BUILD_STATIC ON CACHE BOOL "" FORCE)
  set(ZSTD_BUILD_TESTS OFF CACHE BOOL "" FORCE)
  set(ZSTD_LEGACY_SUPPORT OFF CACHE BOOL "" FORCE)
  set(ZSTD_MULTITHREAD_SUPPORT OFF CACHE BOOL "" FORCE)
  if(NOT TARGET libzstd_static)
  FetchContent_Declare(zstd
    URL https://github.com/facebook/zstd/releases/download/v1.5.6/zstd-1.5.6.tar.gz
    URL_HASH SHA256=8c29e06cf42aacc1eafc4077ae2ec6c6fcb96a626157e0593d5e82a34fd403c1
    SOURCE_SUBDIR build/cmake
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE)
  FetchContent_MakeAvailable(zstd)
  endif()
endif()

add_library(lockstep STATIC
  src/input_delay.cpp
  src/room_progress.cpp
  src/session.cpp
  src/transport.cpp
  src/util.cpp)
target_include_directories(lockstep PUBLIC include PRIVATE src)
if(LOCKSTEP_WITH_ZSTD)
  target_link_libraries(lockstep PRIVATE libzstd_static)
  target_include_directories(lockstep PRIVATE ${zstd_SOURCE_DIR}/lib)
  target_compile_definitions(lockstep PRIVATE LOCKSTEP_HAVE_ZSTD=1)
else()
  target_compile_definitions(lockstep PRIVATE LOCKSTEP_HAVE_ZSTD=0)
endif()
if(CMAKE_CXX_COMPILER_ID MATCHES "GNU|Clang")
  target_compile_options(lockstep PRIVATE -Wall -Wextra)
endif()

add_library(lockstep_libretro STATIC src/libretro_core.cpp)
target_include_directories(lockstep_libretro PUBLIC include PRIVATE src)
target_link_libraries(lockstep_libretro PUBLIC lockstep ${CMAKE_DL_LIBS})
if(WIN32)
  target_compile_definitions(lockstep PRIVATE WIN32_LEAN_AND_MEAN NOMINMAX)
  target_compile_definitions(lockstep_libretro PRIVATE WIN32_LEAN_AND_MEAN NOMINMAX)
  target_link_libraries(lockstep PRIVATE ws2_32)
endif()

if(LOCKSTEP_BUILD_TOOLS)
  add_executable(lockstep-headless tools/headless.cpp)
  target_link_libraries(lockstep-headless PRIVATE lockstep_libretro)
  set(LOCKSTEP_N64_SOURCE "" CACHE PATH "Pinned Mupen64Plus-Next source for the N64 runner")
  if(LOCKSTEP_N64_SOURCE)
    target_sources(lockstep-headless PRIVATE ../cores/n64/n64_core.cpp)
    target_include_directories(lockstep-headless PRIVATE ../cores/n64 "${LOCKSTEP_N64_SOURCE}/libretro-common/include")
    target_compile_definitions(lockstep-headless PRIVATE LOCKSTEP_HAVE_N64=1 VK_NO_PROTOTYPES)
  endif()
endif()

if(LOCKSTEP_FETCH_FCEUMM)
  include(ExternalProject)
  ExternalProject_Add(fceumm
    GIT_REPOSITORY https://github.com/libretro/libretro-fceumm.git
    GIT_TAG ${LOCKSTEP_FCEUMM_COMMIT}
    CONFIGURE_COMMAND ""
    BUILD_COMMAND make -j4
    BUILD_IN_SOURCE TRUE
    INSTALL_COMMAND "")
  ExternalProject_Get_Property(fceumm SOURCE_DIR)
  set(LOCKSTEP_FCEUMM_CORE ${SOURCE_DIR}/fceumm_libretro.so CACHE FILEPATH "" FORCE)
endif()

if(LOCKSTEP_BUILD_TESTS)
  enable_testing()
  add_subdirectory(tests)
endif()
