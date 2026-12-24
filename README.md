# ditto3D-renderer

The 3D renderer of ditto3D as a Kotlin Multiplatform library, for Windows, Linux and macOS (Kotlin/Native) and for the
browser (Kotlin/Wasm).

It draws with WebGPU everywhere: through [wgpu](https://github.com/gfx-rs/wgpu-native) on Vulkan and Metal, linked into
the program, and through the browser's own WebGPU. Every platform runs the same shaders, in `src/commonMain/wgsl`.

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

Meshes and textures are read straight from the app's memory. After a change, an app names the vertices, indices or texels
that changed, and only those are sent to the GPU.

## Build

You need git, a JDK and [Rust](https://rustup.rs) with the toolchain named in `gradle/libs.versions.toml`. The build
fetches wgpu-native's source and compiles it once per target.

    rustup toolchain install 1.99.1 --profile minimal --component llvm-tools
    rustup target add --toolchain 1.99.1 x86_64-unknown-linux-gnu x86_64-pc-windows-gnu aarch64-apple-darwin
    ./gradlew assemble

## Licence

AGPL-3.0, see [LICENSE](LICENSE). Third-party code: [THIRD-PARTY.md](THIRD-PARTY.md).
