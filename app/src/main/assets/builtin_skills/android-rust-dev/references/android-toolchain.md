# Android Rust 工具链

先以项目真实配置为准读取 `gradle.properties`、`app/build.gradle(.kts)`、`local.properties`、NDK 与 Rust 版本；不要把其它项目的 JDK、NDK、SDK 号照抄进来。

当前 Eta2 基线便于参考：`minSdk 34`、`compileSdk 37.2`、只打包 `arm64-v8a`、Version Catalog 固定 NDK `30.0.16248370`、Gradle Java toolchain 25。其它应用必须以自己的实际配置为准。

## 基础检查

```sh
rustc --version --verbose
cargo --version
rustup target list --installed
echo "$ANDROID_NDK_HOME"
```

Android ABI 与 Rust target 对应关系：

| Android ABI | Rust target |
|---|---|
| `arm64-v8a` | `aarch64-linux-android` |
| `armeabi-v7a` | `armv7-linux-androideabi` |
| `x86_64` | `x86_64-linux-android` |
| `x86` | `i686-linux-android` |

按应用 `abiFilters` 添加目标，不要为了“通用”多构建 APK 中不会用到的 ABI。若使用 `cargo-ndk`，先检查版本与 NDK 可发现性，再对需要的 ABI 和 `minSdk` 执行类似：

```sh
cargo ndk -t arm64-v8a --platform <minSdk> -o <jniLibs输出目录> build --release
```

命令从 Rust crate 目录运行；输出目录由当前 Gradle 项目决定。不要把临时、未签名或旧 ABI 的库误放进 `src/main/jniLibs`。

## Gradle 集成

- 用自定义 Gradle `Exec`/插件任务接入 Rust build，明确 Rust 源码、`Cargo.toml`、`Cargo.lock`、NDK 和 target 为输入；`.so` 目录为输出。
- 把 Rust 任务挂在 Android native library 合并/打包之前。任务不可每次构建无条件删除所有 `target/`；使用 Cargo 增量缓存。
- Debug 可只构建设备 ABI；Release 只构建产品实际分发的 ABI。确保 flavor/buildType 与 Kotlin 侧 `.so` 名称一致。
- CI 使用项目锁定的 Rust、NDK、JDK 版本，并缓存 Cargo registry 与 `target/`；缓存键包含 toolchain、ABI 和 `Cargo.lock`。
- 主机无法下载 rustup target、NDK 或 crates 时先判断网络/镜像与缓存状态，不在 build 脚本里静默改仓库配置。

## 参考来源与取舍

- `saizul/rust-dev-skills` 的可复查 Cargo workspace/CI 规则和离线检查脚本设计。
- `full-stack-skills/rust-skills` 的 `rust-uniffi-building` 及逐层加载参考方式。
- `huiali/rust-skills` 的按编译错误类型路由思路。
- `RustBot` 的 Miri/sanitizer/依赖审计门禁只在本地工具链支持时采用。

这些仓库提供的是工作流参考；本 Skill 不随 APK 安装 Cargo、NDK、额外 Rust 二进制或第三方 Skill 包。
