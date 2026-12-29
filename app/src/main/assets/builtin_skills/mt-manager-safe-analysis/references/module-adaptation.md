# Xposed / DexKit 教程迁移到 Eta2

用户上传的论坛帖子提供了 UI 查找、Hook 生命周期和特征匹配的学习线索，但其中示例依赖旧 Xposed API 82、DexKit 1.x，并包含对付费功能的修改。不要复制这些旧配置或目标行为。

Eta2 新模块必须按当前 `xposed-module-builder` 执行：

- libxposed API `102.0.0`，现代模块元数据与独立 applicationId。
- DexKit `2.3.1` 默认用于跨版本定位；组合类/方法/字段特征，校验完整签名，只接受唯一命中。
- 缓存按目标 DEX 内容失效；无命中或多命中时保留原界面，并报告未验证。
- `scope.list` 仅列出用户选定的自有/授权测试包，Release 变体与设备 ABI 单独校验。
- 在自有 Demo 上验证 Hook 回调、生命周期、类加载器和可见结果；构建通过不等于运行通过。

可迁移的通用教训是“先通过资源与层级定位，再看调用链；跨版本选择稳定特征而不是混淆名称；失败时不做宽泛匹配”。“通杀”属于未经证明的营销结论，不能写入测试报告。

### 参考来源

- 用户上传《【模块开发】Xposed 快速入门》：https://bbs.binmt.cc/thread-148480-1-1.html
- Eta2 规范：`xposed-module-builder/SKILL.md`
