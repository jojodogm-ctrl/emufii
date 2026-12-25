import java.security.MessageDigest

plugins { id("com.android.library") }

val nemulX86_64Dir = providers.gradleProperty("emufii.nemulX86_64Dir").orNull?.let { file(it) }
if (nemulX86_64Dir != null) require(providers.gradleProperty("emufii.test").orNull == "true") {
    "The x86_64 NEmul engine is for TEST builds only"
}

android {
    namespace = "eu.emufii.dsnemul"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "26.3.11579264"
    defaultConfig {
        minSdk = 31
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("boolean", "SILVER_TEST_METRICS", (providers.gradleProperty("emufii.test").orNull == "true").toString())
        buildConfigField("boolean", "X86_64_TEST_ENGINE", (nemulX86_64Dir != null).toString())
        ndk { abiFilters += "arm64-v8a"; if (nemulX86_64Dir != null) abiFilters += "x86_64" }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    if (nemulX86_64Dir != null) {
        val sets: NamedDomainObjectContainer<*> = sourceSets
        val main = sets.getByName("main") as com.android.build.api.dsl.AndroidSourceSet
        main.jniLibs.directories.add(nemulX86_64Dir.absolutePath)
    }
}

dependencies {
    implementation(project(":game-video"))
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
}

val verifyPinnedNative = tasks.register("verifyPinnedNative") {
    val library = "libemufii_silver_core.so"
    val arm = layout.projectDirectory.dir("src/main/jniLibs").asFile
    val pins = buildMap {
        put(arm, "arm64-v8a" to "16e8287b2e4908e99f7dbb673a483cf391a07097687427baffe3f81e51a2e9cc")
        if (nemulX86_64Dir != null) put(nemulX86_64Dir, "x86_64" to "9a5566827dcf958b4419cb1bfccc09b22258dda8c3b9167405c1645a6a666011")
    }
    pins.keys.forEach { inputs.dir(it) }
    doLast {
        pins.forEach { (root, pin) ->
            val (abi, expected) = pin
            val engine = root.resolve("$abi/$library")
            val packaged = root.walkTopDown().filter { it.isFile && it.extension == "so" }.toList()
            check(packaged == listOf(engine)) { "Unexpected Silver libraries for $abi" }
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(engine.readBytes()).joinToString("") { "%02x".format(it) }
            check(hash == expected) { "Silver native pin mismatch for $abi" }
        }
    }
}
tasks.named("preBuild").configure { dependsOn(verifyPinnedNative) }
