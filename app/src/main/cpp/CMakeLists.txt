cmake_minimum_required(VERSION 3.22)
project(rifejni CXX)

# ncnn prebuilt diunduh oleh workflow ke folder ini
set(ncnn_DIR ${CMAKE_CURRENT_SOURCE_DIR}/ncnn/${ANDROID_ABI}/lib/cmake/ncnn)
find_package(ncnn REQUIRED)

set(SHADERS
    rife_preproc rife_postproc rife_preproc_tta rife_postproc_tta
    rife_flow_tta_avg rife_v2_flow_tta_avg rife_v4_flow_tta_avg
    rife_flow_tta_temporal_avg rife_v2_flow_tta_temporal_avg rife_v4_flow_tta_temporal_avg
    rife_out_tta_temporal_avg rife_v4_timestep rife_v4_timestep_tta
    warp warp_pack4 warp_pack8)

set(HEADERS)
foreach(s ${SHADERS})
    set(h ${CMAKE_CURRENT_BINARY_DIR}/${s}.comp.hex.h)
    add_custom_command(
        OUTPUT ${h}
        COMMAND ${CMAKE_COMMAND} -DSHADER_SRC=${CMAKE_CURRENT_SOURCE_DIR}/${s}.comp -DSHADER_COMP_HEADER=${h} -P ${CMAKE_CURRENT_SOURCE_DIR}/generate_shader_comp_header.cmake
        DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/${s}.comp)
    list(APPEND HEADERS ${h})
endforeach()

add_library(rifejni SHARED jni.cpp rife.cpp warp.cpp ${HEADERS})
target_include_directories(rifejni PRIVATE ${CMAKE_CURRENT_BINARY_DIR})
target_link_libraries(rifejni ncnn log)
