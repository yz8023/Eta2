---
name: android-rust-dev
display-name: 安卓 Rust 与 JNI/UniFFI 开发
description: 在 Android 项目中新增或维护 Rust 原生库，处理 Cargo、NDK、cargo-ndk、JNI、UniFFI、Gradle 构建、ABI 打包、崩溃和跨语言测试时自动使用。纯 Kotlin/Java 功能不需要 Rust 时不要引入 Rust。
---

# 安卓 Rust 与 JNI/UniFFI 开发

先判断 Rust 是否能解决明确的性能、代码复用或原生依赖问题。不要为了“流行”把普通 Kotlin 业务层整体改写成 Rust。

## 最短工作流

1. 检查 `Cargo.toml`/`Cargo.lock`、Gradle、JDK、Android SDK/NDK 版本、`minSdk`、现有 ABI、Rust toolchain 与当前交叉编译能力。遵从项目已有版本，不擅自升级构建链。
2. 先划窄 API：纯 Rust 核心保持 Rust 私有类型；Android 特定少量入口优先选 JNI；需要稳定数据类型或多端复用时评估 UniFFI。不要同时叠加 JNI、UniFFI 和手写 C ABI。
3. 用 `cdylib` 生成 Android `.so`，把 Cargo 构建接入 Gradle 输入/输出任务，确保增量缓存、Debug ABI 和 Release ABI 与应用配置一致。
4. 先跑 Rust 主机单测和静态门禁，再生成/编译 Kotlin 绑定、构建 APK，最后单独验证真机 ABI、加载、调用、异常路径和生命周期。

## FFI 要点

- Rust panic 不得跨越 JNI/C ABI 边界；转换为明确错误，或在最小边界 `catch_unwind`。
- JNI 局部引用不能跨线程保存；跨调用保存对象时使用 GlobalRef 并释放。长耗时工作放后台线程/协程，不能阻塞 UI。
- `unsafe` 必须贴近实际操作，提供准确 `SAFETY` 注释和安全封装；明确指针有效期、别名、长度、所有权和释放责任。
- UniFFI 生成代码、Rust 库、Kotlin API 和 `.so` 必须来自同一锁定版本；生成绑定不能代替宿主端集成测试。
- 不要在 Kotlin 与 Rust 两侧重复维护同一份业务逻辑或自行约定不稳定的 ABI。

## 按需参考

- [`references/android-toolchain.md`](references/android-toolchain.md)：Rust target、cargo-ndk、Gradle 与 CI。
- [`references/jni-uniffi.md`](references/jni-uniffi.md)：Android FFI 方案选择和边界约束。
- [`references/android-native-validation.md`](references/android-native-validation.md)：ABI、加载和 APK/`.so` 检查。

## 默认质量门

```sh
cargo fmt --all --check
cargo check --workspace --all-targets
cargo test --workspace
cargo clippy --workspace --all-targets -- -D warnings
```

仅在项目实际启用了对应工具时再运行 Miri、sanitizer、cargo-audit/cargo-deny 或覆盖率检查。构建成功不代表 Android 已加载或 JNI 调用正确；分别报告 Rust 测试、跨编译、APK 包含 `.so` 和真机运行结果。
