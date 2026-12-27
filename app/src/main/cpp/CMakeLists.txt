cmake_minimum_required(VERSION 3.22.1)
project(readaloud_piper LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(piper_plus SHARED IMPORTED)
set_target_properties(piper_plus PROPERTIES
    IMPORTED_LOCATION "${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libpiper_plus.so")

add_library(piper_plus_jni SHARED piper_plus_jni.cpp)
target_include_directories(piper_plus_jni PRIVATE ${CMAKE_SOURCE_DIR})
target_link_libraries(piper_plus_jni PRIVATE piper_plus android log)
