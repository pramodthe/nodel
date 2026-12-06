cmake_minimum_required(VERSION 3.22.1)
project(server_bridge CXX)

# A tiny bridge that opens llama.cpp's server library (in jniLibs, fetched by scripts/fetch-llama-android.sh) and calls
# it. Nothing is linked at build time: the library is opened when an engine starts.
add_library(server_bridge SHARED server_bridge.cpp)
target_link_libraries(server_bridge log dl)
