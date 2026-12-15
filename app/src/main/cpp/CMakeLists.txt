cmake_minimum_required(VERSION 3.22.1)
project(modify_fs LANGUAGES C CXX)
add_library(modify_fs SHARED modify_fs.cpp)
target_compile_features(modify_fs PRIVATE cxx_std_17)
target_compile_options(modify_fs PRIVATE -Wall -Wextra -Werror -fvisibility=hidden)

# Bug-report analysis engine (phonecheck.c): reads a report file and writes plain-text pages.
# 64-bit only: it keeps file offsets in long and is not worth supporting on 32-bit phones.
if(ANDROID_ABI STREQUAL "arm64-v8a" OR ANDROID_ABI STREQUAL "x86_64")
    add_library(ovlog SHARED phonecheck.c)
    target_compile_options(ovlog PRIVATE -O2 -Wall -Wextra)
    target_link_libraries(ovlog log)
endif()
