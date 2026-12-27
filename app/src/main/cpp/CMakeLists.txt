cmake_minimum_required(VERSION 3.22.1)
project(ravyar_dsp LANGUAGES C CXX)

file(GLOB RNNOISE_SRCS "${CMAKE_CURRENT_SOURCE_DIR}/rnnoise/src/*.c")
add_library(ravyar_dsp SHARED
    ravyar_dsp.cpp
    ${RNNOISE_SRCS}
)
target_include_directories(ravyar_dsp PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/rnnoise/include
    ${CMAKE_CURRENT_SOURCE_DIR}/rnnoise/src
)
target_compile_definitions(ravyar_dsp PRIVATE RNNOISE_BUILD _GNU_SOURCE)
target_compile_features(ravyar_dsp PRIVATE cxx_std_17)
target_compile_options(ravyar_dsp PRIVATE
    -O3
    $<$<COMPILE_LANGUAGE:C>:-std=gnu99 -Wno-error -Wno-implicit-function-declaration -Wno-incompatible-function-pointer-types -Wno-int-conversion>
)
target_link_options(ravyar_dsp PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(ravyar_dsp m log)
