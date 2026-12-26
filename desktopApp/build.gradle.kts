import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":shared-ui"))
    implementation(compose.desktop.currentOs)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.ui)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
}

compose.desktop {
    application {
        mainClass = "uniremote.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "UniRemote"
            packageVersion = "1.0.0"
            description = "Telecomando universale Wi-Fi per Smart TV"
            vendor = "UniRemote"
            modules("java.logging", "java.naming", "java.xml", "jdk.unsupported")

            windows {
                menuGroup = "UniRemote"
                upgradeUuid = "6c3f3f0e-2a6f-4f3e-9d0e-6f5a1c2b7d11"
                shortcut = true
            }
            macOS {
                bundleID = "com.uniremote.desktop"
            }
            linux {
                menuGroup = "Utility"
                shortcut = true
            }
        }
    }
}
