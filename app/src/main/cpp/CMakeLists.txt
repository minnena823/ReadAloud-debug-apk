cmake_minimum_required(VERSION 3.22.1)
project(readaloud_piper LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(piper_plus SHARED IMPORTED)
set_target_properties(piper_plus PROPERTIES
    IMPORTED_LOCATION "${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libpiper_plus.so")

add_library(piper_plus_jni SHARED piper_plus_jni.cpp)
target_include_directories(piper_plus_jni PRIVATE ${CMAKE_SOURCE_DIR})
target_link_libraries(piper_plus_jni PRIVATE piper_plus android log)

# ---- Yomitan 词典查询(hoshidicts, MIT)。源码在构建时按固定版本从 GitHub 拉取 ----
include(FetchContent)
FetchContent_Declare(hoshidicts
    GIT_REPOSITORY https://github.com/Manhhao/hoshidicts.git
    GIT_TAG af99b554cd4ab289aa65e16fd2a4eea0d3870d3b)
FetchContent_GetProperties(hoshidicts)
if(NOT hoshidicts_POPULATED)
    FetchContent_Populate(hoshidicts)
    add_subdirectory(${hoshidicts_SOURCE_DIR} ${hoshidicts_BINARY_DIR} EXCLUDE_FROM_ALL)
endif()
# 调试包默认不优化,导入大词典会慢十几倍,这里单独打开
foreach(t hoshidicts libzstd_static libdeflate_static)
    target_compile_options(${t} PRIVATE -O2)
endforeach()

add_library(yomi_jni SHARED yomi_jni.cpp)
set_target_properties(yomi_jni PROPERTIES CXX_STANDARD 23)
target_compile_options(yomi_jni PRIVATE -O2)
target_link_libraries(yomi_jni PRIVATE hoshidicts android log)
