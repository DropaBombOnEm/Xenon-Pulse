# Standalone build with xsdk's toolchain file (see ../BUILD.md):
#   cmake -S . -B build -G Ninja -DCMAKE_TOOLCHAIN_FILE=<xsdk>/cmake/xsdk.cmake -DXSDK_TOOLCHAIN=<prefix> \
#         -DXPAD_SECRET='"yoursecret"' -DXPAD_PORT=7301
#   cmake --build build        ->  build/xpad.xex
cmake_minimum_required(VERSION 3.25)
project(xpad C)
add_library(xpad OBJECT xpad.c)
set_target_properties(xpad PROPERTIES C_STANDARD 17 C_EXTENSIONS ON)
target_compile_options(xpad PRIVATE -Wall -Wextra -ffreestanding -fno-builtin)
if(DEFINED XPAD_SECRET)
  target_compile_definitions(xpad PRIVATE XPAD_SECRET=${XPAD_SECRET})
endif()
if(DEFINED XPAD_PORT)
  target_compile_definitions(xpad PRIVATE XPAD_PORT=${XPAD_PORT})
endif()
# Debug build with the input event trace in xpad.log:  -DXPAD_TRACE=ON
if(XPAD_TRACE)
  target_compile_definitions(xpad PRIVATE XPAD_TRACE=1)
endif()
# 0x91440000 is the base xsdk's own docs use as an example; confirm it is clear of the other plugins you load.
xsdk_add_plugin(xpad BASE 0x91440000)
