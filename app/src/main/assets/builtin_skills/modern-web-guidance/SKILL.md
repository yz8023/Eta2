---
name: modern-web-guidance
display-name: 现代 Web 平台指南
description: 现代 Web UI、HTML/CSS、浏览器端 JavaScript、H5/WebView 交互的辅助指南。涉及表单、对话框、布局、动画、可访问性、隐私、安全、性能、Passkey 或 Web 平台新 API 时自动使用；不用于原生 Jetpack Compose、后端 API、数据库、CI 或纯构建配置。
---

# 现代 Web 平台指南

Web 界面改动开始前，先识别具体的用户界面能力和浏览器支持，再按需查找一份相关指南。不要把整套 Web 参考资料注入上下文，也不要为了使用新 API 添加不必要的依赖。

## 工作流

1. 将需求收敛成一个界面/平台模式，例如「键盘可用的评分输入」「轻触关闭对话框」「响应式表格」。
2. 如果 `modern-web-guidance` CLI 已安装，使用 2–5 个英文词搜索该模式；选中相关结果后只读取对应指南。需要联网且本机没有 CLI 时，优先用已可用的官方文档工具；不要为普通修复自动安装大型依赖。
3. 根据项目实际框架改写建议，检查支持范围、键盘/读屏、降级路径、隐私和性能；不把指南里的示例直接当作本项目代码。
4. 仅在用户要求宽泛旧代码扫描时运行 `legacy-scan`。核对每个发现并排除安全的兼容回退；不能为了清空扫描结果改动有效代码。

## 按需参考

- [Modern Web Guidance v1.0.5 审阅与使用方式](references/modern-web-guidance-v1.0.5.md)

这个 Skill 面向浏览器渲染的 UI、H5 和 WebView 前端。若工作是原生 Android Compose 界面，改用「安卓应用开发」等原生 Android Skill。
