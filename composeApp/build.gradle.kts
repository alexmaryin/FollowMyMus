
import com.codingfeline.buildkonfig.compiler.FieldSpec
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.internal.utils.getLocalProperty
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeHotReload)
    alias(libs.plugins.buildKonfig)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.androidx.room)
    alias(libs.plugins.koin.compiler)
    alias(libs.plugins.ksp)
}

kotlin {

    jvmToolchain(21)

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.add("kotlin.time.ExperimentalTime")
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
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
        androidResources {
            enable = true
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            export(libs.decompose)
            export(libs.decompose.essenity)
        }
    }

    jvm()

    sourceSets {
        androidMain.dependencies {
            implementation(libs.compose.preview)
            implementation(libs.androidx.appcompat)
            implementation(libs.androidx.activity.compose)

            // Koin DI Android
            implementation(libs.koin.android)
            // KTOR client
            implementation(libs.ktor.client.okhttp)
            implementation(libs.kotlinx.coroutines.android)
            // Camera & ML Kit to recognize QR
            implementation(libs.camera2)
            implementation(libs.camera.lifecycle)
            implementation(libs.camera.view)
            implementation(libs.mlkit.barcode)
        }

        iosMain.dependencies {
            // KTOR client
            implementation(libs.ktor.client.darwin)
        }

        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutinesSwing)
            // KTOR client
            implementation(libs.ktor.client.okhttp)
            // QR kit
            implementation(libs.zxing)
        }

        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.resources)
            implementation(libs.compose.preview)
            implementation(libs.compose.material3)
            implementation(libs.compose.material3.adaptive)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.androidx.datastore)
            implementation(libs.kotlinx.datetime)
            // Koin DI
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
            implementation(libs.koin.compose)
            api(libs.koin.annotations)
            // KTOR
            implementation(libs.ktor.core)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.ktor.negotiation)
            implementation(libs.ktor.serialization.json)
            implementation(libs.ktor.logging)
            // Supabase
            implementation(project.dependencies.platform(libs.supabase.bom))
            implementation(libs.supabase.auth)
            implementation(libs.supabase.realtime)
            implementation(libs.supabase.postgrest)
            implementation(libs.supabase.functions)
            // QR Kit
            implementation(libs.qrcode)
            // Decompose
            api(libs.decompose)
            implementation(libs.decompose.cmp)
            implementation(libs.decompose.cmp.experimental)
            api(libs.decompose.essenity)
            implementation(libs.decompose.essenity.coroutines)
            // Paging + compose
            implementation(libs.paging)
            implementation(libs.paging.compose)
            // Room
            implementation(libs.androidx.room.runtime)
            implementation(libs.androidx.room.paging)
            implementation(libs.androidx.sqlite.bundled)
            // Coil
            implementation(libs.coil.compose)
            implementation(libs.coil.network)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.compose.ui.test)
        }

        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.mockk)
            implementation(libs.mockk.agent)
            implementation(libs.koin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
    }

}

koinCompiler {
    userLogs = true
    debugLogs = true
    // The Koin compiler plugin's compile-time safety check runs per @Module.
    // This project's graph spans two @Module classes (AppModule, DbModule), so
    // any cross-module reference (e.g. AppModule-scanned repository needing
    // a DbModule-provided DAO) is reported as a missing dependency even though
    // the runtime graph resolves it via @KoinApplication. Keep compileSafety
    // off and rely on runtime module.verify() for graph validation. Revisit
    // when Koin's compile-time check becomes module-graph-aware.
    compileSafety = false
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    // ROOM
    ksp(libs.androidx.room.compiler)
}

compose.desktop {
    application {
        mainClass = "io.github.alexmaryin.followmymus.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            modules("java.instrument", "java.management", "java.prefs", "jdk.unsupported")
            packageName = "FollowMyMus"
            packageVersion = libs.versions.packageVersion.get()
            description = "FollowMyMus Desktop Application"
            vendor = "Alex Maryin"
            macOS {
                iconFile.set(project.file("src/commonMain/composeResources/drawable/icon.icns"))
                bundleID = "io.github.alexmaryin.followmymus"
            }
            linux {
                iconFile.set(project.file("src/commonMain/composeResources/drawable/icon.png"))
            }
        }
    }
}

buildkonfig {
    packageName = "io.github.alexmaryin.followmymus"

    defaultConfigs {
        buildConfigField(FieldSpec.Type.STRING, "projectId", project.getLocalProperty("projectId"))
        buildConfigField(FieldSpec.Type.STRING, "publishableKey", project.getLocalProperty("publishableKey"))
        buildConfigField(FieldSpec.Type.STRING, "secretKey", project.getLocalProperty("secretKey"))
        buildConfigField(FieldSpec.Type.STRING, "appVersion", libs.versions.packageVersion.get())
    }
}