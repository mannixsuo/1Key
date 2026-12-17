import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(21)
    jvm()

    sourceSets {
        jvmMain.dependencies {
            implementation(libs.compose.desktop)
            implementation(libs.compose.ui)
            implementation(libs.compose.ui.desktop)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(project(":shared"))
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.mmsuo.intranetpass.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "IntranetPasswordAutofill"
            packageVersion = "0.1.0"
            description = "Intranet password autofill desktop vault"
            vendor = "mmsuo"
        }
    }
}
