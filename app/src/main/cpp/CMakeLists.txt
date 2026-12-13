cmake_minimum_required(VERSION 3.22.1)
project(bitnib_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(bitnib_engine SHARED
    engine/document.cpp
    engine/compositor.cpp
    engine/tools.cpp
    engine/aseprite_io.cpp
    engine/jni_bridge.cpp
    voxel/voxel_volume.cpp
    voxel/voxel_palette.cpp
    voxel/voxel_mesher.cpp
    voxel/voxel_raycast.cpp
    voxel/voxel_tools.cpp
    voxel/vox_io.cpp
    voxel/voxel_jni.cpp
)

target_include_directories(bitnib_engine PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/engine
    ${CMAKE_CURRENT_SOURCE_DIR}/voxel
)

find_library(log-lib log)
find_library(z-lib z)

target_link_options(bitnib_engine PRIVATE
    "-Wl,-z,max-page-size=16384"
)

target_link_libraries(bitnib_engine
    ${log-lib}
    ${z-lib}
)
