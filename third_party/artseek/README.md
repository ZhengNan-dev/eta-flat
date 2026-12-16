# artseek (vendored)

This directory vendors the Android runtime inspection engine from
[std-microblock/artseek](https://github.com/std-microblock/artseek) (MIT License,
see `LICENSE`), used by Eta Flat's optional `runtime_inspect` agent tool.

- `native/src`: upstream C++ sources.
- `sentinel`: Java calibration sentinel (compiled to `assets/sentinel.dex`).
- `build-android.sh`: reproducible Android arm64-v8a build using the NDK clang++;
  outputs `app/src/main/jniLibs/arm64-v8a/libartseek.so` (packaged as an
  executable native library, mirroring Eta's other bundled CLI binaries).
