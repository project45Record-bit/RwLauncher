cmake_minimum_required(VERSION 3.22.1)
project(discord_rpc_bridge LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(discord_rpc_bridge SHARED discord_rpc_bridge.cpp)
find_package(discord_partner_sdk REQUIRED CONFIG)

target_link_libraries(discord_rpc_bridge PRIVATE
    discord_partner_sdk::discord_partner_sdk
    android
    log
)
target_compile_features(discord_rpc_bridge PRIVATE cxx_std_20)
target_compile_options(discord_rpc_bridge PRIVATE -Wall -Wextra -fexceptions -frtti)
