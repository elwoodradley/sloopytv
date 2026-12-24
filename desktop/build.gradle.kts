import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// SloopyTV for macOS and Linux.
//
// The classic screens, view model and data layer are the Android app's own source files, compiled here
// unchanged (see `shared` below). What cannot run off Android is replaced:
//   src/main/kotlin/tv/sloopy/...   desktop versions of the platform pieces (player on libmpv,
//                                   vault on the desktop keyring, database, storage, recorder)
//   src/shims/kotlin/...            tiny stand-ins for the Android and TV-library APIs the shared
//                                   screens call (Surface, Text, BackHandler, Context, Intent...)
// Nothing in app/ is edited for the desktop.

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.ksp)
}

val appVersion = "0.6.51"
val portableLinux = providers.gradleProperty("portableLinux").isPresent

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.ui.text.ExperimentalTextApi",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-Xsuppress-version-warnings",
        )
    }
}

/** Android files that have a desktop replacement in src/main/kotlin (named *Desktop.kt). */
val replacedOnDesktop = listOf(
    "tv/sloopy/MainActivity.kt",
    "tv/sloopy/SloopyApp.kt",
    "tv/sloopy/TLog.kt",
    "tv/sloopy/CrashLog.kt",
    "tv/sloopy/SettingsLog.kt",
    "tv/sloopy/data/Vault.kt",
    "tv/sloopy/data/Storage.kt",
    "tv/sloopy/data/db/SloopyDb.kt",
    "tv/sloopy/player/**",
    "tv/sloopy/record/Recorder.kt",
    "tv/sloopy/update/Updater.kt",
)

// The Android sources, copied as they are into build/ minus the replaced files. A copy rather than
// a second source root so the exclusions cannot also hide a desktop file of the same name.
val shared by tasks.registering(Sync::class) {
    inputs.file(project.buildFile)
    from(rootProject.file("app/src/main/kotlin")) { exclude(replacedOnDesktop) }
    // Desktop Room's blocking calls run in a separate coroutine. The fallback insert must
    // inherit the transaction that just deleted the old rows, or it waits on its own writer.
    filesMatching("tv/sloopy/data/db/Dao.kt") {
        filter { line ->
            if (line.trim() == "fun insertBatchBlocking(list: List<ProgrammeEntity>)")
                """$line
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProgrammes(list: List<ProgrammeEntity>)"""
            else line
        }
    }
    filesMatching("tv/sloopy/data/Catalog.kt") {
        filter { line -> when {
            line.contains("db.programmes().insertBatchBlocking(list.map") ->
                line.replace("insertBatchBlocking", "insertProgrammes")
            line.trim().startsWith("suspend fun refreshEpg(") -> """
    private val guideLock = Mutex()
    ${line.substringBefore(" = withContext").trim()} = guideLock.withLock {
        desktopGuideRefresh(record, db, _refresh) { importGuide(record, force, minIntervalMs) }
    }
    ${line.replace("suspend fun refreshEpg(", "private suspend fun importGuide(").trim()}"""
            line.trim() == "importXmltv(record.id, newGen, url)" ->
                """$line.takeIf { it > 0 } ?: throw IOException("No listings in the guide for the current date range")"""
            line.contains("private val gens = HashMap") -> line.replace("HashMap", "java.util.concurrent.ConcurrentHashMap")
            else -> line
        } }
    }
    filesMatching("tv/sloopy/ui/SloopyViewModel.kt") {
        filter { line -> when {
            line.contains("fun refreshEpgNow()") -> line.replace("refreshEpgNow()", "refreshEpgNow(force: Boolean = false)")
            line.contains("catalog.refreshEpg(p, minIntervalMs") -> line.replace("p, minIntervalMs", "p, force, minIntervalMs")
            line.contains("runCatching { catalog.refreshEpg(p, force) }") ->
                """$line
            .onSuccess { _epgError.value = null }
            .onFailure { _epgError.value = TLog.userMessage(it) }"""
            line.contains("val ids = visibleChannels.value.mapNotNull { it.epgId }") ->
                line.replace("mapNotNull { it.epgId }", "map { tv.sloopy.data.channelEpgKey(it) }")
            line.contains("dropGuides(); kickSweep()") -> line.replace("dropGuides();", "dropGuides(); restartNowPlaying();")
            line.contains("val got = runCatching { catalog.programmesManyDirect") ->
                "$line\n                if (!kotlinx.coroutines.currentCoroutineContext().isActive) return"
            else -> line
        } }
    }
    // Keep launch checks and global prompts shared. Desktop owns its destination graph.
    filesMatching("tv/sloopy/ui/SloopyRoot.kt") {
        filter { line -> line.replace("else SloopyNav(vm,", "else tv.sloopy.desktop.DesktopNav(vm,") }
    }
    // The guide paints its timeline on a Canvas. Attach desktop input to the generated
    // row, reusing the same selection and menu callbacks as the keyboard.
    filesMatching("tv/sloopy/ui/guide/GuideScreen.kt") {
        filter { line -> when (line.trim()) {
            // A desktop resize (including the first layout after live TV) changes pixels per second.
            "var scrolledToNow by remember { mutableStateOf(false) }" -> line.replace("remember {", "remember(nowPx) {")
            "private fun GuideRow(" -> "$line modifier: Modifier,"
            "GuideRow(" -> """$line modifier = tv.sloopy.desktop.guideRowInput(
                c.name, CHANNEL_COL, hScroll, winStart, pxPerSec
            ) { epoch, menu ->
                if (grabbed == null && !quit && !vm.modalUp) {
                    hoverGroup = null
                    cursorRow = i
                    cursorEpoch = epoch ?: nowEpoch
                    val programme = epoch?.let { cellAt(progs, it) }
                    if (menu) cellMenu = c to programme else select(c, programme)
                }
            },"""
            "Row(Modifier.fillMaxWidth().height(ROW_H)) {" -> line.replace("Row(Modifier", "Row(modifier")
            "if (id != groupNow) { pendingGroup = true; vm.selectGroup(id) }" -> "hoverGroup = null; $line"
            "Box(Modifier.width(CHANNEL_COL).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {" ->
                line.replace("Box(Modifier", "Box(tv.sloopy.desktop.groupHeader { setRail(Rail.GROUPS) }")
            else -> if (line.contains("LaunchedEffect(hScroll.maxValue)")) {
                line.replace("LaunchedEffect(hScroll.maxValue)", "LaunchedEffect(hScroll.maxValue, nowPx)")
            } else if (line.contains("Groups · Left or Back to change")) {
                line.replace("Groups · Left or Back to change", "Groups · Click to select")
                    .replace("Groups · hold OK for more · Menu sorts", "Groups · Right-click for more")
            } else line
        } }
    }
    // Theme.kt's `Font(R.font.x, ...)` must reach the desktop loader in
    // shims/tv/sloopy/ui/theme/FontRes.kt, not Compose's resource-id Font, which desktop cannot load.
    filesMatching("tv/sloopy/ui/theme/Theme.kt") {
        filter { line -> if (line == "import androidx.compose.ui.text.font.Font") "import tv.sloopy.ui.theme.Font" else line }
    }
    into(layout.buildDirectory.dir("shared/kotlin"))
}

sourceSets.main {
    kotlin.srcDir(shared)
    kotlin.srcDir("src/shims/kotlin")
    resources.srcDir(layout.buildDirectory.dir("shared/res"))
}

// Fonts and the toad mark from the Android resources, served from the classpath.
val sharedRes by tasks.registering(Sync::class) {
    from(rootProject.file("app/src/main/res/font")) { into("font") }
    from(rootProject.file("app/src/main/res/drawable-nodpi")) { into("drawable") }
    from(rootProject.file("app/src/main/assets")) { into("assets") }
    into(layout.buildDirectory.dir("shared/res"))
}
tasks.named("processResources") { dependsOn(sharedRes) }
tasks.matching { it.name == "kspKotlin" }.configureEach { dependsOn(shared) }

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kxml2)   // XmlPull for the guide parser; Android has it built in

    implementation(if (portableLinux) compose.desktop.linux_x64 else compose.desktop.currentOs)
    implementation(compose.foundation)
    implementation(compose.material)
    implementation(compose.materialIconsExtended)
    testImplementation(kotlin("test"))
    implementation(compose.ui)
    implementation(compose.runtime)
    implementation(libs.jb.navigation.compose)
    implementation(libs.jb.lifecycle.viewmodel.compose)
    implementation(libs.jb.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.room.runtime)
    implementation(libs.sqlite.bundled)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences.core)

    implementation(libs.okhttp)
    implementation(libs.smbj)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.nanohttpd)
    implementation(libs.zxing.core)
    implementation(libs.jna)
}

compose.desktop {
    application {
        mainClass = "tv.sloopy.desktop.MainKt"
        jvmArgs += listOf("-Xmx1g")
        if (System.getProperty("os.name").startsWith("Linux")) jvmArgs += listOf("-Dskiko.renderApi=OPENGL", "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Rpm, TargetFormat.Dmg)
            packageName = if (System.getProperty("os.name").startsWith("Mac")) "SloopyTV" else "sloopytv"
            packageVersion = appVersion
            description = "SloopyTV: an IPTV player for Xtream Codes and M3U"
            vendor = "SloopyTV"
            modules("java.sql", "java.naming", "jdk.unsupported", "java.management", "jdk.crypto.ec")
            macOS {
                iconFile.set(project.file("packaging/sloopytv.icns"))
                bundleID = "tv.sloopy.desktop"
                // Apple requires a positive first component for CFBundleShortVersionString.
                packageVersion = "1." + appVersion.substringAfter('.')
            }
            linux {
                iconFile.set(project.file("packaging/sloopytv.png"))
                packageName = "sloopytv"
                debPackageVersion = appVersion
                rpmPackageVersion = appVersion.replace('-', '_')
                appCategory = "AudioVideo"
                menuGroup = "AudioVideo"
                shortcut = true
                debMaintainer = "sloopytv@users.noreply.github.com"
            }
        }
        buildTypes.release.proguard { isEnabled.set(false) }
    }
}

// Cross-build from any JDK 17 host. Unlike the native Linux package, this uses system Java.
if (portableLinux) {
    tasks.register<Tar>("linuxPortable") {
        val folder = "sloopytv-$appVersion-linux-x86_64-portable"
        archiveFileName.set("$folder.tar.gz")
        compression = Compression.GZIP
        destinationDirectory.set(rootProject.layout.projectDirectory.dir("dist"))
        into(folder) {
            from("packaging") { include("sloopytv.desktop", "sloopytv.png") }
            from("README.md")
            from("packaging/install.sh") { filePermissions { unix("755") } }
            into("sloopytv/bin") {
                from("packaging/sloopytv")
                filePermissions { unix("755") }
            }
            into("sloopytv/lib") {
                from(tasks.named("jar"))
                from(configurations.runtimeClasspath)
            }
        }
    }
}
