# Native llama.cpp engine for JARVIS. Only built when llama.cpp exists in ./llama.cpp
# (run scripts/fetch_llama_cpp.sh). See DEVELOPMENT_REPORT.md for the llama.cpp API version this was written for.
cmake_minimum_required(VERSION 3.22.1)
project(jarvis_llama LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)

# llama.cpp is far too slow at -O0, so optimise even debug builds.
set(CMAKE_C_FLAGS_DEBUG "${CMAKE_C_FLAGS_DEBUG} -O3")
set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O3")

add_subdirectory(llama.cpp ${CMAKE_BINARY_DIR}/llama.cpp-build)

add_library(jarvis_llama SHARED llama_jni.cpp)
target_include_directories(jarvis_llama PRIVATE llama.cpp/include llama.cpp/ggml/include)
target_link_libraries(jarvis_llama PRIVATE llama ggml android log)
