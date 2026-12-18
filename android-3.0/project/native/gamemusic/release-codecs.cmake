find_program(EMUFII_PYTHON NAMES py python3 python REQUIRED)
get_filename_component(python_name "${EMUFII_PYTHON}" NAME_WE)
set(python_args "")
if(python_name STREQUAL "py")
  set(python_args -3)
endif()

set(selector "${CMAKE_CURRENT_LIST_DIR}/release_codecs.py")
file(GLOB_RECURSE decoder_inputs CONFIGURE_DEPENDS "${vgm}/*.c" "${vgm}/*.h")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${selector}" ${decoder_inputs})
execute_process(
  COMMAND "${EMUFII_PYTHON}" ${python_args} -I -B "${selector}" "${vgm}" "${CMAKE_CURRENT_BINARY_DIR}"
  RESULT_VARIABLE status OUTPUT_VARIABLE selected OUTPUT_STRIP_TRAILING_WHITESPACE)
if(NOT status EQUAL 0 OR NOT selected MATCHES "^decoders-[0-9a-f]+$")
  message(FATAL_ERROR "Failed to verify the Android music decoder sources")
endif()
set(vgm "${CMAKE_CURRENT_BINARY_DIR}/${selected}")
