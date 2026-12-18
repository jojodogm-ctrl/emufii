import groovy.json.JsonSlurper
import java.net.URI

plugins {
    id("com.android.library")
}

// The Discord Social SDK is not redistributable from this repository: each
// developer downloads discord_partner_sdk.aar from the Developer Portal and
// points the build at it. Without it the module builds a stub that reports
// DiscordStatus.UNAVAILABLE, so the launcher keeps building everywhere.
val sdkAar = providers.gradleProperty("emufii.discordSdkAar").orNull?.trim()?.takeIf { it.isNotEmpty() }
    ?.let { rootProject.file(it) }
require(sdkAar == null || sdkAar.isFile) { "emufii.discordSdkAar must name the downloaded discord_partner_sdk.aar" }
val discordConfig = rootProject.layout.projectDirectory.file("../shared/discord-application.json")
val applicationId = (JsonSlurper().parseText(providers.fileContents(discordConfig).asText.get()) as Map<*, *>)["id"] as String
val testJoinHost = "coord-test-194-163-153-229.sslip.io"
val testEnvironment = providers.gradleProperty("emufii.test").orNull == "true"

// Launch URL set in the Developer Portal (General > Game launch URL). Discord
// appends /_discord/join?secret=... to it when an invite is accepted on a phone.
val coordinatorUrl = providers.gradleProperty("emufii.coordinatorUrl").orNull
    ?: if (testEnvironment) "https://$testJoinHost" else "https://coord.emufii.xyz"
val launchHost = providers.gradleProperty("emufii.discordJoinHost").orNull?.trim()
val joinHost = launchHost ?: requireNotNull(URI(coordinatorUrl).host) { "The coordinator URL requires a host" }
require(runCatching { URI("https://$joinHost/").host == joinHost }.getOrDefault(false)) {
    "emufii.discordJoinHost is a bare host name"
}

android {
    namespace = "eu.emufii.discord"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "26.3.11579264"
    defaultConfig {
        minSdk = 31
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("boolean", "DISCORD_SDK", "${sdkAar != null}")
        buildConfigField("long", "DISCORD_APPLICATION_ID", "${applicationId}L")
        buildConfigField("String", "DISCORD_JOIN_HOST", "\"$joinHost\"")
        manifestPlaceholders["discordJoinHost"] = joinHost
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        create("preview") {
            initWith(getByName("release"))
            val previewJoinHost = launchHost ?: testJoinHost
            buildConfigField("String", "DISCORD_JOIN_HOST", "\"$previewJoinHost\"")
            manifestPlaceholders["discordJoinHost"] = previewJoinHost
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
        prefab = sdkAar != null
    }
    if (sdkAar != null) {
        externalNativeBuild.cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
        defaultConfig.externalNativeBuild.cmake.arguments += "-DANDROID_STL=c++_shared"
        // Voice permissions and the invite link only exist with the SDK.
        (sourceSets as NamedDomainObjectContainer<com.android.build.api.dsl.AndroidSourceSet>).getByName("main").manifest.srcFile("src/sdk/AndroidManifest.xml")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("androidx.annotation:annotation:1.9.1")
    if (sdkAar != null) {
        api(files(sdkAar))
        // Discord's sign-in opens a Custom Tab when the Discord app is missing.
        implementation("androidx.browser:browser:1.8.0")
    }
    testImplementation(libs.junit)
}
