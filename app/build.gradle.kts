plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.doubao.files"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.doubao.files"
        minSdk = 24
        targetSdk = 35
        versionCode = 15
        versionName = "1.14"
    }

    // 固定签名：debug 也用这把 key，否则每次 CI 生成新的调试 key，
    // 装到手机上就会「签名冲突，无法覆盖安装」。
    signingConfigs {
        create("fixed") {
            storeFile = file("../keystore/fileexplorer.jks")
            storePassword = "doubao-file-explorer-2026"
            keyAlias = "fileexplorer"
            keyPassword = "doubao-file-explorer-2026"
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
        release {
            signingConfig = signingConfigs.getByName("fixed")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
}
