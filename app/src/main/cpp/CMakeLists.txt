cmake_minimum_required(VERSION 3.22)
project(brain2_cactus C CXX)

# Cactus runtime (prebuilt static library, Apache-2.0) — Needle 3 tool calling on the device.
set(CACTUS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/cactus/android-arm64)
add_library(cactus STATIC IMPORTED)
set_target_properties(cactus PROPERTIES IMPORTED_LOCATION ${CACTUS_DIR}/libcactus.a)

add_library(brain2_cactus SHARED brain2_cactus.c)
target_include_directories(brain2_cactus PRIVATE ${CACTUS_DIR})
target_link_libraries(brain2_cactus cactus log)
set_target_properties(brain2_cactus PROPERTIES LINKER_LANGUAGE CXX)
target_link_options(brain2_cactus PRIVATE -Wl,--gc-sections)
