package io.github.mangi.eta.ui.components.chat

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.util.AtomicFile
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val apkPath: String,
    val isSystem: Boolean,
    val labelLoaded: Boolean,
    val searchText: String,
)

/**
 * 本机应用目录：清单和标签短期缓存，用户也可手动刷新；图标按需加载并缓存。
 *
 * 标签读取（Resources 加载）是 2000+ 应用下最慢的一步，因此先发布带包名的清单，
 * 再分批补齐标签并逐批刷新。打开弹窗优先复用新鲜缓存，避免每次都重新遍历已安装应用。
 */
internal object InstalledAppCatalog {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val apps: StateFlow<List<InstalledAppInfo>> = state.asStateFlow()
    private val loadingState = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = loadingState.asStateFlow()
    private val loadedState = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = loadedState.asStateFlow()
    private val loadFailureState = MutableStateFlow(false)
    val loadFailed: StateFlow<Boolean> = loadFailureState.asStateFlow()

    private val iconCache = object : LruCache<String, ImageBitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    @Volatile
    private var loaded = false

    @Volatile
    private var loading = false

    @Volatile
    private var lastLoadedAtMs = 0L

    @Synchronized
    fun ensureLoaded(
        context: Context,
        forceRefresh: Boolean = false,
    ) {
        registerPackageChangeReceiver(context.applicationContext)
        val cacheFresh =
            loaded && SystemClock.elapsedRealtime() - lastLoadedAtMs < CACHE_TTL_MS
        if (loading || (cacheFresh && !forceRefresh)) return
        val wasLoaded = loaded
        iconCache.evictAll()
        loading = true
        loadingState.value = true
        loadFailureState.value = false
        val appContext = context.applicationContext
        scope.launch {
            var succeeded = false
            try {
                load(appContext)
                succeeded = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                loadFailureState.value = true
                AndroidAgentLogger.warn(
                    "Installed app catalog refresh failed: type=${failure.safeLogType()}",
                )
            } finally {
                synchronized(this@InstalledAppCatalog) {
                    loading = false
                    if (succeeded) {
                        lastLoadedAtMs = SystemClock.elapsedRealtime()
                    }
                    loaded = succeeded || wasLoaded
                    loadedState.value = loaded
                }
                loadingState.value = false
            }
        }
    }

    @Synchronized
    private fun registerPackageChangeReceiver(context: Context) {
        if (packageChangeReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                ensureLoaded(context?.applicationContext ?: return, forceRefresh = true)
            }
        }
        runCatching {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            packageChangeReceiverRegistered = true
        }.onFailure { failure ->
            AndroidAgentLogger.warn(
                "Installed app catalog package receiver failed: type=${failure.safeLogType()}",
            )
        }
    }

    private suspend fun load(context: Context) {
        val packages = context.packageManager
        val cachedLabels = readLabelCache(context)
        val infos = HashMap<String, ApplicationInfo>()
        val entries = withContext(Dispatchers.IO) {
            queryVisibleApplications(packages).mapNotNull { info ->
                val packageName = info.packageName ?: return@mapNotNull null
                val sourceDir = sequenceOf(info.sourceDir, info.publicSourceDir)
                    .firstOrNull { !it.isNullOrBlank() }
                    ?: return@mapNotNull null
                infos[packageName] = info
                val key = labelKey(packageName, sourceDir)
                val cachedLabel = cachedLabels[key]
                InstalledAppInfo(
                    packageName = packageName,
                    label = cachedLabel ?: packageName,
                    apkPath = sourceDir,
                    isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    labelLoaded = cachedLabel != null,
                    searchText = searchText(cachedLabel ?: packageName, packageName),
                )
            }.toMutableList()
        }
        publish(entries)

        var nextPublish = System.currentTimeMillis() + 160L
        val nextCache = HashMap<String, String>(entries.size)
        entries.forEachIndexed { index, entry ->
            var current = entry
            if (!entry.labelLoaded) {
                val label = runCatching {
                    infos[entry.packageName]?.loadLabel(packages)?.toString()
                }.getOrNull().orEmpty()
                if (label.isNotBlank()) {
                    current = entry.copy(
                        label = label,
                        labelLoaded = true,
                        searchText = searchText(label, entry.packageName),
                    )
                    entries[index] = current
                }
            }
            nextCache[labelKey(current.packageName, current.apkPath)] = current.label
            if (System.currentTimeMillis() >= nextPublish) {
                publish(entries.toList())
                nextPublish = System.currentTimeMillis() + 160L
            }
        }
        publish(entries.toList())
        writeLabelCache(context, nextCache)
    }

    private fun queryVisibleApplications(packages: PackageManager): List<ApplicationInfo> {
        var installedFailure: Exception? = null
        val installed = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packages.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packages.getInstalledApplications(0)
            }
        } catch (failure: Exception) {
            installedFailure = failure
            emptyList()
        }

        var launcherFailure: Exception? = null
        val launchable = try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packages.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packages.queryIntentActivities(intent, 0)
            }.mapNotNull { it.activityInfo?.applicationInfo }
        } catch (failure: Exception) {
            launcherFailure = failure
            emptyList()
        }

        val merged = mergeVisibleApplications(installed, launchable)
        if (merged.isEmpty()) {
            (installedFailure ?: launcherFailure)?.let { throw it }
        }
        return merged
    }

    private fun searchText(label: String, packageName: String): String =
        (label + "\n" + packageName).lowercase(Locale.ROOT)

    private fun labelKey(packageName: String, sourceDir: String): String = "$packageName|$sourceDir"

    private fun publish(entries: List<InstalledAppInfo>) {
        state.value = entries.sortedWith(
            compareBy<InstalledAppInfo> { it.isSystem }
                .thenBy { it.label.lowercase(Locale.ROOT) }
                .thenBy { it.packageName },
        )
    }

    private fun labelCacheFile(context: Context): AtomicFile =
        AtomicFile(File(context.cacheDir, "eta-installed-app-labels-v1.json"))

    private fun readLabelCache(context: Context): Map<String, String> = runCatching {
        val bytes = labelCacheFile(context).readFully()
        if (bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) return emptyMap()
        val root = JSONObject(String(bytes, Charsets.UTF_8))
        if (root.optString("locale") != Locale.getDefault().toLanguageTag()) return emptyMap()
        val labels = root.optJSONObject("labels") ?: return emptyMap()
        buildMap {
            labels.keys().forEach { key -> put(key, labels.optString(key)) }
        }
    }.getOrDefault(emptyMap())

    private fun writeLabelCache(context: Context, labels: Map<String, String>) {
        runCatching {
            val root = JSONObject()
            root.put("locale", Locale.getDefault().toLanguageTag())
            root.put("labels", JSONObject(labels))
            val file = labelCacheFile(context)
            val stream = file.startWrite()
            try {
                stream.write(root.toString().toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (error: Throwable) {
                file.failWrite(stream)
            }
        }
    }

    suspend fun icon(context: Context, packageName: String): ImageBitmap? {
        val key = packageName
        iconCache.get(key)?.let { return it }
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                renderIcon(context.packageManager.getApplicationIcon(packageName))
            }.getOrNull()
        } ?: return null
        iconCache.put(key, rendered)
        return rendered
    }

    @Volatile
    private var packageChangeReceiverRegistered = false

    private fun renderIcon(drawable: Drawable): ImageBitmap {
        val size = 128
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap.asImageBitmap()
    }

    private const val CACHE_TTL_MS = 2 * 60 * 1000L
}

internal fun mergeVisibleApplications(
    installed: List<ApplicationInfo>,
    launchable: List<ApplicationInfo>,
): List<ApplicationInfo> {
    val byPackage = linkedMapOf<String, ApplicationInfo>()
    (installed + launchable).forEach { info ->
        info.packageName
            ?.takeIf(String::isNotBlank)
            ?.let { packageName -> byPackage.putIfAbsent(packageName, info) }
    }
    return byPackage.values.toList()
}

internal fun appPickerMaxListHeightDp(screenHeightDp: Int): Int =
    (screenHeightDp - APP_PICKER_FIXED_CONTENT_HEIGHT_DP).coerceIn(
        APP_PICKER_MIN_LIST_HEIGHT_DP,
        APP_PICKER_MAX_LIST_HEIGHT_DP,
    )

private const val APP_PICKER_FIXED_CONTENT_HEIGHT_DP = 300
private const val APP_PICKER_MIN_LIST_HEIGHT_DP = 120
private const val APP_PICKER_MAX_LIST_HEIGHT_DP = 560
