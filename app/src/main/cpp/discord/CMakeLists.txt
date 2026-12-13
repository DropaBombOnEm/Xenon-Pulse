# Discord's Social SDK AAR ships its native side as a prefab CMake package.
# app/build.gradle.kts must set buildFeatures.prefab = true for this to resolve.
find_package(discord_partner_sdk REQUIRED CONFIG)

add_library(xenonpulse_discord_jni SHARED discord_jni.cpp)

set_target_properties(
    xenonpulse_discord_jni
    PROPERTIES
        CXX_STANDARD 17
        CXX_STANDARD_REQUIRED ON)

target_compile_options(xenonpulse_discord_jni PRIVATE -fvisibility=hidden)

target_link_libraries(xenonpulse_discord_jni PRIVATE discord_partner_sdk::discord_partner_sdk log)

# Required on Android 15+ devices that use 16 KB memory pages.
target_link_options(xenonpulse_discord_jni PRIVATE "-Wl,-z,max-page-size=16384")
