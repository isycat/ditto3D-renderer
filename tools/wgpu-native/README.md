# wgpu-native, as this library builds it

`wgpuSource` in the root build fetches wgpu-native at the release in `gradle/libs.versions.toml` and applies what is here.

- `bindings.rs`: the Rust bindings to `wgpu.h`, made ahead, so that no building machine needs libclang or a macOS SDK.
  They fit every 64-bit target but MSVC's, and their layout tests check them as they compile.
- `bindings-made-ahead.patch`: makes the build script copy those bindings, and builds only the static library.
- `errors-are-told.patch`: handing work to the GPU, waiting for it and reading a buffer tell the error callbacks what went
  wrong, a lost device included. wgpu-native ends the whole program there, and an app would lose unsaved work.
- `panics-are-told.patch`: the log callback hears of every panic before the program ends, so that it can write a report.

After changing the release, make the bindings again: in an unpatched checkout on Linux with libclang, run
`cargo check --release --lib` and copy `target/release/build/wgpu-native-*/out/bindings.rs` here.
