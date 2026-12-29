# 自有 Demo 的安全标志测试

用于自有工程的调试变体，不用于修改第三方 APK。

## Android View Activity

在仅 Debug 的 Activity 或 debug source set 中设置：

```kotlin
if (BuildConfig.DEBUG) {
    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
}
```

正式构建应继续保留原标志。通过 `./gradlew :app:assembleDebug :app:assembleRelease` 后分别检查两个变体；测试可在 Debug 变体断言窗口标志被清除，在 Release 变体断言仍然存在。

## Compose 与屏幕翻译

- 用自己的测试 Activity 放入有 `contentDescription` 的 Text、TextField、滚动列表和中英文样本。
- 先通过 Accessibility/UI Automator 检查文本节点，再通过用户授权的系统捕获流程做图像验证。
- 记录系统版本、ColorOS 版本、翻译入口、应用包名、Debug/Release 变体和窗口安全标志。
- 如果厂商翻译只接收截图，报告其与 Debug Demo 的实际结果；不要通过 Hook 绕过其他应用的安全窗口。
