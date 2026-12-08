cmake_minimum_required(VERSION 3.22.1)
project(pixelforge_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(pixelforge_engine SHARED
    engine/document.cpp
    engine/compositor.cpp
    engine/tools.cpp
    engine/aseprite_io.cpp
    engine/jni_bridge.cpp
)

target_include_directories(pixelforge_engine PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/engine
)

find_library(log-lib log)
find_library(z-lib z)

target_link_options(pixelforge_engine PRIVATE
    "-Wl,-z,max-page-size=16384"
)

target_link_libraries(pixelforge_engine
    ${log-lib}
    ${z-lib}
)
