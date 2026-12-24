# ditto3D-renderer

The 3D renderer of ditto3D as a Kotlin Multiplatform library, for Windows, Linux and macOS (Kotlin/Native) and for the
browser (Kotlin/Wasm).

It draws with WebGPU everywhere: through [wgpu](https://github.com/gfx-rs/wgpu-native) on Vulkan and Metal, linked into
the program, and through the browser's own WebGPU. Every platform runs the same shaders, in `src/commonMain/wgsl`.

The library knows nothing about scenes, documents or user interfaces. An app hands it vertices, indices, textures and a
camera.

**State:** being moved out of ditto3D. The build and the shaders are here; the renderer itself follows.

## Build

You need git, a JDK and [Rust](https://rustup.rs) with the toolchain named in `gradle/libs.versions.toml`. The build
fetches wgpu-native's source and compiles it once per target.

    rustup toolchain install 1.99.1 --profile minimal --component llvm-tools
    rustup target add --toolchain 1.99.1 x86_64-unknown-linux-gnu x86_64-pc-windows-gnu aarch64-apple-darwin
    ./gradlew assemble

## Licence

AGPL-3.0, see [LICENSE](LICENSE). Third-party code: [THIRD-PARTY.md](THIRD-PARTY.md).
