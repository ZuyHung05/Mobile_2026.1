cmake_minimum_required(VERSION 3.22.1)
project(gpu_partition_probe LANGUAGES CXX)

add_library(gpu_partition_probe SHARED gpu_partition_probe.cpp)

target_compile_features(gpu_partition_probe PRIVATE cxx_std_17)
target_compile_options(gpu_partition_probe PRIVATE -Wall -Wextra -Werror)

# libdl is used to resolve the LiteRT C API symbols at runtime. The probe deliberately does not
# link against the AAR's .so files: their names/locations are packaging details, and linking
# statically would also force one particular LiteRT build into this module.
target_link_libraries(gpu_partition_probe PRIVATE dl)
