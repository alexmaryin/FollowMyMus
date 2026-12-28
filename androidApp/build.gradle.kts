plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "io.github.alexmaryin.followmymus"
    val (compileSdkMajor, compileSdkMinor) = libs.versions.android.compileSdk.get()
        .split(".")
        .map { it.toInt() }
    compileSdk {
        version = release(compileSdkMajor) {
            minorApiLevel = compileSdkMinor
        }
    }
    defaultConfig {
        applicationId = "io.github.alexmaryin.followmymus"
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        versionCode = libs.versions.android.versionCode.get().toInt()
        versionName = libs.versions.packageVersion.get()
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(project(":composeApp"))
}