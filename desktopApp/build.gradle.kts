import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.internal.os.OperatingSystem
import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(17)
    jvm()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.components.resources)
        }
        jvmMain.dependencies {
            implementation(libs.compose.desktop)
            implementation(libs.compose.ui)
            implementation(libs.compose.ui.desktop)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(project(":shared"))
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.mmsuo.onekey.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "1Key"
            packageVersion = "0.1.0"
            description = "1Key desktop vault"
            vendor = "mmsuo"
            includeAllModules = true
            linux {
                iconFile.set(project.file("icons/1key.png"))
                shortcut = true
                menuGroup = "Office"
                appCategory = "Office"
                debMaintainer = "mmsuo <mmsuo@localhost>"
            }
            windows {
                iconFile.set(project.file("icons/1key.ico"))
                shortcut = true
                menu = true
                menuGroup = "1Key"
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "8f3c2a11-6d4e-4b91-9c2a-1a7e5b0d4f22"
            }
            macOS {
                iconFile.set(project.file("icons/1key.icns"))
                bundleID = "com.mmsuo.onekey"
                dockName = "1Key"
            }
        }
    }
}

val nativeHostDir = layout.buildDirectory.dir("native-host")
val browserSupportMainClass = "com.mmsuo.onekey.desktop.OneKeyBrowserSupport"
val browserSupportName = "1Key-BrowserSupport"
val packageNameValue = "1Key"
val packageVersionValue = "0.1.1"

tasks.register<JavaExec>("runNativeMessagingHost") {
    group = "application"
    description = "Run the Native Messaging helper (OneKeyBrowserSupport) on stdin/stdout."
    dependsOn("compileKotlinJvm", ":shared:jvmJar")
    classpath = kotlin.jvm().compilations.getByName("main").runtimeDependencyFiles +
        files(kotlin.jvm().compilations.getByName("main").output.classesDirs)
    mainClass.set(browserSupportMainClass)
    standardInput = System.`in`
}

tasks.register("prepareNativeHost") {
    group = "distribution"
    description = "Write Gradle-dev launchers that start OneKeyBrowserSupport."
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
        File(outDir, "$browserSupportName.args").writeText(windowsJavaArgFile(classpath, browserSupportMainClass))

        val unixWrapper = File(outDir, browserSupportName)
        unixWrapper.writeText(
            """
            #!/usr/bin/env bash
            set -euo pipefail
            DIR="$(cd "$(dirname "${'$'}{BASH_SOURCE[0]}")" && pwd)"
            if [[ -n "${'$'}{JAVA_HOME:-}" ]]; then
              JAVA_BIN="${'$'}JAVA_HOME/bin/java"
            else
              JAVA_BIN="java"
            fi
            exec "${'$'}JAVA_BIN" -cp "$(cat "${'$'}DIR/classpath.txt")" $browserSupportMainClass
            """.trimIndent() + "\n",
        )
        unixWrapper.setExecutable(true)

        File(outDir, "$browserSupportName.bat").writeText(
            """
            @echo off
            setlocal
            set DIR=%~dp0
            if defined JAVA_HOME (
              set JAVA_BIN=%JAVA_HOME%\bin\java.exe
            ) else (
              set JAVA_BIN=java
            )
            "%JAVA_BIN%" @"%DIR%$browserSupportName.args"
            """.trimIndent() + "\r\n",
        )
    }
}

val extensionDir = rootProject.layout.projectDirectory.dir("extension")
val chromiumExtensionOutput = extensionDir.dir(".output/chrome-mv3")
val firefoxExtensionOutput = extensionDir.dir(".output/firefox-mv3")

/** Windows 上 pnpm 是 .cmd 脚本，需经 cmd 启动。 */
fun pnpmCommand(vararg args: String): List<String> =
    if (OperatingSystem.current().isWindows) listOf("cmd", "/c", "pnpm", *args) else listOf("pnpm", *args)

val installExtensionDependencies = tasks.register<Exec>("installExtensionDependencies") {
    group = "distribution"
    description = "Install the browser extension's pnpm dependencies (requires Node 22+ and pnpm)."
    workingDir(extensionDir)
    commandLine(pnpmCommand("install", "--frozen-lockfile"))
    inputs.files(extensionDir.file("package.json"), extensionDir.file("pnpm-lock.yaml"))
    outputs.dir(extensionDir.dir("node_modules"))
}

val buildBrowserExtensions = tasks.register<Exec>("buildBrowserExtensions") {
    group = "distribution"
    description = "Build the Chromium and Firefox extensions with WXT."
    dependsOn(installExtensionDependencies)
    workingDir(extensionDir)
    commandLine(pnpmCommand("run", "build"))
    inputs.dir(extensionDir.dir("entrypoints"))
    inputs.dir(extensionDir.dir("lib"))
    inputs.dir(extensionDir.dir("public"))
    inputs.files(
        extensionDir.file("package.json"),
        extensionDir.file("pnpm-lock.yaml"),
        extensionDir.file("wxt.config.ts"),
        extensionDir.file("tsconfig.json"),
    )
    outputs.dir(chromiumExtensionOutput)
    outputs.dir(firefoxExtensionOutput)
}

val assembleInstallImage = tasks.register("assembleInstallImage") {
    group = "distribution"
    description = "Add the packaged Native Messaging host, extensions, and install scripts to the Compose app image."
    dependsOn("createDistributable")
    val appRoot = layout.buildDirectory.dir("compose/binaries/main/app")
    inputs.dir(appRoot)
    inputs.files(buildBrowserExtensions)
    inputs.files(
        rootProject.file("scripts/register-native-host.sh"),
        rootProject.file("scripts/register-native-host.ps1"),
        rootProject.file("scripts/unregister-native-host.sh"),
        rootProject.file("scripts/unregister-native-host.ps1"),
        rootProject.file("docs/install.md"),
        rootProject.file("docs/browser-extensions.md"),
        rootProject.file("docs/ipc-bridge.md"),
    )
    outputs.dir(appRoot)
    outputs.upToDateWhen { false }
    doLast {
        val root = appRoot.get().asFile
        val os = OperatingSystem.current()
        val image = when {
            os.isMacOsX -> File(root, "$packageNameValue.app")
            else -> File(root, packageNameValue)
        }
        check(image.isDirectory) { "Compose app image is missing: ${image.absolutePath}" }

        when {
            os.isMacOsX -> injectMacOsNativeHost(image)
            os.isWindows -> injectWindowsNativeHost(image)
            else -> injectLinuxNativeHost(image)
        }

        val extrasRoot = if (os.isMacOsX) root else image
        copyInstallExtras(extrasRoot)
        File(extrasRoot, "INSTALL.txt").writeText(installPointerText(os))
        if (os.isLinux) {
            copyInstallExtras(File(image, "lib/install"))
            File(image, "lib/install/INSTALL.txt").writeText(installPointerText(os))
        }
        if (os.isWindows) {
            copyInstallExtras(File(image, "app/install"))
            File(image, "app/install/INSTALL.txt").writeText(installPointerText(os))
        }
    }
}

/**
 * OpenJDK Windows fontconfig lacks `sequence.allfonts.UTF-8.zh*`, so AWT tray menus show
 * Chinese as □. After jlink, write `lib/fontconfig.properties` with those sequences
 * (same approach as Cryptomator). Runtime code also patches at launch for `run` / IDE.
 *
 * Keys mirror OpenJDK’s existing `UTF-8.{hi,ja,ko}` entries; values list component fonts
 * so AWT can fall through to Microsoft YaHei / SimSun-style CJK fonts on Chinese Windows.
 */
val windowsTrayChineseFontSequences = mapOf(
    "sequence.allfonts.UTF-8.zh" to
        "alphabetic,chinese-ms936,dingbats,symbol,chinese-ms936-extb",
    "sequence.allfonts.UTF-8.zh.TW" to
        "alphabetic,chinese-ms950,dingbats,symbol,chinese-ms950-extb",
    "sequence.allfonts.UTF-8.zh.HK" to
        "alphabetic,chinese-ms950,chinese-hkscs,dingbats,symbol,chinese-ms950-extb",
)

/**
 * Materialize `lib/fontconfig.properties` inside a jlink runtime image by merging
 * `fontconfig.properties.src` with [windowsTrayChineseFontSequences].
 *
 * @param runtimeRoot Compose/jlink runtime root (`…/compose/tmp/{main,release}/runtime`)
 * @param requireSrc when true (packaging), missing `.src` fails the build; when false, no-op
 */
fun patchWindowsRuntimeFontConfig(runtimeRoot: File, requireSrc: Boolean) {
    val libDir = File(runtimeRoot, "lib")
    // jlink ships the template as `.src`; AWT reads `fontconfig.properties` (no suffix).
    val src = File(libDir, "fontconfig.properties.src")
    if (!src.isFile) {
        check(!requireSrc) {
            "Windows runtime is missing fontconfig.properties.src under ${libDir.absolutePath}"
        }
        return
    }
    val props = Properties()
    src.inputStream().use { props.load(it) }
    val target = File(libDir, "fontconfig.properties")
    // Prefer an existing properties file if present (idempotent re-runs / prior patches).
    if (target.isFile) {
        target.inputStream().use { props.load(it) }
    }
    val missing = windowsTrayChineseFontSequences.filterKeys { !props.containsKey(it) }
    if (missing.isEmpty() && target.isFile) {
        logger.lifecycle("Windows tray fontconfig already includes UTF-8.zh sequences")
        return
    }
    props.putAll(missing)
    target.outputStream().use { out ->
        props.store(out, "fontconfig.properties.src + UTF-8.zh sequences (Windows AWT tray CJK)")
    }
    logger.lifecycle("Wrote ${target.absolutePath} with UTF-8.zh font sequences")
}

/**
 * Main (debug) packaging: patch the jlink runtime *after* `createRuntimeImage` and *before*
 * Compose copies it into the app image (`createDistributableImpl`).
 *
 * Declares [outputs] so Gradle’s dependency validation can see that
 * `…/lib/fontconfig.properties` is produced here — consumers must `dependsOn` this task.
 */
val patchWindowsTrayFontConfig = tasks.register("patchWindowsTrayFontConfig") {
    group = "distribution"
    description = "Add UTF-8.zh fontconfig sequences so Windows AWT tray menus can show Chinese."
    // Non-Windows builders never produce a Windows jlink image with fontconfig.properties.src.
    onlyIf { OperatingSystem.current().isWindows }
    dependsOn("createRuntimeImage")
    val runtimeDir = layout.buildDirectory.dir("compose/tmp/main/runtime")
    inputs.dir(runtimeDir)
    outputs.file(runtimeDir.map { it.file("lib/fontconfig.properties") })
    doLast { patchWindowsRuntimeFontConfig(runtimeDir.get().asFile, requireSrc = true) }
}

/** Same as [patchWindowsTrayFontConfig] for the release jlink runtime (`createReleaseRuntimeImage`). */
val patchWindowsTrayFontConfigRelease = tasks.register("patchWindowsTrayFontConfigRelease") {
    group = "distribution"
    description = "Add UTF-8.zh fontconfig sequences to the release Windows runtime."
    onlyIf { OperatingSystem.current().isWindows }
    dependsOn("createReleaseRuntimeImage")
    val runtimeDir = layout.buildDirectory.dir("compose/tmp/release/runtime")
    inputs.dir(runtimeDir)
    outputs.file(runtimeDir.map { it.file("lib/fontconfig.properties") })
    doLast { patchWindowsRuntimeFontConfig(runtimeDir.get().asFile, requireSrc = true) }
}

afterEvaluate {
    /*
     * Windows packaging task graph (Compose Desktop):
     *
     *   createRuntimeImage
     *         ↓
     *   patchWindowsTrayFontConfig   ← writes lib/fontconfig.properties (declared output)
     *         ↓
     *   createDistributableImpl      ← jpackage / image assembly; *reads* that properties file
     *         ↓
     *   createDistributable          ← umbrella lifecycle task
     *         ↓
     *   assembleInstallImage → packageMsi / packageDistributionForCurrentOS / packageInstallZip
     *         ↓
     *   packageInstallBundle
     *
     * Bug: wiring only `createDistributable.dependsOn(patch…)` left `createDistributableImpl`
     * as a sibling that still consumed the patch output. Gradle then fails with:
     *   Task ':desktopApp:createDistributableImpl' uses output of
     *   ':desktopApp:patchWindowsTrayFontConfig' without declaring dependency.
     *
     * Fix: put the edge on the *Impl* task (the real consumer). `dependsOn` declares the
     * producer→consumer relationship for validation; `mustRunAfter` reinforces ordering when
     * both tasks are already in the graph via other paths.
     */
    tasks.named("createDistributableImpl") {
        dependsOn(patchWindowsTrayFontConfig)
        mustRunAfter(patchWindowsTrayFontConfig)
    }
    tasks.named("createReleaseDistributableImpl") {
        dependsOn(patchWindowsTrayFontConfigRelease)
        mustRunAfter(patchWindowsTrayFontConfigRelease)
    }

    // Umbrella tasks: keep dependsOn so anything that only names createDistributable still
    // pulls the patch into the graph (e.g. assembleInstallImage → createDistributable).
    tasks.named("createDistributable") {
        dependsOn(patchWindowsTrayFontConfig)
        // After the app image exists, inject NM host / extensions / install docs.
        finalizedBy(assembleInstallImage)
    }
    tasks.named("createReleaseDistributable") {
        dependsOn(patchWindowsTrayFontConfigRelease)
    }

    // Installer / run entry points used by packageInstallBundle and local smoke runs.
    // dependsOn(assembleInstallImage) ensures extras are present; mustRunAfter(patch) is a
    // belt-and-suspenders ordering guard if packaging tasks join the graph without going
    // through createDistributableImpl’s dependsOn (should not happen, but cheap to keep).
    listOf(
        "packageDeb",
        "packageMsi",
        "packageDmg",
        "packageDistributionForCurrentOS",
        "runDistributable",
    ).forEach { taskName ->
        tasks.matching { it.name == taskName }.configureEach {
            dependsOn(assembleInstallImage)
            mustRunAfter(patchWindowsTrayFontConfig)
        }
    }
}

tasks.register<Zip>("packageInstallZip") {
    group = "distribution"
    description = "Zip the assembled desktop app image, packaged native host, extensions, and install docs."
    dependsOn(assembleInstallImage)
    val os = OperatingSystem.current()
    val osTag = when {
        os.isWindows -> "windows"
        os.isMacOsX -> "macos"
        else -> "linux"
    }
    val arch = System.getProperty("os.arch").orEmpty().ifBlank { "unknown" }
    archiveFileName.set("intranet-password-autofill-$packageVersionValue-$osTag-$arch.zip")
    destinationDirectory.set(layout.buildDirectory.dir("compose/binaries/main/zip"))
    from(layout.buildDirectory.dir("compose/binaries/main/app"))
}

val packageInstallDeb = tasks.register("packageInstallDeb") {
    group = "distribution"
    description = "Rebuild the Linux Deb so it keeps install scripts, extensions, and docs."
    dependsOn("packageDeb", assembleInstallImage)
    onlyIf { OperatingSystem.current().isLinux }
    val debDir = layout.buildDirectory.dir("compose/binaries/main/deb")
    val imageDir = layout.buildDirectory.dir("compose/binaries/main/app/$packageNameValue")
    inputs.dir(debDir)
    inputs.dir(imageDir)
    outputs.dir(debDir)
    outputs.upToDateWhen { false }
    doLast {
        val debFile = debDir.get().asFile.listFiles()?.firstOrNull { it.extension == "deb" }
            ?: error("Linux deb is missing under ${debDir.get().asFile.absolutePath}")
        val work = layout.buildDirectory.dir("compose/tmp/install-deb").get().asFile
        work.deleteRecursively()
        work.mkdirs()
        execOps(listOf("dpkg-deb", "-R", debFile.absolutePath, work.absolutePath))
        val installRoot = File(work, "opt/1key")
        check(installRoot.isDirectory) { "Deb is missing /opt/1key" }
        copyInstallExtras(installRoot)
        File(installRoot, "INSTALL.txt").writeText(installPointerText(OperatingSystem.current()))
        File(installRoot, "bin/$browserSupportName").setExecutable(true, false)
        File(installRoot, "register-native-host.sh").setExecutable(true, false)
        File(installRoot, "unregister-native-host.sh").setExecutable(true, false)
        File(installRoot, "lib/install/register-native-host.sh").setExecutable(true, false)
        File(installRoot, "lib/install/unregister-native-host.sh").setExecutable(true, false)
        val rebuilt = File(debFile.parentFile, debFile.name)
        execOps(listOf("fakeroot", "dpkg-deb", "--build", work.absolutePath, rebuilt.absolutePath))
    }
}

tasks.register("packageInstallBundle") {
    group = "distribution"
    description = "Build the current OS installer plus a portable zip (desktop app + NM helper + extensions)."
    dependsOn("packageDistributionForCurrentOS", "packageInstallZip")
    if (OperatingSystem.current().isLinux) {
        dependsOn(packageInstallDeb)
    }
}

fun copyInstallExtras(targetRoot: File) {
    targetRoot.mkdirs()
    copyDir(chromiumExtensionOutput.asFile, File(targetRoot, "extensions/chromium"))
    copyDir(firefoxExtensionOutput.asFile, File(targetRoot, "extensions/firefox"))
    copyFile(rootProject.file("scripts/register-native-host.sh"), File(targetRoot, "register-native-host.sh"), executable = true)
    copyFile(rootProject.file("scripts/unregister-native-host.sh"), File(targetRoot, "unregister-native-host.sh"), executable = true)
    copyFile(rootProject.file("scripts/register-native-host.ps1"), File(targetRoot, "register-native-host.ps1"))
    copyFile(rootProject.file("scripts/unregister-native-host.ps1"), File(targetRoot, "unregister-native-host.ps1"))
    val docsDir = File(targetRoot, "docs").apply { mkdirs() }
    copyFile(rootProject.file("docs/install.md"), File(docsDir, "install.md"))
    copyFile(rootProject.file("docs/browser-extensions.md"), File(docsDir, "browser-extensions.md"))
    copyFile(rootProject.file("docs/ipc-bridge.md"), File(docsDir, "ipc-bridge.md"))
}

fun injectLinuxNativeHost(image: File) {
    val launcher = File(image, "bin/$packageNameValue")
    check(launcher.isFile) { "Linux launcher is missing: ${launcher.absolutePath}" }
    injectBrowserSupportLauncher(
        launcher = launcher,
        helper = File(image, "bin/$browserSupportName"),
        cfgSearchRoot = image,
    )
    File(image, "bin/intranetpass-nmh").delete()
    File(image, "lib/app/intranetpass-nmh.cfg").delete()
}

fun injectWindowsNativeHost(image: File) {
    val launcher = File(image, "$packageNameValue.exe")
    check(launcher.isFile) { "Windows launcher is missing: ${launcher.absolutePath}" }
    injectBrowserSupportLauncher(
        launcher = launcher,
        helper = File(image, "$browserSupportName.exe"),
        cfgSearchRoot = image,
    )
    File(image, "intranetpass-nmh.bat").delete()
    File(image, "1key-nmh.bat").delete()
    val readme = File(image, "NATIVE-MESSAGING.txt")
    readme.writeText(
        """
        Native Messaging host:
          $browserSupportName.exe
        Start only the desktop app ($packageNameValue.exe). Browsers briefly launch the
        helper, which relays to the already-running UI over loopback and exits.
        """.trimIndent() + "\r\n",
    )
}

fun injectMacOsNativeHost(appBundle: File) {
    val macosDir = File(appBundle, "Contents/MacOS")
    macosDir.mkdirs()
    val launcher = File(macosDir, packageNameValue)
    check(launcher.isFile) { "macOS launcher is missing: ${launcher.absolutePath}" }
    injectBrowserSupportLauncher(
        launcher = launcher,
        helper = File(macosDir, browserSupportName),
        cfgSearchRoot = appBundle,
    )
    File(macosDir, "intranetpass-nmh").delete()
}

fun injectBrowserSupportLauncher(launcher: File, helper: File, cfgSearchRoot: File) {
    launcher.copyTo(helper, overwrite = true)
    helper.setExecutable(true, false)
    val sourceCfg = findLauncherCfg(cfgSearchRoot, launcher.nameWithoutExtension)
    val helperCfg = File(sourceCfg.parentFile, "${helper.nameWithoutExtension}.cfg")
    helperCfg.writeText(rewriteMainClass(sourceCfg.readText(), browserSupportMainClass))
}

fun findLauncherCfg(root: File, launcherBaseName: String): File {
    val candidates = listOf(
        File(root, "app/$launcherBaseName.cfg"),
        File(root, "lib/app/$launcherBaseName.cfg"),
        File(root, "Contents/app/$launcherBaseName.cfg"),
        File(root, "Contents/Java/$launcherBaseName.cfg"),
    )
    return candidates.firstOrNull { it.isFile }
        ?: error("Launcher cfg is missing for $launcherBaseName under ${root.absolutePath}")
}

fun windowsJavaArgFile(classPath: String, mainClass: String): String {
    val escaped = classPath.replace("\\", "\\\\").replace("\"", "\\\"")
    return "-cp\r\n\"$escaped\"\r\n$mainClass\r\n"
}

fun rewriteMainClass(cfg: String, mainClass: String): String {
    val pattern = Regex("(?m)^app\\.mainclass=.*$")
    check(pattern.containsMatchIn(cfg)) { "Launcher cfg does not declare app.mainclass" }
    return pattern.replace(cfg, "app.mainclass=$mainClass")
}

fun installPointerText(os: OperatingSystem): String {
    val start = when {
        os.isWindows -> "1Key.exe"
        os.isMacOsX -> "1Key.app"
        else -> "bin/1Key"
    }
    return """
        1Key — 安装包

        1. 只启动桌面应用：$start
           每次启动会自动把 Native Messaging 注册到独立宿主 $browserSupportName。
           浏览器会短暂拉起该宿主；不必手动启动它。
        2. 加载扩展：Chrome / Edge 加载 extensions/chromium；Firefox 临时加载 extensions/firefox/manifest.json。
        3. 完整步骤见 docs/install.md。
    """.trimIndent() + "\n"
}

fun copyDir(from: File, to: File) {
    check(from.isDirectory) { "Missing directory: ${from.absolutePath}" }
    to.deleteRecursively()
    from.copyRecursively(to, overwrite = true)
}

fun copyFile(from: File, to: File, executable: Boolean = false) {
    check(from.isFile) { "Missing file: ${from.absolutePath}" }
    to.parentFile?.mkdirs()
    from.copyTo(to, overwrite = true)
    if (executable) {
        to.setExecutable(true, false)
    }
}

fun execOps(command: List<String>) {
    val process = ProcessBuilder(command).inheritIO().start()
    val code = process.waitFor()
    check(code == 0) { "Command failed ($code): ${command.joinToString(" ")}" }
}
