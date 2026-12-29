---
name: android-dev
display-name: 安卓应用开发
description: 检查当前设备/容器的 JDK、Gradle、Android SDK、CPU 架构与 AAPT2 能力；优先用项目现有 Wrapper 构建安卓源码，工具确实可用时再使用 javadev/apkmod 模板。
---

## Eta2 中文说明

- **用途**：在手机内置 Linux 容器里写代码、跑脚本、构建安卓 APK。涵盖 Java 开发模板、常用语言（Python/JS/C/Shell）速查、以及用 javadev 一条命令「编译→dex→打包→对齐→签名」出可安装 APK 的完整流程。
- **用法**：在「Skills」页面启用后，点击对话输入框的「Skills」选择本技能，或直接描述需要完成的任务。
- **复核**：2026-12-14 按 Eta2 环境复核；命令、版本与下载链接请以容器内实际环境为准。


# Android 开发与构建

执行构建前先确认当前 shell、工作区和目标项目。不要假定当前是 Alpine、PRoot、ARM64，
也不要假定工具位于 `/opt/dt`；不同 Eta2/Linux 会话的 JDK、SDK、AAPT2 和可执行架构可能不同。

## 0. 先确认项目和环境

```bash
pwd
uname -a
command -v java gradle javadev apkmod aapt2
java -version
```

对已有 Gradle 工程，先检查 `settings.gradle*`、`gradle/wrapper/gradle-wrapper.properties`、
AGP 版本与 Java toolchain，再运行 `./gradlew --version`。核对 `ANDROID_HOME`/`ANDROID_SDK_ROOT`、
platform、build-tools，以及 AAPT2 的 CPU 架构是否能在当前宿主执行。不要用虚构路径、
临时 `local.properties` 或不匹配的二进制包装器掩盖缺失项。

若 `javadev` 或 `apkmod` 命令存在，再运行各自的 `info`/`which` 子命令并按需初始化；
命令不存在时不要照抄其目录或安装流程。已有 Wrapper 的项目优先执行项目任务，不要另装一套
Gradle 来覆盖项目要求。
```

## 1. 选择匹配的构建流程

- 标准 Android Gradle 工程：使用 `./gradlew`，先跑对应的最小编译/测试，再完整构建。
- 只有在工程明确使用 Eta2 的 `javadev` 模板且该命令实际存在时，才使用下面的 Java 示例。
- 异步构建必须等到原任务结束并检查退出码与日志；只收到“已启动”不等于构建完成。
- 构建失败时先归类源码、JDK/AGP、SDK 平台、AAPT2 架构/daemon、下载或签名问题，再修正对应项；
  不连续盲目下载工具链或反复重试同一失败命令。

## 2. Java 开发：写工程 → 出 APK

### 1.1 生成一个最小可编译工程

```bash
javadev new com.demo.hello Hello
# 生成：
#   hello/AndroidManifest.xml   （package=com.demo.hello）
#   hello/src/com/demo/hello/MainActivity.java
#   hello/build.sh
```

### 1.2 工程结构（javadev 认这一套，不依赖 Gradle）

```
<工程目录>/
  AndroidManifest.xml      # 文本清单，package 就是包名
  src/**/*.java            # Java 源码，目录层级随意
  res/                     # 可选：layout / drawable / values 等
  libs/*.jar               # 可选：第三方依赖 jar
```

### 1.3 构建（一条命令）

```bash
cd hello && javadev build .            # 产物在 build/out/，已签名可直接安装
javadev build hello -o /sdcard/Download/hello.apk
javadev push hello/build/out/xxx.apk   # 复制到 /sdcard/Download 去点安装
```

构建流水线（javadev build 内部）：
`aapt2 compile`（可选资源） → `aapt2 link`（二进制清单 + resources.arsc + R.java）
→ `javac` → `d8`（r8 里的 D8 转 classes.dex） → `zip` 塞进 APK → `zipalign -p 4` → 签名器签名。

### 1.4 纯 Java 程序（不打包，直接跑）

```bash
cat > Hello.java <<'EOF'
public class Hello {
  public static void main(String[] a) { System.out.println("hi " + (a.length>0?a[0]:"world")); }
}
EOF
javac Hello.java && java Hello 容器
```

## 3. 常用语言速查

- **Java**：`javac X.java && java X`；多文件 `javac -d out $(find . -name '*.java')`；打 jar `jar cf x.jar -C out .`
- **Python3**：`javadev deps python3` 后用 `python3 x.py`；装库 `pip install -i https://pypi.tuna.tsinghua.edu.cn/simple <包>`
- **Node.js**：`javadev deps nodejs npm` 后用 `node x.js`；装包 `npm config set registry https://registry.npmmirror.com`
- **C/C++**：按当前发行版安装编译器，再核对 `uname -m` 后构建，不能默认使用 Alpine 的 `apk`。
- **Shell**：`/bin/ash`（BusyBox），和 bash 基本兼容；写脚本记得 `#!/bin/sh`
- **Git**：先检查 `git` 是否可用，再按当前网络和仓库配置选择获取方式。

## 4. 改 APK（仅使用明确适用且已安装的工具）

先用 `apkmod which`、`apkmod --help` 或 `command -v apktool` 检查实际安装的逆向工具和参数，再按其输出操作；不要假设 JAR 或工具固定在某个绝对路径。

## 5. 关键约束与避坑

- 工具路径、可执行架构和存储权限按当前 shell 实测；不要从其他会话复制绝对路径。
- JDK 与 AGP/Gradle 版本必须满足被构建项目的要求；不使用某个 Eta2 工程的版本去覆盖另一项目的配置。
- Android SDK 缺失或 AAPT2 不兼容时，优先检查项目 CI/Actions 是否已提供可用构建；完整构建未完成前不要报告成功。
- 第三方依赖：把 jar 丢进 `libs/`，`javadev build` 会自动加进编译 classpath；
  运行时需要的库放 `libs/` 或 `res/raw`，复杂依赖建议改用 Gradle（见 references/build-apk.md）。
- 详情见 `references/`：`java-guide.md`（Java 语法/常用 API 速查）、`build-apk.md`（构建细节与 Gradle 方案）。
