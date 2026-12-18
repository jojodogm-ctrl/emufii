# Only the standalone codec is used to play PSP menu sounds.
emufii_checkout(ppsspp https://github.com/hrydgard/ppsspp.git 1cd06ff11dd7010123e0b5ada244f76597c42ea5)
set(codec "${ppsspp_DIR}/ext/at3_standalone")
add_library(emufii_atrac SHARED atrac_jni.cpp codec_platform.cpp
  ${codec}/atrac.cpp ${codec}/atrac3.cpp ${codec}/atrac3plus.cpp
  ${codec}/atrac3plusdec.cpp ${codec}/atrac3plusdsp.cpp ${codec}/fft.cpp ${codec}/get_bits.cpp)
target_include_directories(emufii_atrac PRIVATE "${codec}" "${ppsspp_DIR}")
target_compile_features(emufii_atrac PRIVATE cxx_std_17)
target_compile_options(emufii_atrac PRIVATE -O2)
set_target_properties(emufii_atrac PROPERTIES CXX_VISIBILITY_PRESET hidden)
target_link_libraries(emufii_atrac PRIVATE log)
