# Eta2

Eta2 是 [Mangi-11/Eta](https://github.com/Mangi-11/Eta) 的增强分支，包名为 `io.github.mangi.eta2`，可与原版 Eta 同时安装。

## 主要改动

- **中转站兼容**：服务商设置中新增「Codex 兼容模式」，自动添加 `originator: codex_cli_rs` 请求头，并把 OpenAI 兼容接口切换到 Responses API。适用于只允许 Codex 客户端的中转站（例如 `api.keyruo.com`）。
- **剪贴板配置导入/导出**：数据备份页新增「复制服务商配置」和「粘贴导入服务商配置」，配置以 `ETA2CFG1.` 开头的字符串传输，包含服务商、模型与 API Key。
- **原版 Eta 数据同步（Root）**：首次启动检测到 Root 时自动读取原版 Eta 的数据库并导入服务商/模型；没有 Root 时直接使用 Eta2 自己的配置。也可以在数据备份页手动触发「从原版 Eta 同步（Root）」。
- **按对话轮数自动压缩**：全局可配置任意轮数（默认 100，0 表示关闭），也可以在服务商设置中单独配置（优先于全局）；按 token 使用量压缩仍然保留，两者取先触发者。
- **原版 Eta 对话同步**：有 Root 时可从原版 Eta 导入对话列表、消息和上下文快照，同步后自动刷新界面。
- **对话 ID 续聊**：历史对话长按菜单可「复制对话 ID」；在任意对话输入 `@<对话ID>` 可直接打开该对话，`@<对话ID> 你的消息` 会留在当前对话，由 `conversation_history` 工具按分页读取被引用对话，避免整段历史占用上下文。
- **长按继续新一轮**：输入框为空且不在生成时，长按发送按钮会重新发送上一条用户消息，开启新一轮对话。

## 构建

调试包：

```bash
./gradlew :app:assembleDebug
```

Release 包（需要配置签名环境变量）：

```bash
./gradlew :app:assembleRelease
```

输出：`app/build/outputs/apk/release/Eta2-v<version>.apk`

## 同步上游更新

当前基线：Eta `4.0.1`，上游提交 `437ffbd0c34a101f1dcfbee8e5e05de16d46d9d6`（见 `UPSTREAM_BASE`）。

```bash
./scripts/sync-upstream.sh
```

脚本会拉取 `Mangi-11/Eta` 的 `main`，先列出上游新增提交，再合并到当前分支。合并成功后会自动更新 `UPSTREAM_BASE`，记录本次同步到的上游版本。

- Eta2 自己新增和修改的内容位于独立提交中，合并后会保留。
- 只有上游改到同一处代码时才会冲突；解决冲突后执行 `git add -A && git commit` 即可。
- 已启用 `rerere`，重复出现的同类冲突会复用之前的解决方案。
- 给其他用户说明时，让对方先看 `UPSTREAM_BASE` 确认当前基线，再从该版本开始同步；`CHANGELOG_ETA2.md` 记录了 Eta2 的全部新增功能，方便判断更新内容。

## 说明

- Codex 兼容模式属于客户端标识兼容处理，请遵守中转站的服务条款，存在被封禁的风险。
- Root 同步只读取原版 Eta 的 `databases/eta.db`，不会修改原版数据。
