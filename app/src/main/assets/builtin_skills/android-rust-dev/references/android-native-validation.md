# Android 原生库验证清单

按证据层级报告，不能把一个 host-side `cargo test` 说成 Android 真机集成通过。

## 1. Rust 源码与 host 测试

```sh
cargo fmt --all --check
cargo check --workspace --all-targets
cargo test --workspace
cargo clippy --workspace --all-targets -- -D warnings
```

对涉及 `unsafe` 的纯 Rust 逻辑，在 host target 可用时运行 Miri；sanitizer、Valgrind 和模糊测试需单独报告是否安装、是否实际运行。

## 2. 交叉编译与 APK 内容

- 记录构建的 Android ABI、API/minSdk、Rust target、NDK 与 Cargo lockfile。
- 检查 `app/build/intermediates` 或 APK/AAB 中预期的 `lib/<abi>/lib*.so`；文件名与 `System.loadLibrary()` 对上。
- 用 NDK `llvm-readelf -h/-d/-l` 检查 ELF 架构、`DT_NEEDED`、未解析依赖和 LOAD segment 对齐；用 `llvm-size` 看体积。
- 如果应用目标包含支持 16 KB 页面的 Android 设备，按当前 NDK/Play 要求核查 native segment 对齐；不能仅根据 Rust release 构建成功就声称通过。
- 确认没有意外把 host `.so`、debug symbols、多个未使用 ABI、临时 `.a` 或 Cargo cache 打进 APK。

## 3. Kotlin/Android 真实运行

至少验证：

1. APK 在目标 ABI 上安装、启动并能加载 native library。
2. 每个导出入口做一次正常调用、空/边界输入、错误返回和重复调用。
3. 异步/回调 API 验证取消、线程切换、生命周期结束后的迟到回调和资源释放。
4. Native crash/ANR 日志与 Kotlin 异常路径分开记录；无法上设备时标记“未真机验证”。

## 4. CI 与依赖

- 固定 JDK、Android NDK、Rust toolchain、targets 和 `Cargo.lock`；CI 使用缓存但不跳过 lockfile 校验。
- Release 构建检查 native ABI 与签名；改了 C/Rust 代码后必须重新构建 APK，而不是复用旧 `.so`。
- 可用时运行 `cargo audit` / `cargo deny`；网络、registry 不可达时标记为未验证，不把跳过当作通过。
