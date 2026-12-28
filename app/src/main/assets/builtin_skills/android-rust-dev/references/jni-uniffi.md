# JNI、C ABI 与 UniFFI 选择

## 方案选择

| 需求 | 优先评估 | 注意事项 |
|---|---|---|
| 少量 Android 专属入口、调用面小 | JNI | 对线程附着、局部/全局引用、异常和所有权做清晰封装 |
| 有稳定的结构化 API、未来还要给 Swift/其它语言使用 | Mozilla UniFFI | 先核实锁定版本对目标语言和异步模式的支持，生成绑定并编译真实 Kotlin 消费端 |
| 接入已有 C ABI 或极底层库 | 手写 C ABI | 仅在必要边界使用；固定 ABI、结构体布局、指针长度和释放函数，Rust 侧提供安全包装 |

只选一种作为主要边界。避免相同 API 同时暴露 JNI 与 UniFFI，或在多个语言层重复实现业务规则。

## JNI 边界

- 检查 `JNIEnv` 属于当前线程；跨线程执行时通过 `JavaVM` attach/detach。
- JNI 参数的 nullability、UTF-16/UTF-8 转码、数组长度、异常和 Java 生命周期要逐项定义。
- Java/Kotlin 对象跨调用保存时使用全局引用，并在不再需要时释放；不能保留局部引用。
- 不允许 Rust panic 或 C++ 异常越过 JNI/C ABI；转为稳定错误结果或 Java 异常。
- Java/Kotlin 传入的指针或 buffer 不能默认长期有效；若借用，只在本次 JNI 调用中使用。
- Kotlin 的 `external` 函数签名、Rust JNI 导出符号、包/类名必须同步；检查 R8/混淆下的加载策略。

## UniFFI 边界

- 先用项目锁定的 UniFFI 版本选择 procedural macros 或 UDL；不要仅为例子升级依赖。
- 对外用 `Record`、`Enum`、明确错误类型和小型 API；Rust 私有复杂类型在边界转换。
- 异步 API 明确取消语义、线程/调度策略和对象生命周期，并用 Kotlin coroutine 集成验证。
- 绑定生成、Rust `.so` 构建、Kotlin 编译和 APK 打包是独立门禁；只成功运行 `uniffi-bindgen` 不算 Android 集成完成。
- 当前 UniFFI 支持矩阵以锁定版本的官方指南为准；对不支持的 callback/async/custom type 不凭历史示例推断。

## 共同约束

- `unsafe` block 尽量小；紧邻 `// SAFETY:` 说明可验证的不变量、所有权、有效期、对齐和线程约束。
- Rust 错误向 Kotlin 映射成稳定、可处理的类型；不要把所有失败压成 `null` 或 panic。
- 共享 buffer 限定最大字节数；不要让 UI 线程等待重压缩、解码、文件 I/O 或长时间 native 调用。
