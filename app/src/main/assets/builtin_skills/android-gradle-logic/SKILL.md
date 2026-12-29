---
name: android-gradle-logic
display-name: Android Gradle 构建逻辑
description: 诊断并构建现有 Android Gradle 工程，核对 Wrapper、JDK/AGP、SDK、AAPT2 架构；再按需要维护 Convention Plugins 与 Version Catalogs。
---

## Eta2 中文说明

- **用途**：使用 Convention Plugins 与 Version Catalogs 搭建可扩展、易维护的 Gradle 构建逻辑。
- **用法**：在「Skills」页面启用后，点击对话输入框的「Skills」选择本技能，或直接描述需要完成的任务。
- **复核**：2026-12-14 按 Eta2 环境复核；命令、版本与下载链接请以容器内实际环境为准。


# Android Gradle Build Logic & Convention Plugins

This skill helps you configure a scalable, maintainable build system for Android apps using **Gradle Convention Plugins** and **Version Catalogs**, following the "Now in Android" (NiA) architecture.

## Existing project build preflight

Before editing build files or downloading tools, confirm the project root and inspect its own versions:

```bash
pwd
ls settings.gradle* gradle/wrapper/gradle-wrapper.properties
cat gradle/wrapper/gradle-wrapper.properties
java -version
uname -m
./gradlew --version
```

Read the project's Android Gradle Plugin and Java toolchain settings. Check `ANDROID_HOME`/
`ANDROID_SDK_ROOT`, required platform/build-tools, and whether the installed AAPT2 executable
matches the current host architecture. Prefer the existing Wrapper and installed SDK. If the
environment cannot satisfy the project, use its CI/Actions build when available; don't repeatedly
download partial SDKs, replace `local.properties` with guessed paths, or report an asynchronous
command as complete before collecting its exit status.

## Goal
Stop copy-pasting code between `build.gradle.kts` files. Centralize build logic (Compose setup, Kotlin options, Hilt, etc.) in reusable plugins.

## Project Structure

Ensure your project has a `build-logic` directory included in `settings.gradle.kts` as a composite build.

```text
root/
├── build-logic/
│   ├── convention/
│   │   ├── src/main/kotlin/
│   │   │   └── AndroidApplicationConventionPlugin.kt
│   │   └── build.gradle.kts
│   ├── build.gradle.kts
│   └── settings.gradle.kts
├── gradle/
│   └── libs.versions.toml
├── app/
│   └── build.gradle.kts
└── settings.gradle.kts
```

## Step 1: Configure `settings.gradle.kts`

Include the `build-logic` as a plugin management source.

```kotlin
// settings.gradle.kts
pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
```

## Step 2: Define Dependencies in `libs.versions.toml`

Use the Version Catalog for both libraries *and* plugins.

```toml
[versions]
androidGradlePlugin = "8.2.0"
kotlin = "1.9.20"

[libraries]
# ...

[plugins]
android-application = { id = "com.android.application", version.ref = "androidGradlePlugin" }
android-library = { id = "com.android.library", version.ref = "androidGradlePlugin" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
# Define your own plugins here
nowinandroid-android-application = { id = "nowinandroid.android.application", version = "unspecified" }
```

## Step 3: Create a Convention Plugin

Inside `build-logic/convention/src/main/kotlin/AndroidApplicationConventionPlugin.kt`:

```kotlin
import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("com.android.application")
                apply("org.jetbrains.kotlin.android")
            }

            extensions.configure<ApplicationExtension> {
                defaultConfig.targetSdk = 34
                // Configure common options here
            }
        }
    }
}
```

Don't forget to register it in `build-logic/convention/build.gradle.kts`:

```kotlin
gradlePlugin {
    plugins {
        register("androidApplication") {
            id = "nowinandroid.android.application"
            implementationClass = "AndroidApplicationConventionPlugin"
        }
    }
}
```

## Usage

Apply your custom plugin in your modules (e.g., `app/build.gradle.kts`):

```kotlin
plugins {
    alias(libs.plugins.nowinandroid.android.application)
}
```

This drastically cleans up module-level build files.
