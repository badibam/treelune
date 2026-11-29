import javax.inject.Inject
import java.io.File
import java.util.Properties
import org.gradle.process.ExecOperations

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "app.treelune"
    compileSdk = 37
    // Pinned rather than left to the AGP default: the F-Droid build server must resolve the
    // same toolchain, or the APKs cannot be compared.
    buildToolsVersion = "37.0.0"
    // Pinned for the same reason: it compiles the Tailscale node's library (buildGoLibrary)
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "app.treelune"
        minSdk = 26
        targetSdk = 34
        versionCode = 45
        versionName = "0.9.13"

        // arm64 alone: the Tailscale node's library is compiled for it only (buildGoLibrary), and
        // an APK whose processors carry different native libraries is refused by F-Droid's checks
        ndk {
            abiFilters += "arm64-v8a"
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }
    
    // Without the dependencies block Google's tools add to an APK, encrypted with Google's key:
    // nobody else can read it, and F-Droid's checks report it
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Release signing. The keystore and its passwords live outside the repository and
    // reach the build through the environment: a gitignored file at the root would still
    // be swept away by `git clean -xdf`, and this key cannot be regenerated -- it is the
    // app's identity to every phone that installed it.
    //
    // No config at all when the environment is silent, rather than a placeholder password:
    // a release signed with the wrong key installs nowhere and says nothing about why.
    signingConfigs {
        val store = System.getenv("TREELUNE_KEYSTORE")
        if (store != null) {
            create("release") {
                storeFile = file(store)
                storePassword = System.getenv("TREELUNE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TREELUNE_KEY_ALIAS")
                keyPassword = System.getenv("TREELUNE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
            isMinifyEnabled = false
            // x86_64 as well, for the bench's emulator: arm64 alone runs there through translation,
            // SQLite included, two hours for the demo's install. Without the Tailscale library
            // there, which FunnelNative.available reports; the release stays arm64 alone
            ndk {
                abiFilters += "x86_64"
            }
        }

        release {
            isMinifyEnabled = true
            // Off: every resource is resolved by name at runtime (strings through
            // StringsManager's getIdentifier, icons and sounds the same way), references
            // the shrinker cannot see -- it strips them all, and the release shows raw keys.
            isShrinkResources = false
            isDebuggable = false
            signingConfig = signingConfigs.findByName("release")

            // Reproducible release: PNG crunching varies from machine to machine, and VCS info
            // would embed the state of the working tree.
            isCrunchPngs = false
            vcsInfo.include = false
            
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
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    // SoundPool opens a sound through a file descriptor into the APK, which a compressed entry
    // cannot give: the themes' FLAC sounds are stored as they are (FLAC is compressed already)
    androidResources {
        noCompress += "flac"
    }
    // Robolectric's tests read the app's resources and assets as the phone would (DemoInstallTest)
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-opt-in=kotlin.ExperimentalUnsignedTypes")
    }
}

// Name the release APK after the version: the release command attaches it by that name
androidComponents {
    // The Tailscale node's library, built for each variant's native libraries only: type-checking
    // the Kotlin (./run compile) never waits for Go
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildGoLibrary, GoLibraryTask::outputDir)
    }
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { output ->
            (output as com.android.build.api.variant.impl.VariantOutputImpl)
                .outputFileName.set("treelune-v${output.versionName.get()}.apk")
        }
    }
}

// Strings Resource Generation Task
//
// A source carries its locale in its file name: `shared.xml` and `strings.xml` hold the
// default (English, what Android falls back to when the phone's language has no translation),
// `shared-fr.xml` and `strings-fr.xml` hold the French one. One output per locale -- `values/`
// for the default, `values-<locale>/` for the rest -- so the runtime needs no locale code of
// its own: StringsManager looks a key up through context.resources, which already picks the
// file matching the phone.
//
// A source with no translation lands in the default output alone, where every locale reaches
// it by fallback. That is what ai_prompt_chunks.xml wants: those go to the AI, not on screen.
tasks.register("generateStringResources") {
    description = "Generate string resources from tool, theme and shared XML files, one output per locale"
    group = "build"
    
    val toolsDir = file("src/main/java/app/treelune/tools")
    val themesDir = file("src/main/java/app/treelune/themes")
    val sharedStringsDir = file("src/main/java/app/treelune/core/strings/sources") // Sources strings shared
    val resDir = file("src/main/res")
    
    // Gradle cache: run if any source changed
    inputs.dir(toolsDir)
    inputs.dir(themesDir)
    if (sharedStringsDir.exists()) inputs.dir(sharedStringsDir)
    outputs.files(stringSourcesByLocale(toolsDir, themesDir, sharedStringsDir).keys.map { localeOutputFile(resDir, it) })
    
    doLast {
        println("Generating string resources...")
        
        stringSourcesByLocale(toolsDir, themesDir, sharedStringsDir).forEach { (locale, sources) ->
            val aggregatedStrings = StringBuilder()
            aggregatedStrings.append("""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!-- Auto-generated strings from tools - DO NOT EDIT MANUALLY -->
""")
            
            sources.forEach { (sourceFile, prefix) ->
                println("Processing ${if (locale.isEmpty()) "default" else locale} strings: ${sourceFile.name} -> $prefix")
                processStrings(sourceFile, prefix, aggregatedStrings)
            }
            
            aggregatedStrings.append("</resources>")
            
            val outputFile = localeOutputFile(resDir, locale)
            outputFile.parentFile.mkdirs()
            outputFile.writeText(aggregatedStrings.toString())
            println("Generated: ${outputFile.parentFile.name}/${outputFile.name}")
        }
    }
}

/**
 * Where a locale's generated file goes: values/ for the default, values-<locale>/ for the rest.
 */
fun localeOutputFile(resDir: File, locale: String): File =
    File(resDir, if (locale.isEmpty()) "values/strings_generated.xml" else "values-$locale/strings_generated.xml")

/**
 * Group the string sources by locale, in the order they must be aggregated.
 *
 * The locale is the `-xx` (or `-xx-rYY`) suffix of the file's base name, absent for the default,
 * which the map keys as "". Each source is paired with the namespace its keys take: the tool's
 * own name for a tool source, "theme_" and its name for a theme's, "shared" for everything under
 * the shared sources directory.
 */
fun stringSourcesByLocale(toolsDir: File, themesDir: File, sharedDir: File): Map<String, List<Pair<File, String>>> {
    val localePattern = Regex("""^.+?(?:-([a-zA-Z]{2}(?:-r[A-Z]{2})?))?\.xml$""")
    val byLocale = sortedMapOf<String, MutableList<Pair<File, String>>>()
    
    fun collect(sourceFile: File, prefix: String) {
        val match = localePattern.matchEntire(sourceFile.name) ?: return
        byLocale.getOrPut(match.groupValues[1]) { mutableListOf() }.add(sourceFile to prefix)
    }
    
    if (toolsDir.exists()) {
        toolsDir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { toolDir ->
            toolDir.listFiles()
                ?.filter { it.name.startsWith("strings") && it.extension == "xml" }
                ?.sortedBy { it.name }
                ?.forEach { collect(it, toolDir.name) }
        }
    }
    
    if (themesDir.exists()) {
        themesDir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { themeDir ->
            themeDir.listFiles()
                ?.filter { it.name.startsWith("strings") && it.extension == "xml" }
                ?.sortedBy { it.name }
                ?.forEach { collect(it, "theme_${themeDir.name}") }
        }
    }

    if (sharedDir.exists()) {
        sharedDir.listFiles()
            ?.filter { it.extension == "xml" }
            ?.sortedBy { it.name }
            ?.forEach { collect(it, "shared") }
    }
    
    return byLocale
}

/**
 * Process strings.xml file and add prefixed entries to output
 */
fun processStrings(stringsFile: File, prefix: String, output: StringBuilder) {
    try {
        val xmlContent = stringsFile.readText()
        
        // Extracts <string name="key">value</string>, across several lines and through escaped characters
        val stringPattern = """<string\s+name="([^"]+)"[^>]*>(.*?)</string>""".toRegex(RegexOption.DOT_MATCHES_ALL)
        
        output.appendLine("<!-- $prefix -->")
        
        stringPattern.findAll(xmlContent).forEach { match ->
            val key = match.groupValues[1]
            val rawValue = match.groupValues[2].trim()
            val prefixedKey = "${prefix}_${key}"
            
            // Clean and validate the string content
            val cleanedValue = cleanAndEscapeXmlString(rawValue)
            
            output.appendLine("""    <string name="$prefixedKey">$cleanedValue</string>""")
        }
        
        output.appendLine()
        
    } catch (e: Exception) {
        println("Error processing $stringsFile: ${e.message}")
    }
}

/**
 * Clean and escape an XML string for Android
 * Handles apostrophes, quotes and placeholders
 * PRESERVE line breaks in CDATA sections (AI prompts need markdown formatting)
 */
fun cleanAndEscapeXmlString(value: String): String {
    // Check if this is a CDATA section (AI prompts)
    val isCDATA = value.startsWith("<![CDATA[") && value.endsWith("]]>")

    var result = if (isCDATA) {
        // For CDATA: preserve line breaks by replacing with placeholder
        // Android resources collapse whitespace even in CDATA, so we use a placeholder
        value.trim().replace("\n", "###NEWLINE###")
    } else {
        // For normal strings: collapse whitespace as before
        value.replace(Regex("\\s+"), " ").trim()
    }

    // 2. Apostrophes and quotes: each one not escaped already, a text mixing both kinds included
    result = result.replace(Regex("(?<!\\\\)'"), "\\\\'")
    result = result.replace(Regex("(?<!\\\\)\""), "\\\\\"")

    // 3. Convert placeholders to the Android format, unless they already are
    if (!result.contains("%1\$")) {
        result = result.replace("%s", "%1\$s")
                       .replace("%d", "%1\$d")
    }

    // 4. Final pass: strip the invisible control characters that break Unicode decoding
    // PRESERVE newlines (\n) and tabs (\t) for CDATA
    if (isCDATA) {
        result = result.replace(Regex("[\\u0000-\\u0008\\u000B-\\u000C\\u000E-\\u001F\\u007F-\\u009F]"), "")
    } else {
        result = result.replace(Regex("[\\u0000-\\u001F\\u007F-\\u009F]"), "")
    }

    return result
}

// Strings are rebuilt on every build. Icons are not: scripts/generate_icons.py writes them
// from third_party/lucide, and its output is versioned, so the build needs neither the script
// nor its inputs.
tasks.named("preBuild") {
    dependsOn("generateStringResources")
}

// The app's own SQLite built for the computer the tests run on: the Android build only holds the
// phone's, and its loader takes a file named by the two properties set below. The JVM package
// holds one per platform, under natives/<platform>/; one it does not hold fails the build, named.
val hostSqliteNative: Pair<String, String> = run {
    val os = System.getProperty("os.name").lowercase()
    val arch = when (val a = System.getProperty("os.arch").lowercase()) {
        "amd64", "x86_64" -> "x64"
        "aarch64", "arm64" -> "arm64"
        else -> a
    }
    when {
        os.contains("linux") && arch in setOf("x64", "arm64") -> "linux_$arch" to "libsqliteJni.so"
        os.contains("mac") && arch in setOf("x64", "arm64") -> "osx_$arch" to "libsqliteJni.dylib"
        os.contains("windows") && arch == "x64" -> "windows_x64" to "sqliteJni.dll"
        else -> throw GradleException("No SQLite for the tests on this computer: ${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
    }
}
val hostSqlite: Configuration by configurations.creating { isTransitive = false }
val hostSqliteDir = layout.buildDirectory.dir("host-sqlite")
val extractHostSqlite by tasks.registering(Copy::class) {
    from({ zipTree(hostSqlite.singleFile) }) {
        include("natives/${hostSqliteNative.first}/${hostSqliteNative.second}")
        eachFile { path = name }
    }
    includeEmptyDirs = false
    into(hostSqliteDir)
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    
    // Room database
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    // The app's own SQLite, JSON functions included, in place of the phone's (AppDatabase)
    implementation("androidx.sqlite:sqlite-bundled:2.6.2")
    
    // JSON Schema validation
    implementation("com.networknt:json-schema-validator:1.0.87")
    
    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // HTTP client for AI API calls
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // JSON serialization for AI provider communication
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
    // Real org.json on the JVM: the android.jar stub throws on every call, which would
    // leave the key-rename used by the database migration untestable.
    testImplementation("org.json:json:20240303")
    // A real SQLite with its JSON functions, to run the entry filters' SQL as the phone would
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")
    // The app on the computer, its database included, for what only the whole app shows (DemoInstallTest)
    testImplementation("org.robolectric:robolectric:4.16.1")
    hostSqlite("androidx.sqlite:sqlite-bundled-jvm:2.6.2")
    // The bench (docs/design/local-models.md): the app plays a scenario on the emulator, run by ./run bench
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
// Some tests read files rather than classes -- the icon index and the generated drawables, the
// L1 prompt whose examples they check -- so gradle has to know about them, or a regenerated icon
// set or an edited prompt leaves the tests "up to date".
tasks.withType<Test>().configureEach {
    dependsOn(extractHostSqlite)
    systemProperty("androidx.sqlite.driver.bundled.path", hostSqliteDir.get().asFile.absolutePath)
    systemProperty("androidx.sqlite.driver.bundled.name", hostSqliteNative.second)
    inputs.dir("src/main/assets/icons")
    inputs.dir("src/main/assets/demo")
    inputs.dir("src/main/res/drawable")
    inputs.file("src/main/java/app/treelune/core/strings/sources/ai_prompt_chunks.xml")
}

/**
 * Compiles the app's Tailscale node (src/main/go, docs/design/funnel-access.md) into
 * libtreelune_funnel.so for arm64, with the NDK. It builds from the module's vendor/ alone, the
 * network off, so that the build is the same offline and on F-Droid's server; and reproducibly:
 * no paths, no VCS stamp, no build id, no symbols. The APK is arm64 alone (abiFilters).
 */
abstract class GoLibraryTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val module: DirectoryProperty

    /** The go command, or "" when neither local.properties nor the PATH has one. */
    @get:Input
    abstract val goBinary: Property<String>

    @get:Internal
    abstract val ndkDirectory: DirectoryProperty

    @get:Input
    abstract val minSdk: Property<Int>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val go = goBinary.get().ifEmpty {
            throw GradleException("Go not found: set go.dir in local.properties, or put go on the PATH")
        }
        val clang = ndkDirectory.get().asFile.resolve("toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android${minSdk.get()}-clang")
        if (!clang.isFile) throw GradleException("NDK clang not found: $clang -- install the NDK version pinned in build.gradle.kts")
        val out = outputDir.get().dir("arm64-v8a").asFile
        out.deleteRecursively()
        out.mkdirs()
        exec.exec {
            workingDir = module.get().asFile
            executable = go
            args("build", "-buildmode=c-shared", "-trimpath", "-buildvcs=false", "-ldflags=-s -w -buildid=",
                "-o", out.resolve("libtreelune_funnel.so").absolutePath, ".")
            environment(mapOf(
                "GOFLAGS" to "-mod=vendor", "GOPROXY" to "off", "GOTOOLCHAIN" to "local",
                "CGO_ENABLED" to "1", "GOOS" to "android", "GOARCH" to "arm64", "CC" to clang.absolutePath
            ))
        }
        // The C header cgo writes beside the library is not for the APK
        out.resolve("libtreelune_funnel.h").delete()
    }
}

val buildGoLibrary = tasks.register<GoLibraryTask>("buildGoLibrary") {
    description = "Compile the Tailscale node's Go library for arm64"
    group = "build"
    module.set(layout.projectDirectory.dir("src/main/go"))
    goBinary.set(providers.provider {
        val props = rootProject.file("local.properties")
        val dir: String? = if (props.isFile) Properties().apply { props.inputStream().use { load(it) } }.getProperty("go.dir") else null
        val candidates: List<File> = if (dir != null) listOf(File(dir, "bin/go"))
            else System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, "go") }
        candidates.firstOrNull { it.isFile }?.absolutePath ?: ""
    })
    ndkDirectory.set(androidComponents.sdkComponents.ndkDirectory)
    minSdk.set(android.defaultConfig.minSdk ?: 26)
    outputDir.set(layout.buildDirectory.dir("go/jniLibs"))
}
