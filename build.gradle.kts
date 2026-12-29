import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.getSupportedKotlinVersion
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.targets.wasm.d8.D8EnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.d8.D8Plugin
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import java.io.ByteArrayOutputStream
import java.io.OutputStream

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
    `maven-publish`
}

group = "com.isycat"
version = providers.gradleProperty("publishVersion").getOrElse("0.1.0-SNAPSHOT")

val wgpuDir = layout.buildDirectory.dir("wgpu-native")
val wgpuTools = layout.projectDirectory.dir("tools/wgpu-native")
val wgpuPatches = wgpuTools.asFileTree.matching { include("*.patch") }

val wgpuSource by tasks.registering {
    description = "Fetches wgpu-native at the pinned release and applies tools/wgpu-native to it."
    val release = libs.versions.wgpu.native.get()
    val source = wgpuDir.map { it.dir("source") }
    val patches = wgpuPatches.files.sorted()
    val bindings = wgpuTools.file("bindings.rs").asFile
    val commands = objects.newInstance<Commands>().exec
    inputs.property("release", release)
    inputs.files(patches, bindings)
    outputs.dir(source)
    doLast {
        val dir = source.get().asFile
        dir.deleteRecursively()
        commands.exec {
            commandLine(
                "git", "-c", "advice.detachedHead=false", "-c", "core.autocrlf=false", "clone", "--quiet", "--depth", "1", "--branch",
                release, "--recurse-submodules", "--shallow-submodules", "https://github.com/gfx-rs/wgpu-native", dir.path,
            )
        }
        commands.exec {
            workingDir(dir)
            commandLine(listOf("git", "apply", "--ignore-whitespace") + patches.map { it.path })
        }
        bindings.copyTo(dir.resolve("ffi/bindings.rs"), overwrite = true)
    }
}

interface Commands {
    @get:javax.inject.Inject
    val exec: ExecOperations
}

val shaderSources by tasks.registering {
    description = "Turns src/commonMain/wgsl into Kotlin constants, so that every platform draws with the same shaders."
    val shaders = layout.projectDirectory.dir("src/commonMain/wgsl")
    val output = layout.buildDirectory.dir("generated/shaders")
    inputs.dir(shaders)
    outputs.dir(output)
    doLast {
        val constants = shaders.asFile.listFiles().orEmpty().filter { it.extension == "wgsl" }.sorted().joinToString("\n") { file ->
            val code = file.readText().replace("\r\n", "\n")
            check("\"\"\"" !in code && '$' !in code) { "${file.name} holds characters a raw Kotlin string cannot" }
            "    const val ${file.nameWithoutExtension.uppercase()} = \"\"\"\n$code\"\"\"\n"
        }
        val file = output.get().file("com/isycat/ditto3d/renderer/Shaders.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package com.isycat.ditto3d.renderer\n\ninternal object Shaders {\n$constants}\n")
    }
}

val wgpuConstants by tasks.registering {
    description = "Turns the constants and struct layouts in tools/wgpu-native/bindings.rs into Kotlin constants for the JVM."
    val bindings = wgpuTools.file("bindings.rs").asFile
    val output = layout.buildDirectory.dir("generated/wgpu")
    inputs.file(bindings)
    outputs.dir(output)
    doLast {
        val code = bindings.readText()
        val flags = Regex("""pub type (\w+) = WGPUFlags ;""").findAll(code).map { it.groupValues[1] }.toSet()
        val numbers = Regex("""pub const (\w+) : (\w+) = (\d+) ;""").findAll(code).map { match ->
            val (name, type, value) = match.destructured
            if (type in flags) "$name: Long = $value" else "$name: Int = ${value.toLong().toInt()}"
        }
        val sizes = Regex("""size_of :: < (\w+) > \(\) - (\d+)usize""").findAll(code)
            .map { "${it.groupValues[1]}_SIZE: Long = ${it.groupValues[2]}" }
        val fields = Regex("""offset_of ! \((\w+) , (\w+)\) - (\d+)usize""").findAll(code)
            .map { it.destructured.let { (struct, field, offset) -> "${struct}_${field.removeSuffix("_")}: Long = $offset" } }
        val file = output.get().file("com/isycat/ditto3d/renderer/wgpu/Constants.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            (numbers + sizes + fields)
                .joinToString("\n", "package com.isycat.ditto3d.renderer.wgpu\n\n", "\n") { "internal const val $it" },
        )
    }
}

abstract class BuildWgpu : DefaultTask() {
    @get:Input
    abstract val release: Property<String>

    @get:Input
    abstract val toolchain: Property<String>

    @get:Input
    abstract val rustTarget: Property<String>

    @get:Input
    abstract val features: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val changes: ConfigurableFileCollection

    @get:Internal
    abstract val source: DirectoryProperty

    @get:Internal
    abstract val cargoTarget: DirectoryProperty

    /** Whether it is a library a program loads as it runs, and not one linked into the program. */
    @get:Input
    abstract val shared: Property<Boolean>

    @get:OutputFile
    abstract val library: RegularFileProperty

    @get:javax.inject.Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val kind = if (shared.get()) arrayOf("cdylib", "--", "-C", "strip=symbols") else arrayOf("staticlib")
        run(
            "cargo", "rustc", "--release", "--quiet", "--lib", "--no-default-features",
            "--features", features.get(), "--target", rustTarget.get(), "--crate-type", *kind,
        )
        val file = library.get().asFile
        cargoTarget.get().file("${rustTarget.get()}/release/${file.name}").asFile.copyTo(file, overwrite = true)
        if (!shared.get()) keepRustToItself()
    }

    /**
     * A static Rust library brings Rust's standard library along, and a program that links two of them can fail on the
     * symbols both define. So every symbol but WebGPU's own functions gets a name no other library has.
     */
    private fun keepRustToItself() {
        val file = library.get().asFile
        val rust = File(output("rustc", "--print", "sysroot").trim())
        val tools = rust.resolve("lib/rustlib/${output("rustc", "--print", "host-tuple").trim()}/bin")
        val names = temporaryDir.resolve("names")
        val symbols = output(
            tools.resolve("llvm-nm").path,
            "--defined-only",
            "--extern-only",
            "--format=just-symbols",
            "--quiet",
            file.path,
        )
            .lineSequence()
            .filterNot { it.isBlank() || it.endsWith(":") || it.removePrefix("_").startsWith("wgpu") }
            .toSortedSet()
        names.writeText(symbols.joinToString("\n", postfix = "\n") { "$it ditto3d_renderer_$it" })
        run(tools.resolve("llvm-objcopy").path, "--redefine-syms=${names.path}", file.path)
    }

    private fun output(vararg command: String): String = ByteArrayOutputStream().also { run(*command, output = it) }.toString()

    private fun run(vararg command: String, output: OutputStream = System.out) {
        exec.exec {
            workingDir(source)
            environment("CARGO_TARGET_DIR", cargoTarget.get().asFile.path)
            environment("RUSTUP_TOOLCHAIN", toolchain.get())
            commandLine(*command)
            standardOutput = output
        }
    }
}

/** What each native target draws with, the Rust target its library is built for, and where the JVM's jar holds its shared one. */
class NativeGpu(val rustTarget: String, val features: String, val shared: String)

fun nativeGpu(target: KonanTarget): NativeGpu = when (target) {
    KonanTarget.MINGW_X64 -> NativeGpu("x86_64-pc-windows-gnu", "wgsl,vulkan", "windows-x64/wgpu_native.dll")
    KonanTarget.LINUX_X64 -> NativeGpu("x86_64-unknown-linux-gnu", "wgsl,vulkan", "linux-x64/libwgpu_native.so")
    KonanTarget.MACOS_ARM64 -> NativeGpu("aarch64-apple-darwin", "wgsl,metal", "macos-arm64/libwgpu_native.dylib")
    else -> error("No WebGPU library for $target")
}

fun buildWgpu(name: String, gpu: NativeGpu, file: Provider<RegularFile>, isShared: Boolean) = tasks.register<BuildWgpu>(name) {
    group = "build"
    description = "Builds wgpu-native as a ${if (isShared) "shared" else "static"} library for ${gpu.rustTarget} with cargo."
    dependsOn(wgpuSource)
    release = libs.versions.wgpu.native
    toolchain = libs.versions.rust
    rustTarget = gpu.rustTarget
    features = gpu.features
    shared = isShared
    changes.from(wgpuPatches, wgpuTools.file("bindings.rs"))
    source = wgpuDir.map { it.dir("source") }
    cargoTarget = wgpuDir.map { it.dir("target") }
    library = file
    // CI puts libraries it has already built in place.
    val prebuilt = providers.gradleProperty("wgpuPrebuilt").isPresent
    onlyIf("wgpuPrebuilt is not set") { !prebuilt }
}

/** The shared libraries for the JVM, by their place in the jar. */
val sharedWgpu = listOf(KonanTarget.MINGW_X64, KonanTarget.LINUX_X64, KonanTarget.MACOS_ARM64).map(::nativeGpu).associate { gpu ->
    gpu.shared to wgpuDir.map { it.file("lib/${gpu.rustTarget}/${gpu.shared.substringAfter('/')}") }
}

val buildWgpuJvm = nativeGpu(HostManager.host).let { buildWgpu("buildWgpuJvm", it, sharedWgpu.getValue(it.shared), isShared = true) }

val jvmLibraries by tasks.registering(Sync::class) {
    description = "Gathers the shared libraries for the JVM: this computer's, and the others where CI has put them in place."
    dependsOn(buildWgpuJvm)
    into(layout.buildDirectory.dir("generated/jvmLibraries"))
    sharedWgpu.forEach { (place, file) -> from(file) { into("com/isycat/ditto3d/renderer/wgpu/${place.substringBefore('/')}") } }
}

kotlin {
    explicitApi()
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm {
        compilerOptions {
            // The first with the foreign function API.
            jvmTarget = JvmTarget.JVM_22
            freeCompilerArgs.add("-Xjdk-release=22")
        }
    }
    linuxX64()
    mingwX64()
    macosArm64()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { d8() }

    targets.withType<KotlinNativeTarget>().configureEach {
        val gpu = nativeGpu(konanTarget)
        val name = name.replaceFirstChar(Char::uppercase)
        val library = wgpuDir.map { it.file("lib/${gpu.rustTarget}/libwgpu_native.a") }
        val build = buildWgpu("buildWgpu$name", gpu, library, isShared = false)
        compilations.getByName("main").cinterops.create("wgpu") {
            definitionFile.set(layout.projectDirectory.file("src/nativeInterop/cinterop/wgpu.def"))
            includeDirs(wgpuDir.map { it.dir("source/ffi") }, wgpuDir.map { it.dir("source/ffi/webgpu-headers") })
            extraOpts("-libraryPath", library.get().asFile.parentFile.path, "-staticLibrary", library.get().asFile.name)
            tasks.named(interopProcessingTaskName) {
                dependsOn(build)
                inputs.file(library)
            }
        }
        binaries.withType<TestExecutable>().configureEach {
            val runsHere = konanTarget == HostManager.host
            linkTaskProvider.configure { enabled = runsHere }
        }
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("desktop") {
                withJvm()
                group("native")
            }
        }
    }

    sourceSets {
        jvmMain {
            kotlin.srcDir(wgpuConstants)
            resources.srcDir(jvmLibraries)
        }
        commonMain { kotlin.srcDir(shaderSources) }
        commonTest.dependencies { implementation(kotlin("test")) }
        named { name -> listOf("common", "desktop", "jvm", "wasm", "web").none(name::startsWith) }.configureEach {
            languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi")
        }
        named { it.startsWith("wasmJs") }.configureEach { languageSettings.optIn("kotlin.js.ExperimentalWasmJsInterop") }
    }
}

@OptIn(ExperimentalWasmDsl::class)
plugins.withType<D8Plugin> {
    the<D8EnvSpec>().installationDirectory.set(layout.buildDirectory.dir("tools/d8"))
}

ktlint {
    version.set(libs.versions.ktlint.asProvider())
    filter { exclude { "generated" in it.file.path } }
}

detekt {
    buildUponDefaultConfig = true
    parallel = true
    config.setFrom(file("config/detekt/detekt.yml"))
    val desktop = listOf("desktopMain", "desktopTest", "jvmMain", "jvmTest", "nativeMain", "nativeTest")
    source.setFrom((listOf("commonMain", "commonTest", "wasmJsMain") + desktop).map { "src/$it/kotlin" })
}

configurations.matching { it.name == "detekt" }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin") useVersion(getSupportedKotlinVersion())
    }
}

tasks.withType<Detekt>().configureEach { jvmTarget = "22" }

tasks.named<Jar>("jvmJar") { into("META-INF") { from("LICENSE", "THIRD-PARTY.md") } }

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Tests say so when they skip a machine without a GPU.
    testLogging { showStandardStreams = true }
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

tasks.withType<PublishToMavenRepository>().configureEach {
    val libraries = sharedWgpu.values.map { it.get().asFile }
    doFirst { libraries.forEach { check(it.exists()) { "$it is missing: the JVM's jar must hold the library for every system" } } }
}

publishing {
    repositories {
        maven {
            name = "Isycat"
            url = uri("https://repo.isycat.com")
            credentials(HttpHeaderCredentials::class) {
                name = "Authorization"
                value = "Bearer " + System.getenv("ISYCAT_REPO_MASTER_TOKEN").orEmpty()
            }
            authentication { create<HttpHeaderAuthentication>("header") }
        }
    }
}
