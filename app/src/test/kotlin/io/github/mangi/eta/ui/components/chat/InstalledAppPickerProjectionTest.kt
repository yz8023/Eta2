package io.github.mangi.eta.ui.components.chat

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InstalledAppPickerProjectionTest {
    @Test
    fun launcherFallbackAddsAppsMissingFromThePackageInventoryAndDeduplicates() {
        val installed = appInfo("pkg.present", "/data/app/present.apk")
        val launcherFallback = appInfo("pkg.launcher", "/data/app/launcher.apk")
        val duplicateLauncher = appInfo("pkg.present", "/alternate/present.apk")

        val result = mergeVisibleApplications(
            installed = listOf(installed),
            launchable = listOf(launcherFallback, duplicateLauncher),
        )

        assertEquals(listOf("pkg.present", "pkg.launcher"), result.map { it.packageName })
        assertEquals(installed.sourceDir, result.first().sourceDir)
    }

    @Test
    fun appListHasNoHardItemLimitAndSystemAppsAreOnlyHiddenOnRequest() {
        val apps = (0 until 1_200).map { index ->
            app(
                packageName = "com.example.app$index",
                label = "Example $index",
                isSystem = index % 3 == 0,
            )
        }

        assertEquals(1_200, filterApps(apps, query = "", hideSystem = false).size)
        assertEquals(800, filterApps(apps, query = "", hideSystem = true).size)
        assertEquals(
            listOf("com.example.app1199"),
            filterApps(apps, query = "APP1199", hideSystem = false).map { it.packageName },
        )
    }

    @Test
    fun appListHeightUsesAvailableScreenSpaceAndStaysBounded() {
        assertEquals(120, appPickerMaxListHeightDp(screenHeightDp = 320))
        assertEquals(500, appPickerMaxListHeightDp(screenHeightDp = 800))
        assertEquals(560, appPickerMaxListHeightDp(screenHeightDp = 1_200))
        assertTrue(appPickerMaxListHeightDp(screenHeightDp = 800) < 800)
    }

    private fun app(packageName: String, label: String, isSystem: Boolean): InstalledAppInfo =
        InstalledAppInfo(
            packageName = packageName,
            label = label,
            apkPath = "/data/app/$packageName.apk",
            isSystem = isSystem,
            labelLoaded = true,
            searchText = "$label\n$packageName".lowercase(),
        )

    private fun appInfo(packageName: String, sourceDir: String): ApplicationInfo =
        ApplicationInfo().apply {
            this.packageName = packageName
            this.sourceDir = sourceDir
            this.publicSourceDir = sourceDir
        }
}
