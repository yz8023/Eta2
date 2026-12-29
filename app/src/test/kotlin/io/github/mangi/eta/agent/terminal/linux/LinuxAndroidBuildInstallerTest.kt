package io.github.mangi.eta.agent.terminal.linux

import io.github.mangi.eta.agent.terminal.LinuxDistribution
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxAndroidBuildInstallerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun artifactsPinOfficialArm64AndroidCliAndRejectUnsupportedTargets() {
        val artifacts = LinuxAndroidBuildInstaller.ARTIFACTS

        assertEquals(listOf("android-cli-launcher", "android-cli"), artifacts.map { it.id })
        assertTrue(
            artifacts.all { artifact ->
                artifact.url.startsWith(
                    "https://dl.google.com/android/cli/${LinuxAndroidBuildInstaller.ANDROID_CLI_VERSION}/linux_arm64/",
                )
            },
        )
        assertTrue(artifacts.all { it.sha256.matches(Regex("[0-9a-f]{64}")) })
        assertTrue(artifacts.all { it.sizeBytes > 1_000_000L })
        assertEquals(70_776_824L, artifacts.sumOf { it.sizeBytes })
        assertTrue(
            LinuxAndroidBuildInstaller.MIN_AVAILABLE_BYTES >= 1536L * 1024L * 1024L,
        )
        assertEquals(
            artifacts,
            LinuxAndroidBuildInstaller.artifactsFor(LinuxDistribution.DEBIAN, listOf("arm64-v8a")),
        )
        assertNull(
            LinuxAndroidBuildInstaller.artifactsFor(LinuxDistribution.ALPINE, listOf("arm64-v8a")),
        )
        assertNull(
            LinuxAndroidBuildInstaller.artifactsFor(LinuxDistribution.DEBIAN, listOf("x86_64")),
        )
    }

    @Test
    fun readinessRequiresCurrentMarkerRevision() {
        val rootfs = temporaryFolder.newFolder("android-build-rootfs")

        assertFalse(linuxAndroidBuildReady(rootfs))
        File(rootfs, AlpineEnvironmentPaths.ANDROID_BUILD_MARKER).writeText("profile=0\n")
        assertFalse(linuxAndroidBuildReady(rootfs))
        File(rootfs, AlpineEnvironmentPaths.ANDROID_BUILD_MARKER).writeText(
            "profile=${AlpineEnvironmentPaths.ANDROID_BUILD_REVISION}\n",
        )
        listOf(
            "opt/eta/android-build/current/bin/android",
            "opt/eta/android-build/current/bin/android-launcher",
            "root/.android/bin/android-cli",
            "etc/profile.d/eta-android.sh",
            "root/Android/Sdk/platforms/${LinuxAndroidBuildInstaller.DEFAULT_SDK_PLATFORM_DIR}/android.jar",
            "root/Android/Sdk/build-tools/${LinuxAndroidBuildInstaller.DEFAULT_BUILD_TOOLS_DIR}/source.properties",
            "root/Android/Sdk/platform-tools/adb",
            "usr/lib/jvm/java-25-openjdk-arm64/bin/java",
            "usr/lib/jvm/java-25-openjdk-arm64/bin/javac",
        ).forEach { relativePath ->
            File(rootfs, relativePath).apply {
                parentFile?.mkdirs()
                writeText("fixture")
            }
        }
        assertTrue(linuxAndroidBuildReady(rootfs))
    }

    @Test
    fun sdkScriptsAreValidAndKeepJdk25ScopedToAndroidCli() {
        val scripts = listOf(
            LinuxAndroidBuildInstaller.ANDROID_ENV_PROFILE_SCRIPT,
            LinuxAndroidBuildInstaller.ANDROID_CLI_WRAPPER,
            LinuxAndroidBuildInstaller.installSdkAndConfigureCommand(),
            LinuxAndroidBuildInstaller.verifyAndMarkCommand(),
        )

        scripts.forEach(::assertPosixSyntax)

        val wrapper = LinuxAndroidBuildInstaller.ANDROID_CLI_WRAPPER
        assertTrue(wrapper.contains("export JAVA_HOME=\"${LinuxAndroidBuildInstaller.JAVA_25_HOME}\""))
        assertTrue(wrapper.contains("exec /opt/eta/android-build/current/bin/android-launcher"))
        val install = LinuxAndroidBuildInstaller.installSdkAndConfigureCommand()
        assertTrue(install.contains("platforms/${LinuxAndroidBuildInstaller.DEFAULT_SDK_PLATFORM_DIR}/android.jar"))
        assertTrue(install.contains("build-tools/${LinuxAndroidBuildInstaller.DEFAULT_BUILD_TOOLS_DIR}/source.properties"))
        assertTrue(install.contains("platform-tools/adb"))
        assertFalse(install.contains("/root/.gradle/gradle.properties"))
    }

    private fun assertPosixSyntax(script: String) {
        val process = ProcessBuilder("sh", "-n").start()
        process.outputStream.use { output -> output.write(script.toByteArray()) }
        assertEquals("Shell syntax error:\n$script", 0, process.waitFor())
    }
}
