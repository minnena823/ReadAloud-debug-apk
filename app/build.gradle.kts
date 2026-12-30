import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.nena.readaloud"
    compileSdk = 34
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "com.nena.readaloud"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.9"
        externalNativeBuild {
            cmake {
                cppFlags("-std=c++17")
                arguments("-DANDROID_STL=c++_shared")
            }
        }
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging {
        jniLibs {
            pickFirsts += listOf("**/libc++_shared.so", "**/libonnxruntime.so")
        }
        resources {
            excludes += listOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/AL2.0", "META-INF/LGPL2.1")
        }
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

val sherpaVer = "1.12.34"
val sherpaAar = layout.projectDirectory.file("libs/sherpa-onnx-static-link-onnxruntime-$sherpaVer.aar").asFile
val sherpaUrl = "https://huggingface.co/csukuangfj2/sherpa-onnx-libs/resolve/main/android/aar/$sherpaVer/sherpa-onnx-static-link-onnxruntime-$sherpaVer.aar"
val sherpaStatic: Boolean = run {
    if (sherpaAar.exists() && sherpaAar.length() > 1_000_000L) return@run true
    try {
        sherpaAar.parentFile.mkdirs()
        val tmp = File(sherpaAar.parentFile, "sherpa-download.tmp")
        URL(sherpaUrl).openStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        check(tmp.length() > 1_000_000L) { "downloaded file too small" }
        check(tmp.renameTo(sherpaAar)) { "rename failed" }
        println("sherpa static-link AAR downloaded: " + sherpaAar.length() + " bytes")
        true
    } catch (e: Exception) {
        println("sherpa static-link AAR download failed, fallback to jitpack build: " + e)
        false
    }
}

dependencies {
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.documentfile:documentfile:1.0.1")
    if (sherpaStatic) {
        implementation(files(sherpaAar))
        implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    } else {
        implementation("com.github.k2-fsa:sherpa-onnx:v1.12.34")
    }
    implementation("org.apache.commons:commons-compress:1.26.2")
}

val piperVer = "v2.1.0"
val piperSha = "6e0ad63f6916e739189ff6ac73848f4e10fd6115f9354faa3225936c48c2b071"
val piperOut = layout.projectDirectory.dir("src/main/jniLibs/arm64-v8a").asFile

val fetchPiperPlus = tasks.register("fetchPiperPlus") {
    outputs.file(File(piperOut, "libpiper_plus.so"))
    doLast {
        val dest = File(piperOut, "libpiper_plus.so")
        if (dest.exists()) return@doLast
        piperOut.mkdirs()
        val tmp = File(temporaryDir, "pp.tar.gz")
        val url = "https://github.com/ayutaz/piper-plus/releases/download/$piperVer/libpiper_plus-android-arm64-v8a-$piperVer.tar.gz"
        URL(url).openStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        val md = MessageDigest.getInstance("SHA-256")
        tmp.inputStream().use { s ->
            val b = ByteArray(65536)
            while (true) {
                val n = s.read(b)
                if (n < 0) break
                md.update(b, 0, n)
            }
        }
        val hex = md.digest().joinToString("") { b -> "%02x".format(b) }
        check(hex == piperSha) { "piper-plus sha256 mismatch: $hex" }
        project.copy {
            from(project.tarTree(project.resources.gzip(tmp)))
            include("**/*.so")
            exclude("**/libonnxruntime*")
            eachFile { path = name }
            includeEmptyDirs = false
            into(piperOut)
        }
        println("piper-plus libs in " + piperOut + ": " + (piperOut.list()?.joinToString() ?: ""))
        check(dest.exists()) { "libpiper_plus.so not found in the tarball" }
    }
}

tasks.configureEach {
    if (name == "preBuild" || name.startsWith("configureCMake") || name.startsWith("buildCMake") ||
        name.startsWith("generateJsonModel") || name.startsWith("configureNdkBuild")
    ) {
        dependsOn(fetchPiperPlus)
    }
}
