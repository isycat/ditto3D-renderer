# ditto3D-renderer

The 3D renderer of ditto3D as a Kotlin Multiplatform library, for Windows, Linux and macOS (Kotlin/Native and the
JVM) and for the browser (Kotlin/Wasm).

It draws with WebGPU everywhere: through [wgpu](https://github.com/gfx-rs/wgpu-native) on Vulkan and Metal, linked into
a native program or loaded from the JVM's jar, and through the browser's own WebGPU. Every platform runs the same shaders,
in `src/commonMain/wgsl`.

The library knows nothing about scenes, documents or user interfaces. An app hands it vertices, indices, textures and a
camera.

## Use

```kotlin
val renderer = Renderer.open { message -> log(message) } ?: error("No Vulkan or Metal")
renderer.setMesh(1, MeshData(vertices, vertexCount, indices, indexCount))
FrameReader(renderer).render(frame, listOf(MeshDraw(mesh = 1)), Overlays(), pixels)
```

In a browser, `Renderer.open()` suspends, and `CanvasRenderer` shows the frames in a canvas instead of handing over
their pixels.

On the JVM the library needs Java 22 or newer, on 64-bit Windows and Linux (x86) or on a Mac with Apple's chips. Start the
program with `--enable-native-access=ALL-UNNAMED`, or Java warns about it. Meshes and textures are given as `MemorySegment`s
outside the Java heap, and a picture can go straight into an array:

```kotlin
renderer.setTexture(1, width, height, MemoryView(texels), colour = true)
reader.render(frame, draws, Overlays(), PixelTarget(MemorySegment.ofArray(pixels)))
```

The WebGPU library is unpacked from the jar when the first renderer opens. Linux and macOS delete the file right after
loading it. Windows cannot, so there one file of 7 MB stays in `.ditto3d-renderer` in the user's home directory. Later
starts use it again, and a new version replaces it. An app can choose otherwise with a system property:

- `ditto3d.renderer.directory`: the directory to unpack the library into.
- `ditto3d.renderer.library`: the path of a library that the app ships, so that nothing is unpacked. The jar holds it in
  `com/isycat/ditto3d/renderer/wgpu`, as `windows-x64/wgpu_native.dll`, `linux-x64/libwgpu_native.so` and
  `macos-arm64/libwgpu_native.dylib`.

Meshes and textures are read straight from the app's memory. After a change, an app names the vertices, indices or texels
that changed, and only those are sent to the GPU.

A surface lets light through where the alpha of its base colour texture, or the opacity of its draw, is below 1. The four nearest
of them at each pixel lie in the right order however they are drawn, and those behind them show without one. A frame without
such surfaces takes no extra passes. With them, a frame draws their meshes about ten times.

## Build

You need git, a JDK and [Rust](https://rustup.rs) with the toolchain named in `gradle/libs.versions.toml`. The build
fetches wgpu-native's source and compiles it once per target. The jar it makes holds the WebGPU library for the building
computer's own system only. The published one, which CI puts together, holds all three.

    rustup toolchain install 1.99.1 --profile minimal --component llvm-tools
    rustup target add --toolchain 1.99.1 x86_64-unknown-linux-gnu x86_64-pc-windows-gnu aarch64-apple-darwin
    ./gradlew assemble

## Licence

AGPL-3.0, see [LICENSE](LICENSE). Third-party code: [THIRD-PARTY.md](THIRD-PARTY.md).
