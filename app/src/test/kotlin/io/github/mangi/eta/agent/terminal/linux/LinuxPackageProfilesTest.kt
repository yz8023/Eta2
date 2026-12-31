package io.github.mangi.eta.agent.terminal.linux

import io.github.mangi.eta.agent.terminal.LinuxDistribution
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxPackageProfilesTest {
    @Test
    fun optionalProfilesExposeTheToolsMissingFromTheBaseEnvironment() {
        val ids = LinuxPackageProfiles.ALL.map { it.id }.toSet()

        assertTrue(ids.containsAll(setOf("python", "node", "ssh", "git", "compiler", "media", "cli")))
        assertTrue(
            LinuxPackageProfiles.GIT.spec(LinuxDistribution.DEBIAN).packages
                .containsAll(listOf("git", "git-lfs")),
        )
        assertTrue(
            LinuxPackageProfiles.GIT.spec(LinuxDistribution.ALPINE).packages
                .containsAll(listOf("git", "git-lfs")),
        )
        assertTrue(LinuxPackageProfiles.COMPILER.spec(LinuxDistribution.DEBIAN).packages.containsAll(
            listOf("build-essential", "cmake", "golang-go", "rustc", "cargo", "sqlite3"),
        ))
        assertTrue(LinuxPackageProfiles.MEDIA.spec(LinuxDistribution.ALPINE).packages.containsAll(
            listOf("ffmpeg", "imagemagick"),
        ))
        assertTrue(LinuxPackageProfiles.CLI.spec(LinuxDistribution.DEBIAN).packages.containsAll(
            listOf("jq", "ripgrep", "fd-find", "tmux", "htop", "rsync", "nmap"),
        ))
    }

    @Test
    fun packageProfileInstallSkipsAlreadyInstalledPackagesAndRefreshesItsMirrorHelper() {
        val debian = linuxEnsurePackagesCommand(LinuxDistribution.DEBIAN, listOf("ffmpeg", "imagemagick"))
        val alpine = linuxEnsurePackagesCommand(LinuxDistribution.ALPINE, listOf("ffmpeg", "imagemagick"))

        assertTrue(debian.contains("dpkg-query"))
        assertTrue(debian.contains("if [ -z \"\$eta_missing\" ]; then exit 0; fi"))
        assertTrue(debian.contains("eta-apt.eta.tmp"))
        assertTrue(debian.contains("apt-get -o Acquire::Retries=2"))
        assertTrue(alpine.contains("apk info -e"))
        assertTrue(alpine.contains("eta-apk.eta.tmp"))
        assertFalse(debian.contains("apk add"))
        assertFalse(alpine.contains("apt-get"))
    }
}
