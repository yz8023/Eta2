# Melon Code Linux 环境复用审查（2026-12-31）

## 已核实来源

用户提供的 Melon Code 1.1.3 APK 静态资源指向 Debian rootfs：
`/data/adb/MelonCode/linux/debian/rootfs`，包名为 `com.acaicode.app`，运行方式为 Root CHROOT。静态 APK 只能证明路径与启动模式，不能证明某台设备的 rootfs 当前包含哪些已安装软件包。

Eta2 原先扫描 Eta / dsh-Go / AiCode 等常见目录，没有包含 Melon 的 `/data/adb` 路径。因此“未发现环境”来自扫描路径缺失，而不是 Debian rootfs 不能识别。

## 处理方式

- Root 扫描现在包含 Melon Debian rootfs，并按 Debian/CHROOT 识别。
- 选择“直接使用”时，Eta 在自己的 Linux 槽位建立带 sidecar 的符号链接；不复制 Melon rootfs。Eta 原有 rootfs 会留在可恢复槽位。
- 直接复用只开放给 Root CHROOT。PRoot 环境仍按大小提示执行复制导入，因为 PRoot 的挂载/用户命名空间不能由这个 symlink 模式复用。
- 直接环境的工具安装会写回来源 rootfs。UI 明确提示包变更与 Melon 共享。退出直连可回到 Eta 自有环境。
- App 进程在 Rootfs 所有者权限下不能可靠读取每个外部文件标记；对 Eta 安装的扩展工具使用本地 revision 状态，避免把权限不可读误判为未安装。

## Eta 可用工具与 Melon 直连的区别

直接使用 Melon 时，Eta 运行的是 Melon 当前 rootfs 中实际存在的程序；Eta 不需要猜测它安装了哪一份工具。Eta 自己的可选工具档案提供如下补齐项：

| 档案 | Debian 工具 | 用途 |
| --- | --- | --- |
| Python | UV 与 UV Python 管理 | Python 项目和脚本 |
| Node | Node.js 24 与 npm/npx | JS/TS、REA 等 CLI 工具 |
| SSH | OpenSSH client/server | SSH、SCP、密钥工具 |
| Git | Git、Git LFS | 代码仓库和大文件 |
| Compiler | build-essential、CMake、Go、Rust/Cargo、SQLite 与常见开发库 | 本机编译与 FFI |
| Media | FFmpeg、ImageMagick | 音视频和图片处理 |
| CLI | curl、wget、jq、ripgrep、fd、zip/tar、tmux、htop、编辑器、rsync、nmap | 常用命令行操作 |
| APK / Android Build / NDK | JADX、Apktool、Android CLI、Build Tools、ARM64 NDK | APK 分析、Android 构建与 JNI |

这些档案按需安装；未选择时不会下载。直接链接之后安装 apt 包会更改 Melon rootfs，因此系统包档案没有伪装成只读共享。

## 限制与验证边界

- 尚未对用户设备上的 Melon rootfs 执行软件包清单扫描，因此本文不声称 Melon 当前预装了表内全部工具，也不声明 Eta 的可选档案覆盖 Melon 的完整工具菜单。
- Root 授权、CHROOT 支持、源目录读写权限和 rootfs 完整性必须在设备上实际具备。缺失时直接切换返回明确失败，不静默切到主屏或创建另一份副本。
- Shell 可执行文件是否能在当前 ARM ABI 上启动，仍取决于 ELF 架构、动态库与 rootfs 状态；“程序在目录中”不等于“能成功运行”。
