import com.android.build.api.variant.BuildConfigField
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Without keystore.properties the release build comes out unsigned.
val keystoreProperties = Properties().apply {
    val f = rootProject.file("../keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasSigningConfig = keystoreProperties.getProperty("storeFile") != null

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun glitchTipDsn(channel: String): String {
    val name = "EMUFII_GLITCHTIP_${channel}_DSN"
    val dsn = (providers.environmentVariable(name).orNull ?: localProperties.getProperty(name))
        ?.trim().orEmpty().removeSuffix("/")
    require(dsn.isEmpty() || dsn.matches(Regex("https://[a-zA-Z0-9_-]+@[a-zA-Z0-9.-]+/[1-9][0-9]*"))) {
        "$name must be a public HTTPS project DSN"
    }
    return dsn
}

val betaDsn = glitchTipDsn("BETA")
val prodDsn = glitchTipDsn("PROD")
require(betaDsn.isEmpty() || !betaDsn.substringAfter('@').equals(prodDsn.substringAfter('@'), ignoreCase = true)) {
    "GlitchTip needs separate beta and production projects"
}

val testCoordinator = "https://coord-test-194-163-153-229.sslip.io"
val testSigningKey = providers.environmentVariable("EMUFII_TEST_CLIENT_SECRET")
    .orElse(providers.gradleProperty("emufii.testClientSecret"))
val releaseClientKey = providers.environmentVariable("EMUFII_RELEASE_CLIENT_SECRET")
val testEnvironment = providers.gradleProperty("emufii.test").orNull == "true"
val thorPreviewTests = providers.gradleProperty("emufii.thorPreviewTests").orNull == "true"
val testVersionCode = providers.gradleProperty("emufii.testVersionCode").orNull
val testVersionName = providers.gradleProperty("emufii.testVersionName").orNull
require((testVersionCode == null) == (testVersionName == null)) {
    "Set emufii.testVersionCode and emufii.testVersionName together"
}
val versionCodeOverride = testVersionCode?.let { value ->
    require(testEnvironment) { "Version overrides are for TEST builds only" }
    requireNotNull(value.toIntOrNull()?.takeIf { it in 1..2_100_000_000 }) { "Invalid TEST versionCode" }
}
require(testVersionName == null || testVersionName.matches(Regex("[0-9A-Za-z][0-9A-Za-z._-]{0,63}"))) {
    "Invalid TEST versionName"
}

android {
    namespace = "eu.emufii.app"
    if (thorPreviewTests) testBuildType = "preview"
    ndkVersion = "26.3.11579264"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "eu.emufii.app"
        minSdk = 31
        targetSdk = 36
        // Never reuse a published versionCode: the update check compares it alone.
        versionCode = versionCodeOverride ?: 65
        versionName = testVersionName ?: "2.0.13"
        buildConfigField("boolean", "WIIDS_COMPANION", "false")
        buildConfigField("boolean", "PLAYER_DOLPHIN", "false")
        buildConfigField("boolean", "PUBLIC_SOURCES", "false")
        manifestPlaceholders["emufiiAppLabel"] = "@string/app_name"

        testInstrumentationRunner = if (providers.gradleProperty("emufii.webLifecycleTest").orNull == "true") {
            require(providers.gradleProperty("emufii.test").orNull == "true") { "Web lifecycle fixtures require a TEST build" }
            "eu.emufii.app.party.DiscordWebFixtureRunner"
        } else "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        // Pinned core sources are checked out here, outside the repository; built, never vendored.
        val coreSrc = (project.findProperty("emufii.coreSrc") as String?)
            ?: File(System.getProperty("user.home"), ".cache/emufii-cores").path
        externalNativeBuild {
            cmake {
                arguments += listOf("-DEMUFII_CORE_SRC=$coreSrc", "-DANDROID_STL=c++_static")
                providers.gradleProperty("emufii.blastemPython").orNull?.let {
                    arguments += "-DPython3_EXECUTABLE=$it"
                }
                providers.gradleProperty("emufii.dolphinBuild").orNull?.let {
                    arguments += "-DEMUFII_DOLPHIN_BUILD=$it"
                }
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (hasSigningConfig) {
            create("release") {
                storeFile = rootProject.file("../${keystoreProperties.getProperty("storeFile")}")
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                enableV3Signing = true
            }
        }
    }

    val coordinatorUrl = providers.gradleProperty("emufii.coordinatorUrl").orNull
        ?: if (testEnvironment) testCoordinator else "https://coord.emufii.xyz"
    require(!testEnvironment || coordinatorUrl == testCoordinator) {
        "An Emufii test build must use the test coordinator"
    }

    val clientSecret = if (testEnvironment) {
        testSigningKey.orNull ?: ""
    } else (project.findProperty("emufii.clientSecret") as String?) ?: System.getenv("EMUFII_CLIENT_SECRET") ?: ""
    require(!testEnvironment || clientSecret.isNotBlank()) { "An Emufii test build requires its client secret" }

    // Dumps the a11y tree into Downloads. Never enable in a published build.
    val treeDump = project.findProperty("emufii.treeDump")?.toString() == "true"

    buildTypes {
        debug {
            buildConfigField("String", "GLITCHTIP_DSN", "\"$betaDsn\"")
            buildConfigField("boolean", "WIIDS_COMPANION", "true")
            externalNativeBuild.cmake.arguments += "-DEMUFII_WIIDS_COMPANION=ON"
            // A test build installed next to another thread's debug build, never over it.
            applicationIdSuffix = providers.gradleProperty("emufii.appIdSuffix").orNull
                ?: if (providers.gradleProperty("emufii.discordDeviceTest").orNull == "true") ".discordprivate" else ".debug"
            require(applicationIdSuffix != ".carousellab" || testEnvironment) {
                "The carousel lab must use the TEST coordinator"
            }
            require(!testEnvironment || applicationIdSuffix in setOf(".debug", ".debug.wiids", ".debug.hle", ".carousellab")) {
                "An Emufii test build must use an isolated package"
            }
            versionNameSuffix = "-debug"
            providers.gradleProperty("emufii.appLabel").orNull?.let { manifestPlaceholders["emufiiAppLabel"] = it }
            if (testEnvironment) manifestPlaceholders["emufiiAppLabel"] = when (applicationIdSuffix) {
                ".debug.hle" -> "Emufii TEST HLE"
                ".debug.wiids" -> "Emufii TEST WiiDS"
                ".carousellab" -> "Emufii TEST Carousel"
                else -> "Emufii TEST"
            }
            ndk {
                if (providers.gradleProperty("emufii.discordSdkAar").orNull.isNullOrBlank()) abiFilters += listOf("x86_64")
            }
            buildConfigField("String", "COORDINATOR_BASE_URL", "\"$coordinatorUrl\"")
            buildConfigField("String", "CLIENT_SECRET", "\"$clientSecret\"")
            buildConfigField("boolean", "TREE_DUMP", "$treeDump")
            // A TEST build to be judged on its feel: debuggable, ART never compiles it, and the carousel and the
            // first fill measured on it were the interpreter's, not the app's.
            if (providers.gradleProperty("emufii.optimized").orNull == "true") {
                isDebuggable = false
                isMinifyEnabled = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            }
        }
        release {
            buildConfigField("String", "GLITCHTIP_DSN", "\"$prodDsn\"")
            if (hasSigningConfig) signingConfig = signingConfigs.getByName("release")

            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField("String", "COORDINATOR_BASE_URL", "\"$coordinatorUrl\"")
        }
        create("preview") {
            initWith(getByName("release"))
            buildConfigField("String", "GLITCHTIP_DSN", "\"$betaDsn\"")
            proguardFile("preview-rules.pro")
            if (thorPreviewTests) {
                isMinifyEnabled = false
                isShrinkResources = false
            }
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            manifestPlaceholders["emufiiAppLabel"] = "Emufii TEST Preview"
            buildConfigField("String", "COORDINATOR_BASE_URL", "\"$testCoordinator\"")
            buildConfigField("boolean", "TREE_DUMP", "$treeDump")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        getByName("release") {
            buildConfigField("boolean", "PLAYER_DOLPHIN", "true")
            buildConfigField("boolean", "TREE_DUMP", "false")
            externalNativeBuild.cmake.arguments += listOf("-DEMUFII_PERSONAL_DOLPHIN=ON", "-DGAMEMUSIC_RELEASE_CODECS=ON")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging.jniLibs.useLegacyPackaging = true
    // NDK 26's strip corrupts Turnip's versioned dynamic symbol references.
    packaging.jniLibs.keepDebugSymbols += "**/libemufii_turnip.so"
    packaging.jniLibs.keepDebugSymbols += "**/libmelonjni.so"
    packaging.jniLibs.keepDebugSymbols += "**/libemufii_silver_core.so"
}

androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    if (providers.gradleProperty("emufii.test").orNull == "true") it.enable = false
}

androidComponents.onVariants(androidComponents.selector().withBuildType("preview")) { variant ->
    variant.outputs.forEach { it.versionCode.set(versionCodeOverride ?: 66) }
    requireNotNull(variant.buildConfigFields).put("CLIENT_SECRET", testSigningKey.orElse("").map { key ->
        require(key.isNotBlank()) { "Set EMUFII_TEST_CLIENT_SECRET or emufii.testClientSecret to build the TEST preview" }
        BuildConfigField("String", "\"$key\"", null)
    })
}

androidComponents.onVariants { variant ->
    variant.deviceTests.values.forEach { test ->
        test.buildConfigFields?.put("CLIENT_SECRET", BuildConfigField("String", "\"\"", null))
    }
}

abstract class GenerateAssets : Exec() {
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty
}

val dsRegistry = tasks.register<GenerateAssets>("generateReleaseDsRegistry") {
    val generator = rootProject.file("../tools/cleanroom/ds-release.mjs")
    inputs.files(generator, rootProject.file("../coordinator/ds-sessions.js"),
        rootProject.file("../coordinator/ds-runtime-profiles.json"), file("src/main/assets/ds-runtime-profiles.json"))
    assetsDirectory.set(layout.buildDirectory.dir("generated/dsReleaseAssets"))
    commandLine("node", generator, assetsDirectory.get().asFile, "--gradle")
}
androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    // The local EGL build takes precedence over the Filament AAR's native library.
    variant.packaging.jniLibs.pickFirsts.add("lib/arm64-v8a/libfilament-jni.so")
    val signed = hasSigningConfig
    val offlineKey = "offline-private-validation-only-do-not-use"
    requireNotNull(variant.buildConfigFields).put("CLIENT_SECRET",
        releaseClientKey.orElse("").zip(testSigningKey.orElse("")) { key, testKey ->
            val distinct = key.matches(Regex("[a-zA-Z0-9_+/=.-]{32,}")) && key != testKey
            require(if (key.isEmpty() || key == offlineKey) !signed else distinct) {
                "Set a dedicated EMUFII_RELEASE_CLIENT_SECRET for the release"
            }
            BuildConfigField("String", "\"$key\"", null)
        })
    requireNotNull(variant.buildConfigFields).put("PUBLIC_SOURCES", releaseClientKey.orElse("").map { key ->
        val includeLinks = key.isNotEmpty() && key != offlineKey
        BuildConfigField("boolean", includeLinks.toString(), null)
    })
    variant.outputs.forEach {
        it.versionCode.set(168)
        it.versionName.set("3.0.0")
    }
    variant.sources.assets?.addGeneratedSourceDirectory(dsRegistry) { it.assetsDirectory }
}

val physicalMediaRoot = rootProject.file("../shared/physical-media")
fun physicalMediaTask(name: String, release: Boolean) = tasks.register<GenerateAssets>(name) {
    inputs.files(fileTree(physicalMediaRoot) {
        include("src/**", "assets/**", "build.mjs", "android-catalogue.mjs", "shelf.mjs", "jingle-titles.mjs", "package.json", "package-lock.json")
        if (!release) include("catalogue/**", "releases/**", "manuals.json", "asset-crops.json")
    })
    inputs.file(rootProject.file("../coordinator/art-source-policy.mjs"))
    workingDir(physicalMediaRoot)
    if (release) {
        inputs.dir(rootProject.file("../shared/release-catalogue"))
        assetsDirectory.set(layout.buildDirectory.dir("generated/releasePhysicalMediaAssets"))
        commandLine("node", "build.mjs", "--android-release-output", assetsDirectory.get().asFile.absolutePath)
    } else {
        inputs.file(rootProject.file("../coordinator/compat.json"))
        assetsDirectory.set(layout.buildDirectory.dir("generated/physicalMediaAssets"))
        commandLine("node", "build.mjs", "--android-output", assetsDirectory.dir("physical-media").get().asFile.absolutePath)
    }
}
val buildPhysicalMedia = physicalMediaTask("buildPhysicalMedia", release = false)
val buildReleasePhysicalMedia = physicalMediaTask("buildReleasePhysicalMedia", release = true)
buildReleasePhysicalMedia.configure { mustRunAfter(buildPhysicalMedia) }
androidComponents.onVariants { variant ->
    val task = if (variant.buildType == "release") buildReleasePhysicalMedia else buildPhysicalMedia
    variant.sources.assets?.addGeneratedSourceDirectory(task) { it.assetsDirectory }
}

abstract class CopyProfileFrames : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val frames: ConfigurableFileCollection
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty
    @get:javax.inject.Inject abstract val files: FileSystemOperations

    @TaskAction
    fun copy() {
        files.sync {
            from(frames)
            into(assetsDirectory.dir("profile-frames"))
        }
    }
}

// The frames are drawn in shared/profile-frames for every app; a missing file leaves the frame out, never the build.
val copyProfileFrames = tasks.register<CopyProfileFrames>("copyProfileFrames") {
    frames.from(fileTree(rootProject.file("../shared/profile-frames")) { include("*.png", "frames.json") })
    assetsDirectory.set(layout.buildDirectory.dir("generated/profileFrameAssets"))
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(copyProfileFrames) { it.assetsDirectory }
}

dependencies {
    implementation(project(":discord-social"))
    implementation(project(":ds-hle-runtime"))
    implementation(project(":ds-nemul-runtime"))
    implementation(platform(libs.androidx.compose.bom))
    // Without it baseline-prof.txt ships but is never applied.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation("com.google.re2j:re2j:1.8")
    implementation(libs.coil.gif)
    implementation(libs.haze)
    implementation(libs.backdrop)
    implementation(libs.haze.materials)
    implementation(libs.wireguard.tunnel)
    implementation(libs.xz)
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation(libs.aircompressor)
    implementation(libs.filament.android)
    implementation(libs.gltfio.android)
    implementation(libs.media3.exoplayer)
    testImplementation(libs.junit)
    // org.json is a throwing stub on the unit-test classpath.
    testImplementation("org.json:json:20260814")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    if (thorPreviewTests) add("previewImplementation", libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

abstract class SyncAssets : Sync() {
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty
}

val copyCompat = tasks.register<SyncAssets>("copyCompat") {
    from(rootProject.file("../coordinator/compat.json"))
    assetsDirectory.set(layout.buildDirectory.dir("generated/compatAssets"))
    into(assetsDirectory)
}

androidComponents.onVariants { variant ->
    if (variant.buildType != "release") variant.sources.assets?.addGeneratedSourceDirectory(copyCompat) { it.assetsDirectory }
    val capitalized = variant.name.replaceFirstChar { it.uppercase() }
    val cores = (project.findProperty("emufii.coreSrc") as String?)
        ?: File(System.getProperty("user.home"), ".cache/emufii-cores").path
    val copySys = tasks.register<GenerateDolphinAssets>("sync${capitalized}DolphinAssets") {
        dependsOn("externalNativeBuild$capitalized")
        val script = rootProject.file("../native/cores/dolphin/android-system.mjs")
        val sys = File(cores, "dolphin/Data/Sys")
        inputs.file(script)
        inputs.dir(sys)
        assetsDirectory.set(layout.buildDirectory.dir("generated/androidSystem/${variant.name}"))
        commandLine("node", script.absolutePath, sys.absolutePath, assetsDirectory.dir("dolphin-sys").get().asFile.absolutePath)
    }
    variant.sources.assets?.addGeneratedSourceDirectory(copySys) { it.assetsDirectory }
}

abstract class GenerateDolphinAssets : Exec() {
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty
}

// Sys/Wii seeds every new Wii NAND: written here, empty, instead of Dolphin's copies from a console.
val wiiSystemFiles = rootProject.file("../native/cores/dolphin/wii-system-files.mjs")
val generateWiiSystemFiles = tasks.register<GenerateDolphinAssets>("generateWiiSystemFiles") {
    inputs.file(wiiSystemFiles)
    assetsDirectory.set(layout.buildDirectory.dir("generated/wiiSystemAssets"))
    commandLine("node", wiiSystemFiles.absolutePath, assetsDirectory.dir("dolphin-sys").get().asFile.absolutePath)
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(generateWiiSystemFiles) { it.assetsDirectory }
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    inputs.file(layout.projectDirectory.file("src/main/assets/ds-runtime-profiles.json"))
    inputs.file(layout.projectDirectory.file("src/main/assets/retro-multiplayer.json"))
    val media = if (name.contains("Release")) buildReleasePhysicalMedia else buildPhysicalMedia
    if (name.contains("Release")) inputs.file(media.flatMap { it.assetsDirectory.file("compat.json") })
    val jingleTitles = media.flatMap { it.assetsDirectory.dir("physical-media/jingle-titles") }
    inputs.dir(jingleTitles)
    systemProperty("emufii.jingleTitles", jingleTitles.get().asFile.absolutePath)
    val catalogue = media.flatMap { it.assetsDirectory.dir("physical-media/catalogue") }
    inputs.files(catalogue.map { listOf(it.file("3ds.idx"), it.file("3ds.json.gz")) })
    systemProperty("emufii.catalogue", catalogue.get().asFile.absolutePath)
}
