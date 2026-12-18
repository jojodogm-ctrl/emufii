cmake_minimum_required(VERSION 3.22.1)
project(emufiidiscord CXX)

option(EMUFII_DISCORD_SDK "Build the Discord Social SDK bridge" ON)
if(NOT EMUFII_DISCORD_SDK)
    return()
endif()

# Only configured when the build passes -Pemufii.discordSdkAar: the AAR ships
# the headers and libdiscord_partner_sdk.so as a Prefab package.
find_package(discord_partner_sdk REQUIRED CONFIG)

add_library(emufiidiscord SHARED discord_jni.cpp)
set_target_properties(emufiidiscord PROPERTIES CXX_STANDARD 17 CXX_STANDARD_REQUIRED ON
    CXX_VISIBILITY_PRESET hidden)
target_link_libraries(emufiidiscord PRIVATE discord_partner_sdk::discord_partner_sdk log)
