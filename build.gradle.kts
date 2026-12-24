import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.getSupportedKotlinVersion
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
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

val wgpuSource by tasks.registering {
    description = "Fetches wgpu-native at the pinned release and applies tools/wgpu-native to it."
    val release = libs.versions.wgpu.native.get()
    val source = wgpuDir.map { it.dir("source") }
    val patch = wgpuTools.file("bindings-made-ahead.patch").asFile
    val bindings = wgpuTools.file("bindings.rs").asFile
    val commands = objects.newInstance<Commands>().exec
    inputs.property("release", release)
    inputs.files(patch, bindings)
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
            commandLine("git", "apply", "--ignore-whitespace", patch.path)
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

    @get:OutputFile
    abstract val library: RegularFileProperty

    @get:javax.inject.Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        run(
            "cargo", "build", "--release", "--quiet", "--lib", "--no-default-features",
            "--features", features.get(), "--target", rustTarget.get(),
        )
        val built = cargoTarget.get().file("${rustTarget.get()}/release/libwgpu_native.a").asFile
        built.copyTo(library.get().asFile, overwrite = true)
        keepRustToItself()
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

/** What each native target draws with, and the Rust target its library is built for. */
class NativeGpu(val rustTarget: String, val features: String)

fun nativeGpu(target: KonanTarget): NativeGpu = when (target) {
    KonanTarget.MINGW_X64 -> NativeGpu("x86_64-pc-windows-gnu", "wgsl,vulkan")
    KonanTarget.LINUX_X64 -> NativeGpu("x86_64-unknown-linux-gnu", "wgsl,vulkan")
    KonanTarget.MACOS_ARM64 -> NativeGpu("aarch64-apple-darwin", "wgsl,metal")
    else -> error("No WebGPU library for $target")
}

kotlin {
    explicitApi()
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    jvmToolchain(libs.versions.jdk.get().toInt())
    linuxX64()
    mingwX64()
    macosArm64()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { d8() }

    targets.withType<KotlinNativeTarget>().configureEach {
        val gpu = nativeGpu(konanTarget)
        val name = name.replaceFirstChar(Char::uppercase)
        val library = wgpuDir.map { it.file("lib/${gpu.rustTarget}/libwgpu_native.a") }
        val build = tasks.register<BuildWgpu>("buildWgpu$name") {
            group = "build"
            description = "Builds wgpu-native as a static library for ${gpu.rustTarget} with cargo."
            dependsOn(wgpuSource)
            release = libs.versions.wgpu.native
            toolchain = libs.versions.rust
            rustTarget = gpu.rustTarget
            features = gpu.features
            changes.from(wgpuTools.file("bindings-made-ahead.patch"), wgpuTools.file("bindings.rs"))
            source = wgpuDir.map { it.dir("source") }
            cargoTarget = wgpuDir.map { it.dir("target") }
            this.library = library
            // CI puts libraries it has already built in place.
            val prebuilt = providers.gradleProperty("wgpuPrebuilt").isPresent
            onlyIf("wgpuPrebuilt is not set") { !prebuilt }
        }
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

    sourceSets {
        commonMain { kotlin.srcDir(shaderSources) }
        commonTest.dependencies { implementation(kotlin("test")) }
        named { !it.startsWith("common") && !it.startsWith("wasm") && !it.startsWith("web") }.configureEach {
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
    source.setFrom(listOf("commonMain", "commonTest", "nativeMain", "nativeTest", "wasmJsMain").map { "src/$it/kotlin" })
}

configurations.matching { it.name == "detekt" }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin") useVersion(getSupportedKotlinVersion())
    }
}

tasks.withType<Detekt>().configureEach { jvmTarget = "22" }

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
