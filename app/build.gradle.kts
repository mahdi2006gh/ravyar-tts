plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = true
        }
    }

    namespace = "com.ganji.tts"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.ravyar.tts"
        minSdk = 24
        targetSdk = 35
        versionCode = 300
        versionName = "3.0.0"
        val abiProp = (project.findProperty("abiList") as String?) ?: "arm64-v8a,armeabi-v7a"
        // ndk { abiFilters += abiProp.split(",").map { it.trim() }.filter { it.isNotEmpty() } } // disabled for ABI splits
    }
    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASS")
                keyAlias = System.getenv("KEY_ALIAS") ?: "ravyar"
                keyPassword = System.getenv("KEY_PASS")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (!System.getenv("KEYSTORE_PATH").isNullOrBlank()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        jniLibs { useLegacyPackaging = true; excludes += listOf("**/x86/**", "**/x86_64/**", "**/riscv64/**", "**/armeabi/**", "**/mips/**", "**/mips64/**") }
        resources { excludes += listOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module") }
    }
}
dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.19.2")
    implementation("net.java.dev.jna:jna:5.15.0@aar")
}
