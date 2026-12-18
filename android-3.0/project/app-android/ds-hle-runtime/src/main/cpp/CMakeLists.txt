cmake_minimum_required(VERSION 3.22.1)
project(emufii_hle_broker LANGUAGES CXX)

# Standalone transport broker only. The pinned emulator .so is never rebuilt
# or linked to this helper; it remains the owner of its original SDK runtime.
add_library(emufii_hle_broker SHARED
    host_broker_jni.cpp
    upstream/src/frontend/wasm/BrowserBroker.cpp)
target_compile_features(emufii_hle_broker PRIVATE cxx_std_17)
target_compile_definitions(emufii_hle_broker PRIVATE NIFI2_PRIVATE_WMSDK_WAN_WINDOW=1)
target_compile_options(emufii_hle_broker PRIVATE -O2 -fexceptions -frtti
    -fvisibility=hidden -fvisibility-inlines-hidden)
# No build path in the library: __FILE__ and debug info name these roots instead.
set(roots "${CMAKE_CURRENT_SOURCE_DIR}=." "${CMAKE_BINARY_DIR}=build")
if(ANDROID_NDK)
    list(APPEND roots "${ANDROID_NDK}=ndk")
endif()
foreach(root IN LISTS roots)
    target_compile_options(emufii_hle_broker PRIVATE
        "-ffile-prefix-map=${root}" "-fdebug-prefix-map=${root}" "-fmacro-prefix-map=${root}")
endforeach()
if(ANDROID AND EMUFII_BROKER_TEST_TRACE)
    target_compile_definitions(emufii_hle_broker PRIVATE NIFI2_PRIVATE_BROKER_FAULT_TRACE=1)
    target_link_libraries(emufii_hle_broker PRIVATE log)
endif()
if(ANDROID)
    target_link_options(emufii_hle_broker PRIVATE "-Wl,-z,max-page-size=16384")
endif()
target_link_options(emufii_hle_broker PRIVATE "-Wl,--exclude-libs,ALL")
target_link_options(emufii_hle_broker PRIVATE "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/host_broker_exports.map")
set_property(TARGET emufii_hle_broker APPEND PROPERTY LINK_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/host_broker_exports.map")
target_include_directories(emufii_hle_broker PRIVATE upstream/src)
