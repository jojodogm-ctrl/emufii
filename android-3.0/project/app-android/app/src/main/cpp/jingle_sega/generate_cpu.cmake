# cpu_dsl writes the header to the current directory and emits the matching C through stdout.
set(ENV{PYTHONHASHSEED} "0")
execute_process(COMMAND "${PYTHON}" "${SOURCE}/cpu_dsl.py" -d "${DISPATCH}" "${SOURCE}/${CPU}.cpu"
  OUTPUT_FILE "${CPU}.c" RESULT_VARIABLE result)
if(NOT result EQUAL 0)
  file(REMOVE "${CPU}.c" "${CPU}.h")
  message(FATAL_ERROR "BlastEm could not generate its ${CPU} interpreter (${result})")
endif()
