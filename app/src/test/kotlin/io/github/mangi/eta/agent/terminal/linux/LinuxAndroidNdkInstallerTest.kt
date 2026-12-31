package io.github.mangi.eta.agent.terminal.linux

import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxAndroidNdkInstallerTest {
    @Test
    fun readinessRequiresThePinnedVersionMarkerAndExecutableCompiler() {
        val rootfs = createTempDirectory(prefix = "eta-ndk-test").toFile()
        try {
            assertFalse(linuxAndroidNdkReady(rootfs))
            val ndk = File(rootfs, LinuxAndroidNdkInstaller.NDK_RELATIVE_PATH)
            val clang = File(ndk, "toolchains/llvm/prebuilt/linux-aarch64/bin/clang")
            clang.parentFile.mkdirs()
            clang.writeText("#!/bin/sh\nexit 0\n")
            clang.setExecutable(true)
            File(ndk, "source.properties").apply {
                parentFile.mkdirs()
                writeText("Pkg.Revision = ${LinuxAndroidNdkInstaller.NDK_VERSION}\n")
            }
            File(rootfs, LinuxAndroidNdkInstaller.MARKER_NAME)
                .writeText("profile=1\nversion=${LinuxAndroidNdkInstaller.NDK_VERSION}\n")

            assertTrue(linuxAndroidNdkReady(rootfs))
            File(rootfs, LinuxAndroidNdkInstaller.MARKER_NAME).writeText("version=old\n")
            assertFalse(linuxAndroidNdkReady(rootfs))
        } finally {
            rootfs.deleteRecursively()
        }
    }

    @Test
    fun installCommandUsesThePinnedSdkPackageAndVerifiesClang() {
        val command = LinuxAndroidNdkInstaller.installCommand()

        assertTrue(command.contains("ndk;${LinuxAndroidNdkInstaller.NDK_VERSION}"))
        assertTrue(command.contains("android --no-metrics sdk install"))
        assertTrue(command.contains("toolchains/llvm/prebuilt/linux-aarch64/bin/clang"))
        assertTrue(command.contains("source.properties"))
        assertTrue(command.contains("ndk_root=\"\$ANDROID_SDK_ROOT/ndk/${LinuxAndroidNdkInstaller.NDK_VERSION}\""))
        assertTrue(command.contains("[ ! -x \"\$ndk_root/toolchains/llvm/prebuilt/linux-aarch64/bin/clang\" ]"))
    }
}
