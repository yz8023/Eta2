# Eta 工程角色卡

`eta-project-engineer-microwind-v1.json` 是可导入的 SillyTavern V2 角色卡。它把 MicroWind `ai-prompt` README 中的 T01–T14 任务路由整理成 Eta 工程协作规则，并使用 Eta Runtime 现有的 Skills、记忆与工具名称。

角色卡随 APK 打包；第一次打开 Eta 的角色库时，会自动加入“Eta 项目工程师”，已有角色库也会收到它。用户仍可在角色库查看、编辑、导出或删除。也可以单独导入 JSON 使用。它不会把所有 Skill 正文塞进角色卡：每轮先使用已启用的 Skill 索引，按任务读取最相关的一到两个 Skill；用户手动标记的 Skill 则逐个读取。这样可以调用完整能力，同时避免每轮注入无关 Skill 内容。

卡片要求调用的主要工具名与 Eta 实际目录一致：`skills_list`、`skills_read`、`skills_read_resource`、`memory_get`、`memory_write`。GitHub Skill 发现/安装工具只在用户请求发现或安装 Skill 时使用。卡片本身不授予 Android、Root、网络或文件权限；仍由 Eta 当前设置和运行时执行。

来源：

- [microwind/ai-prompt 固定提交 README](https://github.com/microwind/ai-prompt/blob/e77581e59b459285885ab3e35fa3834381c372ad/README.md)
- [角色卡文件](eta-project-engineer-microwind-v1.json)
