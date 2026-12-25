import groovy.json.JsonSlurper
import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.library")
}

// Application build configuration owns origins. No Intent/invitation may
// override these endpoints. Default remains the pinned production contract.
fun endpoint(property:String,fallback:String,scheme:String):String {
    val value=providers.gradleProperty(property).orElse(fallback).get().trim()
    val uri=runCatching {URI(value)}.getOrNull()
    require(uri!=null&&uri.scheme==scheme&&!uri.host.isNullOrEmpty()&&uri.rawUserInfo==null&&
        uri.rawQuery==null&&uri.rawFragment==null&&uri.toASCIIString()==value&&
        !uri.rawPath.orEmpty().endsWith("/")&&uri.rawPath.orEmpty().startsWith("/")) {
        "Embedded GOLD endpoint must be an application-owned secure URL"
    }
    return value
}
val testEnvironment=providers.gradleProperty("emufii.test").orNull=="true"
// Every APK admitted to the same TEST catalogue must implement the same signed
// pipelines. The flags below are derived from the build environment.
// TEST builds can also bundle the pinned x86_64 runtime for an Android emulator seat.
val goldX86_64Dir=providers.gradleProperty("emufii.goldX86_64Dir").orNull?.let { file(it) }
val pins = JsonSlurper().parse(file("upstream-pins.json")) as Map<*, *>
val goldBinaries = mutableMapOf(file("src/main/jniLibs/arm64-v8a/libmelonjni.so") to pins["runtimeSha256"])
if (goldX86_64Dir != null) {
    require(testEnvironment) { "The x86_64 GOLD runtime is for TEST builds only" }
    goldBinaries[goldX86_64Dir.resolve("x86_64/libmelonjni.so")] = pins["testX86Sha256"]
}
val verifyGoldRuntime = tasks.register("verifyGoldRuntime") {
    val binaries = goldBinaries.toMap()
    inputs.files(binaries.keys)
    inputs.property("runtimePins", binaries.values.toList())
    doLast {
        for ((binary, pin) in binaries) {
            val digest = MessageDigest.getInstance("SHA-256").digest(binary.readBytes()).joinToString("") { "%02x".format(it) }
            require(digest == pin) { "Unexpected GOLD runtime: $binary" }
        }
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(verifyGoldRuntime) }
val testOrigin = "https://coord-test-194-163-153-229.sslip.io"
val releaseOrigin = "https://coord.emufii.xyz"
val coordinatorOrigin=providers.gradleProperty("emufii.coordinatorUrl").orElse(if(testEnvironment)testOrigin else releaseOrigin).get().trim().removeSuffix("/")
require(!testEnvironment||coordinatorOrigin==testOrigin)
val coordinatorUri=URI(coordinatorOrigin)
require(coordinatorUri.scheme=="https"&&!coordinatorUri.host.isNullOrEmpty()&&coordinatorUri.rawUserInfo==null&&
    coordinatorUri.rawPath.isNullOrEmpty()&&coordinatorUri.rawQuery==null&&coordinatorUri.rawFragment==null)
val defaultDirectory = "$coordinatorOrigin/ds/nifi2/rooms"
val defaultGateway = "${coordinatorOrigin.replaceFirst("https://","wss://")}/ds/nifi2/wire"
val directoryEndpoint = endpoint("emufii.dsGoldDirectoryUrl", defaultDirectory, "https")
val gatewayEndpoint = endpoint("emufii.dsGoldGatewayUrl", defaultGateway, "wss")
require(!testEnvironment || directoryEndpoint == defaultDirectory && gatewayEndpoint == defaultGateway) {
    "A TEST build must use the TEST room directory and gateway"
}
val gatewayUri=URI(gatewayEndpoint)
val gatewayOrigin=URI("https",gatewayUri.rawAuthority,null,null,null).toASCIIString()

android {
    // The pinned native library exports Java_com_mpds_online_NativeBridge_*.
    namespace = "com.mpds.online"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "26.3.11579264"
    defaultConfig {
        minSdk = 31
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("boolean", "SINGLE_OWNER", "true")
        buildConfigField("boolean", "SDK_BLOCKS", "true")
        buildConfigField("boolean", "X86_64_TEST_RUNTIME", (goldX86_64Dir!=null).toString())
        ndk { abiFilters += "arm64-v8a"; if(goldX86_64Dir!=null) abiFilters += "x86_64" }
        externalNativeBuild.cmake.arguments += "-DANDROID_STL=c++_static"
        if (testEnvironment) externalNativeBuild.cmake.arguments += "-DEMUFII_BROKER_TEST_TRACE=ON"
    }
    buildTypes {
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
        configureEach {
            val preview = name == "preview"
            val test = testEnvironment || preview
            val directory = if (preview) "$testOrigin/ds/nifi2/rooms" else directoryEndpoint
            val gateway = if (preview) "${testOrigin.replaceFirst("https://", "wss://")}/ds/nifi2/wire" else gatewayEndpoint
            val origin = if (preview) testOrigin else gatewayOrigin
            val release = name == "release" && !test && coordinatorOrigin == releaseOrigin &&
                directory == "$releaseOrigin/ds/nifi2/rooms" &&
                gateway == "${releaseOrigin.replaceFirst("https://", "wss://")}/ds/nifi2/wire"
            val multiplayer = release || test && (preview || name == "debug")
            buildConfigField("boolean", "DS_MULTIPLAYER", multiplayer.toString())
            buildConfigField("boolean", "TEST_HLE", test.toString())
            buildConfigField("boolean", "AUTHORITY_CHECKPOINTS", test.toString())
            buildConfigField("String", "DIRECTORY_ENDPOINT", "\"$directory\"")
            buildConfigField("String", "GATEWAY_ENDPOINT", "\"$gateway\"")
            buildConfigField("String", "GATEWAY_ORIGIN", "\"$origin\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { buildConfig = true }
    externalNativeBuild.cmake {
        path = file("src/main/cpp/CMakeLists.txt")
        version = "3.22.1"
    }
    packaging.jniLibs.keepDebugSymbols += listOf("**/libmelonjni.so", "**/libc++_shared.so")
    // The GOLD native runtime is prebuilt and pin-verified, never rebuilt here.
    if(goldX86_64Dir!=null) (sourceSets as NamedDomainObjectContainer<com.android.build.api.dsl.AndroidSourceSet>)
        .getByName("main").jniLibs.directories.add(goldX86_64Dir.absolutePath)
}

dependencies {
    implementation(project(":game-video"))
    implementation(libs.androidx.core.ktx)
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation(libs.junit)
}
