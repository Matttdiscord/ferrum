<p align="center">
  <img src="src/main/resources/assets/ferrum/icon.png" alt="Ferrum logo" width="128">
</p>

# Ferrum

Ferrum is a client-side Fabric mod for Minecraft 1.21.11 that moves some of
Sodium's CPU-heavy work to a native Rust library. It is designed as a companion
to Sodium, not a replacement renderer.

Current version: `0.0.1-beta`.

## What it does

When Sodium 0.8.15 is installed, Ferrum automatically enables three kernels:

- **Biome color**: Voronoi biome lookup, palette lookup and box blur for
  Sodium's color slices.
- **Translucent sorting**: Sodium's radix distance sort for sections with more
  than 80 translucent quads. The bridge caches the packed section centroids and
  writes the index pattern in bulk.
- **Smooth lighting / AO**: Sodium's aligned full-face lighting and ambient
  occlusion path.

Every kernel has a Java fallback. If the native library is missing, a call
fails, or Sodium has a different version, Ferrum stays out of the way and
Sodium runs its normal Java code.

There is also an opt-in cubic block path. When enabled, it asks
the native library for a face mask of full opaque cubes and skips buried faces.
It only applies to vanilla's section builder / Fabric Indigo, so it stays idle
while Sodium is installed. It is off by default.

## Requirements

- Minecraft `1.21.11`
- Fabric Loader `0.19.0` or newer
- Fabric API
- Java 21 or newer
- Sodium `0.8.15` for Minecraft `1.21.11` for the companion kernels (optional)
- Windows, macOS or Linux on x86_64 or aarch64

Sodium versions other than `0.8.15` are detected and rejected at runtime;
Ferrum's Sodium mixins are not applied in that case.

## In-game menu

Press **F** (rebindable under Controls → Miscellaneous) to open the Ferrum
menu. It shows the native library state, Sodium compatibility, kernel states,
counters, and cubic status. The buttons toggle verification mode, toggle the
cubic path, reset statistics, and close the screen.

## Commands

- `/ferrum` or `/ferrum status`: native library, platform and Sodium state.
- `/ferrum sodium`: detailed counters for color, sort and light kernels.
- `/ferrum sodium verify on|off`: run Sodium's Java path and the native path
  together and compare results. This is diagnostic only and slower.
- `/ferrum sodium reset`: reset Sodium companion counters.
- `/ferrum cubic`: cubic path status and counters.
- `/ferrum cubic on|off`: enable or disable the cubic path.
- `/ferrum cubic reset`: reset cubic counters.

## Building

Gradle needs JDK 25 (required by Loom 1.20.2), while the compiled mod targets
Java 21. Point `JAVA_HOME` at a JDK 25 installation, or pass
`-Dorg.gradle.java.home=/path/to/jdk-25`:

```bash
# Linux / macOS
export JAVA_HOME=/path/to/jdk-25
./gradlew clean test build --no-daemon --console=plain
```

```powershell
# Windows PowerShell
$env:JAVA_HOME = "C:\path\to\jdk-25"
.\gradlew.bat clean test build --no-daemon --console=plain
```

The build also needs a stable Rust toolchain with `cargo` on `PATH`. The
runtime jar is written to `build/libs/ferrum-0.0.1-beta.jar`.

By default the jar contains only the native library for the host platform.
To build for another target, pass `-PferrumPlatform=<platform>`:

`linux-x86_64`, `linux-aarch64`, `windows-x86_64`, `macos-x86_64`,
`macos-aarch64`.

Cross-compiling needs the Rust target and linker for that platform. On Windows
the DLL links the MSVC runtime statically. The GitHub Actions workflow builds
all five targets.

Pass `-PferrumNoSodium` to run the development client without Sodium, which is
useful for testing the cubic path.

## Testing

```bash
cargo test --manifest-path native/Cargo.toml
./gradlew test --no-daemon --console=plain
```

The JUnit tests run against the real Sodium 0.8.15 classes and the compiled
native library. They cover kernel parity with Sodium's Java code, JNI error
handling, version gating, fallbacks, commands, mixin metadata, the cubic face
mask and the menu status lines.

## Platform status

Linux x86_64 has been tested in a real Minecraft client with Sodium 0.8.15.
The Windows and macOS builds are configured and covered by the platform
mapping tests and CI matrix, but have not been run in a real client here.

## Notes and limitations

- The translucent sort only runs for sections with more than 80 quads. On
  vanilla terrain with Sodium's default settings, large dynamic translucent
  sorts are uncommon.
- Verification mode runs both implementations and compares them, so it is
  slower than normal play. It is meant for checking parity, not for gameplay.
- The cubic path handles full opaque cubes without custom `isSideInvisible`
  overrides. Blocks such as leaves, fluids, panes and translucent blocks stay
  on the vanilla path.
- Performance depends on the scene and hardware. Ferrum does not promise a
  fixed FPS gain.
- The `F` key is the default menu key. If it conflicts with another mod, change
  it in the controls screen.

## License

MIT. See [LICENSE](LICENSE).
