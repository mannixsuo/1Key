import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.File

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

val nativeHostDir = layout.buildDirectory.dir("native-host")

tasks.register<JavaExec>("runNativeMessagingHost") {
    group = "application"
    description = "Run the Native Messaging host on stdin/stdout. Browsers launch this process."
    dependsOn("compileKotlinJvm", ":shared:jvmJar")
    classpath = kotlin.jvm().compilations.getByName("main").runtimeDependencyFiles +
        files(kotlin.jvm().compilations.getByName("main").output.classesDirs)
    mainClass.set("com.mmsuo.intranetpass.desktop.NativeMessagingMainKt")
    standardInput = System.`in`
}

tasks.register("prepareNativeHost") {
    group = "distribution"
    description = "Write Native Messaging wrapper scripts and host manifests."
    dependsOn("compileKotlinJvm", ":shared:jvmJar")
    inputs.files(kotlin.jvm().compilations.getByName("main").runtimeDependencyFiles)
    inputs.files(kotlin.jvm().compilations.getByName("main").output.classesDirs)
    outputs.dir(nativeHostDir)
    doLast {
        val outDir = nativeHostDir.get().asFile
        outDir.mkdirs()
        val compilation = kotlin.jvm().compilations.getByName("main")
        val classpath = (compilation.runtimeDependencyFiles + compilation.output.classesDirs)
            .joinToString(File.pathSeparator) { it.absolutePath }
        File(outDir, "classpath.txt").writeText(classpath)

        val unixWrapper = File(outDir, "intranetpass-nmh")
        unixWrapper.writeText(
            """
            #!/usr/bin/env bash
            set -euo pipefail
            DIR="$(cd "$(dirname "${'$'}{BASH_SOURCE[0]}")" && pwd)"
            JAVA_BIN="${'$'}{JAVA_HOME:+${'$'}JAVA_HOME/bin/}java"
            if [[ -n "${'$'}{JAVA_HOME:-}" ]]; then
              JAVA_BIN="${'$'}JAVA_HOME/bin/java"
            else
              JAVA_BIN="java"
            fi
            exec "${'$'}JAVA_BIN" -cp "$(cat "${'$'}DIR/classpath.txt")" com.mmsuo.intranetpass.desktop.NativeMessagingMainKt
            """.trimIndent() + "\n",
        )
        unixWrapper.setExecutable(true)

        File(outDir, "intranetpass-nmh.bat").writeText(
            """
            @echo off
            setlocal
            set DIR=%~dp0
            if defined JAVA_HOME (
              set JAVA_BIN=%JAVA_HOME%\bin\java.exe
            ) else (
              set JAVA_BIN=java
            )
            set /p CP=<"%DIR%classpath.txt"
            "%JAVA_BIN%" -cp "%CP%" com.mmsuo.intranetpass.desktop.NativeMessagingMainKt
            """.trimIndent() + "\r\n",
        )
    }
}