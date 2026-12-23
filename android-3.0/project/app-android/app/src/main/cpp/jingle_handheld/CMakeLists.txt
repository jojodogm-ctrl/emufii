# One libretro core handles GB, GBC and GBA cartridges, including BIOS-free startup.
emufii_checkout(mgba https://github.com/mgba-emu/mgba.git 26b7884bc25a5933960f3cdcd98bac1ae14d42e2)
set(LIBMGBA_ONLY ON)
set(BUILD_LIBRETRO ON)
set(SKIP_LIBRARY ON)
add_subdirectory("${mgba_DIR}" mgba EXCLUDE_FROM_ALL)
# Android packages and extracts native libraries named lib*.so.
set_target_properties(mgba_libretro PROPERTIES PREFIX "lib")
target_compile_options(mgba_libretro PRIVATE -O2)

emufii_checkout(sameboy https://github.com/libretro/SameBoy.git aa158a889a48b538a0302873704a34577c8eb67d)
add_subdirectory("${NATIVE}/cores/link" link)
