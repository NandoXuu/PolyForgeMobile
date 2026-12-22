cmake_minimum_required(VERSION 3.22.1)
project(polyforge_native LANGUAGES CXX)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(FetchContent)
set(MANIFOLD_PAR OFF CACHE BOOL "" FORCE)
set(MANIFOLD_TEST OFF CACHE BOOL "" FORCE)
set(MANIFOLD_CBIND OFF CACHE BOOL "" FORCE)
set(MANIFOLD_PYBIND OFF CACHE BOOL "" FORCE)
set(MANIFOLD_JSBIND OFF CACHE BOOL "" FORCE)
set(MANIFOLD_CROSS_SECTION OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    manifold
    GIT_REPOSITORY https://github.com/elalish/manifold.git
    GIT_TAG v3.4.1
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(manifold)

add_library(polyforge_native SHARED boolean_jni.cpp)
target_compile_features(polyforge_native PRIVATE cxx_std_17)
target_link_libraries(polyforge_native PRIVATE manifold)
