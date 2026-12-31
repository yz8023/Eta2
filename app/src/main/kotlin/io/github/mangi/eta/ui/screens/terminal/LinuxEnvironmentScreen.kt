package io.github.mangi.eta.ui.screens.terminal

import android.content.Context
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.linux.AlpineEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.AlpineEnvironmentState
import io.github.mangi.eta.agent.terminal.linux.AlpineInstallProgress
import io.github.mangi.eta.agent.terminal.linux.AlpineInstallResult
import io.github.mangi.eta.agent.terminal.linux.AlpineInstallStage
import io.github.mangi.eta.agent.terminal.linux.AndroidBuildInstallProgress
import io.github.mangi.eta.agent.terminal.linux.AndroidBuildInstallResult
import io.github.mangi.eta.agent.terminal.linux.AndroidBuildInstallStage
import io.github.mangi.eta.agent.terminal.linux.AndroidNdkInstallProgress
import io.github.mangi.eta.agent.terminal.linux.AndroidNdkInstallResult
import io.github.mangi.eta.agent.terminal.linux.AndroidNdkInstallStage
import io.github.mangi.eta.agent.terminal.linux.ApkAnalysisInstallProgress
import io.github.mangi.eta.agent.terminal.linux.ApkAnalysisInstallResult
import io.github.mangi.eta.agent.terminal.linux.ApkAnalysisInstallStage
import io.github.mangi.eta.agent.terminal.linux.DebianEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.DebianEnvironmentState
import io.github.mangi.eta.agent.terminal.linux.DebianInstallProgress
import io.github.mangi.eta.agent.terminal.linux.DebianInstallResult
import io.github.mangi.eta.agent.terminal.linux.DebianInstallStage
import io.github.mangi.eta.agent.terminal.linux.LinuxApkAnalysisInstaller
import io.github.mangi.eta.agent.terminal.linux.LinuxAndroidBuildInstaller
import io.github.mangi.eta.agent.terminal.linux.LinuxAndroidNdkInstaller
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.device.RootDiagnostics
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfile
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfileInstaller
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentImporter
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.ExternalLinuxEnvironment
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfiles
import io.github.mangi.eta.agent.terminal.linux.PackageProfileInstallProgress
import io.github.mangi.eta.agent.terminal.linux.PackageProfileInstallResult
import io.github.mangi.eta.agent.terminal.linux.PackageProfileInstallStage
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import io.github.mangi.eta.ui.app.launchForegroundExecution
import io.github.mangi.eta.ui.state.rememberDeviceCapabilities
import io.github.mangi.eta.ui.app.rememberExecutionNotificationRequest
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference

private enum class InstallTarget {
    BASE,
    TOOLS,
    APK_ANALYSIS,
    ANDROID_BUILD,
    ANDROID_NDK,
    PYTHON,
    NODE,
    SSH,
    GIT,
    COMPILER,
    MEDIA,
    CLI,
    IMPORT,
    DIRECT,
    SWITCH,
}

private data class PackageProfileUi(
    val target: InstallTarget,
    val profile: LinuxPackageProfile,
    @param:StringRes val titleRes: Int,
    @param:StringRes val summaryRes: Int,
    @param:StringRes val readyRes: Int,
    @param:StringRes val debianSummaryRes: Int = summaryRes,
    @param:StringRes val debianReadyRes: Int = readyRes,
)

private val packageProfileUis = listOf(
    PackageProfileUi(
        target = InstallTarget.PYTHON,
        profile = LinuxPackageProfiles.PYTHON,
        titleRes = R.string.linux_python_tools,
        summaryRes = R.string.linux_python_tools_summary,
        readyRes = R.string.linux_python_tools_ready,
        debianSummaryRes = R.string.linux_python_tools_summary_debian,
        debianReadyRes = R.string.linux_python_tools_ready_debian,
    ),
    PackageProfileUi(
        target = InstallTarget.NODE,
        profile = LinuxPackageProfiles.NODE,
        titleRes = R.string.linux_node_tools,
        summaryRes = R.string.linux_node_tools_summary,
        readyRes = R.string.linux_node_tools_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.SSH,
        profile = LinuxPackageProfiles.SSH,
        titleRes = R.string.linux_ssh_tools,
        summaryRes = R.string.linux_ssh_tools_summary,
        readyRes = R.string.linux_ssh_tools_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.GIT,
        profile = LinuxPackageProfiles.GIT,
        titleRes = R.string.linux_git_tools,
        summaryRes = R.string.linux_git_tools_summary,
        readyRes = R.string.linux_git_tools_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.COMPILER,
        profile = LinuxPackageProfiles.COMPILER,
        titleRes = R.string.linux_compiler_tools,
        summaryRes = R.string.linux_compiler_tools_summary,
        readyRes = R.string.linux_compiler_tools_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.MEDIA,
        profile = LinuxPackageProfiles.MEDIA,
        titleRes = R.string.linux_media_tools,
        summaryRes = R.string.linux_media_tools_summary,
        readyRes = R.string.linux_media_tools_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.CLI,
        profile = LinuxPackageProfiles.CLI,
        titleRes = R.string.linux_cli_tools,
        summaryRes = R.string.linux_cli_tools_summary,
        readyRes = R.string.linux_cli_tools_ready,
    ),
)

@Composable
internal fun LinuxEnvironmentScreen(
    context: Context,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val appContext = context.applicationContext
    val capabilities = rememberDeviceCapabilities()
    val requestExecutionNotifications = rememberExecutionNotificationRequest()
    val coroutineScope = rememberCoroutineScope()
    val selectionFlow = remember(appContext) {
        LinuxEnvironmentSettingsRepository.selectedFlow(appContext)
    }
    val selectedDistribution by selectionFlow.collectAsStateWithLifecycle(initialValue = LinuxEnvironmentSettingsRepository.current(appContext),
    )
    val backendFlow = remember(appContext, selectedDistribution, capabilities.root.isGranted) {
        LinuxEnvironmentSettingsRepository.backendFlow(appContext, selectedDistribution)
    }
    val backend by backendFlow.collectAsStateWithLifecycle(initialValue = LinuxEnvironmentSettingsRepository.backend(appContext, selectedDistribution),
    )
    val requiresRoot = backend == LinuxExecutionBackend.CHROOT && !capabilities.root.isGranted
    val installer = remember(appContext, backend) { AlpineEnvironmentInstaller(appContext) }
    val debianInstaller = remember(appContext, backend) { DebianEnvironmentInstaller(appContext) }
    val apkAnalysisInstaller = remember(appContext, selectedDistribution, backend) {
        LinuxApkAnalysisInstaller(appContext, selectedDistribution)
    }
    val androidBuildInstaller = remember(appContext, selectedDistribution, backend) {
        LinuxAndroidBuildInstaller(appContext, selectedDistribution)
    }
    val androidNdkInstaller = remember(appContext, selectedDistribution, backend) {
        LinuxAndroidNdkInstaller(appContext, selectedDistribution)
    }
    val profileInstallers = remember(appContext, selectedDistribution, backend) {
        packageProfileUis.associate { profileUi ->
            profileUi.target to LinuxPackageProfileInstaller(
                context = appContext,
                distribution = selectedDistribution,
                profile = profileUi.profile,
            )
        }
    }
    var status by remember(installer) { mutableStateOf(installer.status()) }
    var debianStatus by remember(debianInstaller) { mutableStateOf(debianInstaller.status()) }
    var busyTarget by remember { mutableStateOf<InstallTarget?>(null) }
    var progress by remember { mutableStateOf<AlpineInstallProgress?>(null) }
    var debianProgress by remember { mutableStateOf<DebianInstallProgress?>(null) }
    var profileProgressSummary by remember { mutableStateOf<String?>(null) }
    var resultMessage by remember { mutableStateOf<String?>(null) }
    var profileReady by remember(selectedDistribution, backend) {
        mutableStateOf(packageProfileUis.associate { it.target to profileInstallers.getValue(it.target).isReady() })
    }
    var apkAnalysisReady by remember(selectedDistribution, backend) {
        mutableStateOf(apkAnalysisInstaller.isReady())
    }
    var apkAnalysisProgress by remember { mutableStateOf<ApkAnalysisInstallProgress?>(null) }
    var androidBuildReady by remember(selectedDistribution, backend) {
        mutableStateOf(androidBuildInstaller.isReady())
    }
    var androidBuildProgress by remember { mutableStateOf<AndroidBuildInstallProgress?>(null) }
    var androidNdkReady by remember(selectedDistribution, backend) {
        mutableStateOf(androidNdkInstaller.isReady())
    }
    var androidNdkProgress by remember { mutableStateOf<AndroidNdkInstallProgress?>(null) }
    var importCandidates by remember { mutableStateOf<List<ExternalLinuxEnvironment>>(emptyList()) }
    var importingPackage by remember { mutableStateOf<String?>(null) }
    var measuringImportSizes by remember { mutableStateOf(false) }
    var environmentSwitchState by remember(selectedDistribution, backend) {
        mutableStateOf(
            LinuxEnvironmentImporter.switchState(
                appContext,
                selectedDistribution,
                backend,
            ),
        )
    }
    LaunchedEffect(capabilities.root.isGranted) {
        val found = LinuxEnvironmentImporter.scan(appContext)
        importCandidates = found
        measuringImportSizes = found.isNotEmpty()
        importCandidates = LinuxEnvironmentImporter.measureSizes(appContext, found)
        measuringImportSizes = false
    }
    LaunchedEffect(selectedDistribution, backend) {
        environmentSwitchState = LinuxEnvironmentImporter.switchState(
            appContext,
            selectedDistribution,
            backend,
        )
        status = withContext(Dispatchers.IO) { installer.status() }
        debianStatus = withContext(Dispatchers.IO) { debianInstaller.status() }
        profileReady = withContext(Dispatchers.IO) {
            packageProfileUis.associate { it.target to profileInstallers.getValue(it.target).isReady() }
        }
        apkAnalysisReady = withContext(Dispatchers.IO) { apkAnalysisInstaller.isReady() }
        androidBuildReady = withContext(Dispatchers.IO) { androidBuildInstaller.isReady() }
        androidNdkReady = withContext(Dispatchers.IO) { androidNdkInstaller.isReady() }
    }
    val directRootfsActive = environmentSwitchState.activeDirect
    val selectedBaseReady = directRootfsActive || when (selectedDistribution) {
        LinuxDistribution.ALPINE -> status.state != AlpineEnvironmentState.NOT_INSTALLED
        LinuxDistribution.DEBIAN -> debianStatus.state != DebianEnvironmentState.NOT_INSTALLED
    }
    val selectedToolsReady = directRootfsActive || when (selectedDistribution) {
        LinuxDistribution.ALPINE -> status.state == AlpineEnvironmentState.READY
        LinuxDistribution.DEBIAN -> debianStatus.state == DebianEnvironmentState.READY
    }

    fun launchInstallation(block: suspend () -> Unit) {
        val operation: suspend () -> Unit = {
            try {
                block()
            } finally {
                progress = null
                debianProgress = null
                profileProgressSummary = null
                apkAnalysisProgress = null
                androidBuildProgress = null
                androidNdkProgress = null
                if (busyTarget in setOf(InstallTarget.IMPORT, InstallTarget.DIRECT)) importingPackage = null
                busyTarget = null
            }
        }
        if (backend == LinuxExecutionBackend.PROOT) {
            requestExecutionNotifications()
            coroutineScope.launchForegroundExecution(
                context = appContext,
                onUnavailable = {
                    busyTarget = null
                    resultMessage = context.getString(R.string.capability_background_failed)
                },
                block = operation,
            )
        } else {
            coroutineScope.launch { operation() }
        }
    }

    fun installBase() {
        if (busyTarget != null || requiresRoot) return
        busyTarget = InstallTarget.BASE
        resultMessage = null
        launchInstallation {
            resultMessage = when (selectedDistribution) {
                LinuxDistribution.ALPINE -> installer.installBase { update ->
                    withContext(Dispatchers.Main.immediate) { progress = update }
                }.toMessage(context)
                LinuxDistribution.DEBIAN -> debianInstaller.installBase { update ->
                    withContext(Dispatchers.Main.immediate) { debianProgress = update }
                }.toMessage(context)
            }
            status = installer.status()
            debianStatus = debianInstaller.status()
            progress = null
            debianProgress = null
            busyTarget = null
        }
    }

    fun installTools() {
        if (busyTarget != null || requiresRoot) return
        busyTarget = InstallTarget.TOOLS
        resultMessage = null
        launchInstallation {
            resultMessage = when (selectedDistribution) {
                LinuxDistribution.ALPINE -> installer.installTools { update ->
                    withContext(Dispatchers.Main.immediate) { progress = update }
                }.toMessage(context)
                LinuxDistribution.DEBIAN -> debianInstaller.installTools { update ->
                    withContext(Dispatchers.Main.immediate) { debianProgress = update }
                }.toMessage(context)
            }
            status = installer.status()
            debianStatus = debianInstaller.status()
            profileReady = packageProfileUis.associate {
                it.target to profileInstallers.getValue(it.target).isReady()
            }
            apkAnalysisReady = apkAnalysisInstaller.isReady()
            androidBuildReady = androidBuildInstaller.isReady()
            androidNdkReady = androidNdkInstaller.isReady()
            progress = null
            debianProgress = null
            busyTarget = null
        }
    }

    ScaffoldPage(
        title = stringResource(R.string.ui_linux_tool_environment_314d22),
        onBack = onBack,
    ) {
        item(key = "status-card") {
            val version = when (selectedDistribution) {
                LinuxDistribution.ALPINE -> status.version
                LinuxDistribution.DEBIAN -> debianStatus.version
            }
            val activeProgress = when (busyTarget) {
                InstallTarget.BASE, InstallTarget.TOOLS -> when (selectedDistribution) {
                    LinuxDistribution.ALPINE -> progress?.summary(context)
                    LinuxDistribution.DEBIAN -> debianProgress?.summary(context)
                }
                InstallTarget.APK_ANALYSIS -> apkAnalysisProgress?.summary(context)
                InstallTarget.ANDROID_BUILD -> androidBuildProgress?.summary(context)
                InstallTarget.ANDROID_NDK -> androidNdkProgress?.let {
                    stringResource(R.string.linux_android_ndk_installing)
                }
                InstallTarget.DIRECT -> stringResource(R.string.linux_direct_switching)
                InstallTarget.IMPORT -> stringResource(R.string.linux_importing)
                else -> profileProgressSummary
            }
            LinuxEnvironmentStatusCard(
                title = listOfNotNull(selectedDistribution.displayName(), version?.takeIf { it.isNotBlank() })
                    .joinToString(" "),
                mode = backend.displayName(),
                summary = when {
                    requiresRoot -> stringResource(R.string.capability_linux_root_lost)
                    busyTarget != null -> activeProgress ?: stringResource(R.string.linux_installing)
                    directRootfsActive -> stringResource(R.string.linux_direct_tools_ready)
                    selectedToolsReady -> stringResource(R.string.linux_environment_tools_ready)
                    selectedBaseReady -> stringResource(R.string.linux_environment_base_ready)
                    else -> stringResource(R.string.linux_not_installed) + "\n" + stringResource(
                        when {
                            backend == LinuxExecutionBackend.PROOT -> R.string.capability_linux_proot_requirements
                            selectedDistribution == LinuxDistribution.ALPINE -> R.string.linux_requirements
                            else -> R.string.linux_debian_requirements
                        },
                    )
                },
                busy = busyTarget != null,
                message = resultMessage,
                actionText = when {
                    requiresRoot -> stringResource(R.string.capability_enhancements)
                    selectedToolsReady -> null
                    busyTarget != null -> stringResource(R.string.linux_installing)
                    selectedBaseReady -> stringResource(R.string.linux_install_base_tools)
                    else -> stringResource(R.string.linux_install_base)
                },
                actionEnabled = busyTarget == null,
                onAction = {
                    if (requiresRoot) onNavigate(AppRoute.SystemEnhance)
                    else if (selectedBaseReady) installTools() else installBase()
                },
            )
        }
        item(key = "configuration-title") {
            SmallTitle(stringResource(R.string.linux_environment_configuration))
        }
        item(key = "configuration-card") {
            LinuxEnvironmentConfiguration(
                distribution = selectedDistribution,
                backend = backend,
                rootGranted = capabilities.root.isGranted,
                enabled = busyTarget == null,
                onDistributionSelected = { distribution ->
                    if (busyTarget == null && distribution != selectedDistribution) {
                        resultMessage = null
                        coroutineScope.launch { LinuxEnvironmentSettingsRepository.select(distribution) }
                    }
                },
                onBackendSelected = { selectedBackend ->
                    if (busyTarget == null && selectedBackend != backend &&
                        (selectedBackend == LinuxExecutionBackend.PROOT || capabilities.root.isGranted)
                    ) {
                        resultMessage = null
                        coroutineScope.launch {
                            LinuxEnvironmentSettingsRepository.selectBackend(selectedDistribution, selectedBackend)
                        }
                    }
                },
            )
        }
        item(key = "files-title") {
            SmallTitle(stringResource(R.string.linux_environment_files))
        }
        item(key = "files-card") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.capability_workspace),
                    summary = stringResource(R.string.capability_workspace_summary),
                    onClick = { onNavigate(AppRoute.Workspace) },
                )
                if (selectedBaseReady) {
                    ArrowPreference(
                        title = stringResource(R.string.shared_folders_entry_title),
                        summary = stringResource(R.string.linux_environment_shared_folders_summary),
                        onClick = { onNavigate(AppRoute.SharedFolders) },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.linux_files_entry_title),
                        summary = stringResource(R.string.linux_files_entry_summary),
                        onClick = { onNavigate(AppRoute.LinuxFiles(selectedDistribution.wireName)) },
                    )
                }
            }
        }

        item(key = "import-title") {
            SmallTitle(stringResource(R.string.linux_import_title), modifier = Modifier.animateItem())
        }
        if (
            environmentSwitchState.canRestoreCurrent ||
            environmentSwitchState.canExitDirect ||
            environmentSwitchState.canRestorePreviousSelection ||
            environmentSwitchState.canSwitchToImported
        ) {
            item(key = "import-environment-switch") {
                val switching = busyTarget == InstallTarget.SWITCH
                val switchToCurrent = environmentSwitchState.canRestoreCurrent ||
                    environmentSwitchState.canRestorePreviousSelection ||
                    environmentSwitchState.canExitDirect
                val importedSizeLabel = if (environmentSwitchState.importedSizeBytes > 0L) {
                    Formatter.formatShortFileSize(appContext, environmentSwitchState.importedSizeBytes)
                } else {
                    stringResource(R.string.linux_import_size_unavailable)
                }
                BasicComponent(
                    title = stringResource(
                        when {
                            environmentSwitchState.activeDirect -> R.string.linux_direct_active_external
                            environmentSwitchState.activeImported -> R.string.linux_import_active_external
                            else -> R.string.linux_import_saved_external
                        },
                        environmentSwitchState.activeSourceLabel
                            ?.takeIf(String::isNotBlank)
                            ?: stringResource(R.string.linux_import_other_app),
                    ),
                    summary = stringResource(
                        when {
                            environmentSwitchState.activeDirect && environmentSwitchState.canRestoreCurrent ->
                                R.string.linux_direct_current_backup_summary
                            environmentSwitchState.activeDirect -> R.string.linux_direct_active_summary
                            switchToCurrent -> R.string.linux_import_current_backup_summary
                            else -> R.string.linux_import_saved_external_summary
                        },
                        importedSizeLabel,
                    ),
                    endActions = {
                        TextButton(
                            text = stringResource(
                                when {
                                    switching -> R.string.linux_import_switching
                                    environmentSwitchState.canExitDirect &&
                                        !environmentSwitchState.canRestoreCurrent &&
                                        !environmentSwitchState.canRestorePreviousSelection ->
                                        R.string.linux_direct_exit
                                    switchToCurrent -> R.string.linux_import_restore_current
                                    else -> R.string.linux_import_switch_to_external
                                },
                            ),
                            enabled = busyTarget == null,
                            minWidth = 0.dp,
                            minHeight = 32.dp,
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = {
                                if (busyTarget == null) {
                                    busyTarget = InstallTarget.SWITCH
                                    resultMessage = null
                                    launchInstallation {
                                        val wasDirect = environmentSwitchState.activeDirect
                                        val restoringPreviousSelection =
                                            !environmentSwitchState.canRestoreCurrent &&
                                                environmentSwitchState.canRestorePreviousSelection
                                        val outcome = when {
                                            environmentSwitchState.canRestoreCurrent ->
                                                LinuxEnvironmentImporter.switchToCurrent(
                                                    appContext,
                                                    selectedDistribution,
                                                    backend,
                                                )
                                            environmentSwitchState.canRestorePreviousSelection -> {
                                                val previousDistribution =
                                                    environmentSwitchState.previousDistribution
                                                val previousBackend = environmentSwitchState.previousBackend
                                                if (previousDistribution == null || previousBackend == null) {
                                                    Result.failure<Unit>(IllegalStateException("previous environment unavailable"))
                                                } else {
                                                    LinuxEnvironmentSettingsRepository.selectBackend(
                                                        previousDistribution,
                                                        previousBackend,
                                                    )
                                                    LinuxEnvironmentSettingsRepository.select(previousDistribution)
                                                    Result.success(Unit)
                                                }
                                            }
                                            environmentSwitchState.canExitDirect ->
                                                LinuxEnvironmentImporter.switchToCurrent(
                                                    appContext,
                                                    selectedDistribution,
                                                    backend,
                                                )
                                            else -> LinuxEnvironmentImporter.switchToImported(
                                                appContext,
                                                selectedDistribution,
                                                backend,
                                            )
                                        }
                                        environmentSwitchState = LinuxEnvironmentImporter.switchState(
                                            appContext,
                                            selectedDistribution,
                                            backend,
                                        )
                                        status = installer.status()
                                        debianStatus = debianInstaller.status()
                                        profileReady = packageProfileUis.associate {
                                            it.target to profileInstallers.getValue(it.target).isReady()
                                        }
                                        apkAnalysisReady = apkAnalysisInstaller.isReady()
                                        androidBuildReady = androidBuildInstaller.isReady()
                                        androidNdkReady = androidNdkInstaller.isReady()
                                        resultMessage = outcome.fold(
                                            onSuccess = {
                                                context.getString(
                                                    when {
                                                        wasDirect && !restoringPreviousSelection ->
                                                            R.string.linux_direct_exit_success
                                                        switchToCurrent ->
                                                            R.string.linux_import_restored_current
                                                        else -> R.string.linux_import_switched_external
                                                    },
                                                )
                                            },
                                            onFailure = {
                                                context.getString(
                                                    R.string.linux_import_failed,
                                                    it.message ?: it.javaClass.simpleName,
                                                )
                                            },
                                        )
                                    }
                                }
                            },
                        )
                    },
                )
            }
        }
        item(key = "import-card") {
            Card(
                modifier = Modifier
                    .animateItem()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (!capabilities.root.isGranted) {
                    BasicComponent(
                        title = stringResource(R.string.linux_import_title),
                        summary = stringResource(R.string.linux_import_root_required),
                        endActions = {
                            TextButton(
                                text = stringResource(R.string.skills_request_root),
                                onClick = { RootAccess.request(appContext) },
                            )
                        },
                    )
                } else if (importCandidates.isEmpty()) {
                    BasicComponent(
                        title = stringResource(R.string.linux_import_title),
                        summary = stringResource(R.string.linux_import_empty) +
                            "\n" + RootDiagnostics.describe(),
                    )
                } else {
                    importCandidates.forEach { candidate ->
                        val importing = importingPackage == candidate.packageName
                        val directUsing = environmentSwitchState.activeDirect &&
                            environmentSwitchState.activeSourcePath == candidate.rootfsPath &&
                            selectedDistribution == candidate.distribution &&
                            backend == candidate.backend
                        val directSlotActive = environmentSwitchState.activeDirect &&
                            selectedDistribution == candidate.distribution &&
                            backend == candidate.backend
                        val sizeLabel = candidate.sizeBytes
                            ?.let { Formatter.formatShortFileSize(appContext, it) }
                            ?: stringResource(
                                if (measuringImportSizes) {
                                    R.string.linux_import_size_calculating
                                } else {
                                    R.string.linux_import_size_unavailable
                                },
                            )
                        BasicComponent(
                            title = "${candidate.appLabel} · ${candidate.distribution.displayName()}",
                            summary = stringResource(
                                if (candidate.directUseSupported) {
                                    R.string.linux_direct_candidate_summary
                                } else {
                                    R.string.linux_import_candidate_summary
                                },
                                sizeLabel,
                                candidate.rootfsPath,
                            ) + if (candidate.directUseSupported) {
                                ""
                            } else {
                                "\n${stringResource(R.string.linux_direct_requires_chroot)}"
                            },
                            endActions = {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (candidate.directUseSupported) {
                                        TextButton(
                                            text = stringResource(
                                                when {
                                                    busyTarget == InstallTarget.DIRECT &&
                                                        importingPackage == candidate.packageName ->
                                                        R.string.linux_direct_switching
                                                    directUsing -> R.string.linux_direct_active
                                                    else -> R.string.linux_direct_use
                                                },
                                            ),
                                            enabled = busyTarget == null && !directUsing,
                                            minWidth = 0.dp,
                                            minHeight = 32.dp,
                                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            onClick = {
                                                if (busyTarget == null && !directUsing) {
                                                    busyTarget = InstallTarget.DIRECT
                                                    importingPackage = candidate.packageName
                                                    resultMessage = null
                                                    launchInstallation {
                                                        val previousDistribution = selectedDistribution
                                                        val previousBackend = backend
                                                        val outcome = LinuxEnvironmentImporter.switchToDirect(
                                                            appContext,
                                                            candidate,
                                                            previousDistribution,
                                                            previousBackend,
                                                        )
                                                        if (outcome.isSuccess) {
                                                            LinuxEnvironmentSettingsRepository.selectBackend(
                                                                candidate.distribution,
                                                                candidate.backend,
                                                            )
                                                            LinuxEnvironmentSettingsRepository.select(candidate.distribution)
                                                        }
                                                        environmentSwitchState = LinuxEnvironmentImporter.switchState(
                                                            appContext,
                                                            candidate.distribution,
                                                            candidate.backend,
                                                        )
                                                        if (
                                                            candidate.distribution == selectedDistribution &&
                                                            candidate.backend == backend
                                                        ) {
                                                            status = installer.status()
                                                            debianStatus = debianInstaller.status()
                                                            profileReady = packageProfileUis.associate {
                                                                it.target to profileInstallers.getValue(it.target).isReady()
                                                            }
                                                            apkAnalysisReady = apkAnalysisInstaller.isReady()
                                                            androidBuildReady = androidBuildInstaller.isReady()
                                                            androidNdkReady = androidNdkInstaller.isReady()
                                                        }
                                                        importingPackage = null
                                                        resultMessage = outcome.fold(
                                                            onSuccess = {
                                                                context.getString(R.string.linux_direct_switch_success)
                                                            },
                                                            onFailure = {
                                                                context.getString(
                                                                    R.string.linux_import_failed,
                                                                    it.message ?: it.javaClass.simpleName,
                                                                )
                                                            },
                                                        )
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    TextButton(
                                        text = stringResource(
                                            when {
                                                importing || busyTarget == InstallTarget.DIRECT &&
                                                    importingPackage == candidate.packageName ->
                                                    R.string.linux_importing
                                                else -> R.string.linux_import_action
                                            },
                                        ),
                                        enabled = busyTarget == null && !importing && !directSlotActive,
                                        minWidth = 0.dp,
                                        minHeight = 32.dp,
                                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        onClick = {
                                            if (busyTarget == null && !importing && !directSlotActive) {
                                                busyTarget = InstallTarget.IMPORT
                                                importingPackage = candidate.packageName
                                                resultMessage = null
                                                launchInstallation {
                                                    val previousDistribution = selectedDistribution
                                                    val previousBackend = backend
                                                    val destination = LinuxEnvironmentPaths.rootfsDir(
                                                        appContext,
                                                        candidate.distribution,
                                                        candidate.backend,
                                                    )
                                                    val outcome = LinuxEnvironmentImporter.import(
                                                        appContext,
                                                        candidate,
                                                        destination,
                                                    )
                                                    if (outcome.isSuccess) {
                                                        LinuxEnvironmentImporter.rememberCurrentSelectionBeforeImport(
                                                            appContext,
                                                            previousDistribution,
                                                            previousBackend,
                                                        )
                                                        LinuxEnvironmentSettingsRepository.selectBackend(
                                                            candidate.distribution,
                                                            candidate.backend,
                                                        )
                                                        LinuxEnvironmentSettingsRepository.select(candidate.distribution)
                                                    }
                                                    environmentSwitchState = LinuxEnvironmentImporter.switchState(
                                                        appContext,
                                                        candidate.distribution,
                                                        candidate.backend,
                                                    )
                                                    if (
                                                        candidate.distribution == selectedDistribution &&
                                                        candidate.backend == backend
                                                    ) {
                                                        status = installer.status()
                                                        debianStatus = debianInstaller.status()
                                                        profileReady = packageProfileUis.associate {
                                                            it.target to profileInstallers.getValue(it.target).isReady()
                                                        }
                                                        apkAnalysisReady = apkAnalysisInstaller.isReady()
                                                        androidBuildReady = androidBuildInstaller.isReady()
                                                        androidNdkReady = androidNdkInstaller.isReady()
                                                    }
                                                    importingPackage = null
                                                    resultMessage = outcome.fold(
                                                        onSuccess = { context.getString(R.string.linux_import_success) },
                                                        onFailure = {
                                                            context.getString(
                                                                R.string.linux_import_failed,
                                                                it.message ?: it.javaClass.simpleName,
                                                            )
                                                        },
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }

        if (selectedToolsReady) {
            item(key = "optional-tools-title") {
                SmallTitle(stringResource(R.string.ui_optional_tools_3097d6), modifier = Modifier.animateItem())
            }
            item(key = "optional-tools-card") {
                Card(
                    modifier = Modifier
                        .animateItem()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    packageProfileUis.forEach { profileUi ->
                        val ready = profileReady[profileUi.target] == true
                        val summaryRes = if (selectedDistribution == LinuxDistribution.DEBIAN) {
                            profileUi.debianSummaryRes
                        } else {
                            profileUi.summaryRes
                        }
                        val readyRes = if (selectedDistribution == LinuxDistribution.DEBIAN) {
                            profileUi.debianReadyRes
                        } else {
                            profileUi.readyRes
                        }
                        val rowTitle = stringResource(profileUi.titleRes)
                        val rowSummary = if (busyTarget == profileUi.target) {
                            profileProgressSummary ?: stringResource(summaryRes)
                        } else if (ready) {
                            stringResource(readyRes)
                        } else {
                            stringResource(summaryRes)
                        }
                        val primaryText = when {
                            ready -> stringResource(R.string.linux_installed)
                            busyTarget == profileUi.target -> stringResource(R.string.linux_installing)
                            else -> stringResource(R.string.linux_install)
                        }
                        val primaryEnabled = !requiresRoot && busyTarget == null && !ready
                        val onPrimaryClick: () -> Unit = {
                            if (busyTarget == null && !ready) {
                                busyTarget = profileUi.target
                                resultMessage = null
                                val profileTitle = context.getString(profileUi.titleRes)
                                launchInstallation {
                                    val profileInstaller = profileInstallers.getValue(profileUi.target)
                                    val result = profileInstaller.install { update ->
                                        withContext(Dispatchers.Main.immediate) {
                                            profileProgressSummary = update.summary(context, profileTitle)
                                        }
                                    }
                                    profileReady = profileReady +
                                        (profileUi.target to profileInstaller.isReady())
                                    profileProgressSummary = null
                                    busyTarget = null
                                    resultMessage = result.toMessage(context, profileTitle)
                                }
                            }
                        }
                        BasicComponent(
                            title = rowTitle,
                            summary = rowSummary,
                            endActions = {
                                TextButton(
                                    text = primaryText,
                                    enabled = primaryEnabled,
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    onClick = onPrimaryClick,
                                )
                            },
                        )
                    }

                    val apkSummary = apkAnalysisProgress?.summary(context) ?: if (apkAnalysisReady) {
                        context.getString(R.string.linux_apk_tools_ready)
                    } else {
                        context.getString(R.string.linux_apk_tools_summary)
                    }
                    val apkButtonText = when {
                        apkAnalysisReady -> context.getString(R.string.linux_installed)
                        busyTarget == InstallTarget.APK_ANALYSIS -> context.getString(R.string.linux_installing)
                        else -> context.getString(R.string.linux_install)
                    }
                    val apkEnabled = busyTarget == null && !requiresRoot && !apkAnalysisReady
                    val onApkInstall: () -> Unit = {
                        if (busyTarget == null && !apkAnalysisReady) {
                            busyTarget = InstallTarget.APK_ANALYSIS
                            resultMessage = null
                            launchInstallation {
                                val result = apkAnalysisInstaller.install { update ->
                                    withContext(Dispatchers.Main.immediate) {
                                        apkAnalysisProgress = update
                                    }
                                }
                                apkAnalysisReady = apkAnalysisInstaller.isReady()
                                apkAnalysisProgress = null
                                busyTarget = null
                                resultMessage = result.toMessage(context)
                            }
                        }
                    }
                    BasicComponent(
                        title = stringResource(R.string.ui_apk_analysis_95ad17),
                        summary = apkSummary,
                        endActions = {
                            TextButton(
                                text = apkButtonText,
                                enabled = apkEnabled,
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = onApkInstall,
                            )
                        },
                    )

                    val androidBuildSupported = selectedDistribution == LinuxDistribution.DEBIAN
                    val androidBuildSummary = androidBuildProgress?.summary(context) ?: when {
                        !androidBuildSupported ->
                            context.getString(R.string.linux_android_build_debian_only_summary)
                        androidBuildReady ->
                            context.getString(R.string.linux_android_build_ready)
                        else ->
                            context.getString(R.string.linux_android_build_summary)
                    }
                    val androidBuildButtonText = when {
                        !androidBuildSupported -> context.getString(R.string.linux_debian_only)
                        androidBuildReady -> context.getString(R.string.linux_installed)
                        busyTarget == InstallTarget.ANDROID_BUILD ->
                            context.getString(R.string.linux_installing)
                        else -> context.getString(R.string.linux_install)
                    }
                    val androidBuildEnabled =
                        androidBuildSupported && busyTarget == null && !requiresRoot && !androidBuildReady
                    BasicComponent(
                        title = stringResource(R.string.linux_android_build_title),
                        summary = androidBuildSummary,
                        endActions = {
                            TextButton(
                                text = androidBuildButtonText,
                                enabled = androidBuildEnabled,
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = {
                                    if (androidBuildEnabled) {
                                        busyTarget = InstallTarget.ANDROID_BUILD
                                        resultMessage = null
                                        launchInstallation {
                                            val result = androidBuildInstaller.install { update ->
                                                withContext(Dispatchers.Main.immediate) {
                                                    androidBuildProgress = update
                                                }
                                            }
                                            androidBuildReady = androidBuildInstaller.isReady()
                                            androidNdkReady = androidNdkInstaller.isReady()
                                            androidBuildProgress = null
                                            busyTarget = null
                                            resultMessage = result.toMessage(context)
                                        }
                                    }
                                },
                            )
                        },
                    )

                    val ndkSupported = selectedDistribution == LinuxDistribution.DEBIAN
                    val ndkSummary = when {
                        androidNdkProgress != null -> stringResource(R.string.linux_android_ndk_installing)
                        !ndkSupported -> stringResource(R.string.linux_android_build_debian_only_summary)
                        androidNdkReady -> stringResource(
                            R.string.linux_android_ndk_ready,
                            LinuxAndroidNdkInstaller.NDK_VERSION,
                        )
                        !androidBuildReady -> stringResource(R.string.linux_android_ndk_build_required)
                        else -> stringResource(
                            R.string.linux_android_ndk_summary,
                            LinuxAndroidNdkInstaller.NDK_VERSION,
                        )
                    }
                    val ndkButtonText = when {
                        !ndkSupported -> stringResource(R.string.linux_debian_only)
                        androidNdkReady -> stringResource(R.string.linux_installed)
                        busyTarget == InstallTarget.ANDROID_NDK ->
                            stringResource(R.string.linux_android_ndk_installing)
                        !androidBuildReady -> stringResource(R.string.linux_android_ndk_build_required)
                        else -> stringResource(R.string.linux_install)
                    }
                    BasicComponent(
                        title = stringResource(R.string.linux_android_ndk_title),
                        summary = ndkSummary,
                        endActions = {
                            TextButton(
                                text = ndkButtonText,
                                enabled = ndkSupported && androidBuildReady && busyTarget == null &&
                                    !requiresRoot && !androidNdkReady,
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = {
                                    if (
                                        ndkSupported && androidBuildReady && busyTarget == null &&
                                        !requiresRoot && !androidNdkReady
                                    ) {
                                        busyTarget = InstallTarget.ANDROID_NDK
                                        resultMessage = null
                                        launchInstallation {
                                            val result = androidNdkInstaller.install { update ->
                                                withContext(Dispatchers.Main.immediate) {
                                                    androidNdkProgress = update
                                                }
                                            }
                                            androidNdkReady = androidNdkInstaller.isReady()
                                            resultMessage = result.toMessage(context)
                                        }
                                    }
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}

private fun Long.toReadableSize(context: Context): String = Formatter.formatShortFileSize(context, this)

private fun AlpineInstallProgress.summary(context: Context): String {
    val stageName = stage.displayName(context)
    if (stage != AlpineInstallStage.DOWNLOADING || totalBytes <= 0L) {
        return stageName
    }
    val percent = (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L)
    return context.getString(R.string.linux_progress_percent, stageName, percent)
}

private fun DebianInstallProgress.summary(context: Context): String {
    val stageName = stage.displayName(context)
    if (stage != DebianInstallStage.DOWNLOADING || totalBytes <= 0L) return stageName
    val percent = (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L)
    return context.getString(R.string.linux_progress_percent, stageName, percent)
}

private fun PackageProfileInstallProgress.summary(context: Context, profileTitle: String): String =
    when (stage) {
        PackageProfileInstallStage.CHECKING -> context.getString(R.string.linux_profile_stage_checking)
        PackageProfileInstallStage.DOWNLOADING -> if (totalBytes > 0L) {
            context.getString(
                R.string.linux_profile_stage_downloading_percent,
                profileTitle,
                (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L),
            )
        } else {
            context.getString(R.string.linux_profile_stage_downloading, profileTitle)
        }
        PackageProfileInstallStage.INSTALLING ->
            context.getString(R.string.linux_profile_stage_installing, profileTitle)
        PackageProfileInstallStage.COMPLETE -> context.getString(R.string.linux_profile_stage_complete)
    }

private fun ApkAnalysisInstallProgress.summary(context: Context): String {
    val stageName = stage.displayName(context)
    if (stage != ApkAnalysisInstallStage.DOWNLOADING || totalBytes <= 0L) {
        return stageName
    }
    val percent = (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L)
    val name = when (artifactName) {
        "jadx" -> "JADX"
        "apktool" -> "Apktool"
        "smali" -> "smali"
        "baksmali" -> "baksmali"
        else -> context.getString(R.string.linux_tool)
    }
    return context.getString(R.string.linux_tool_progress_percent, stageName, name, percent)
}

private fun AndroidBuildInstallProgress.summary(context: Context): String {
    val stageName = stage.displayName(context)
    if (stage != AndroidBuildInstallStage.DOWNLOADING || totalBytes <= 0L) return stageName
    val percent = (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L)
    val name = when (artifactName) {
        "android-cli-launcher" -> "Android CLI launcher"
        "android-cli" -> "Android CLI"
        else -> context.getString(R.string.linux_tool)
    }
    return context.getString(R.string.linux_tool_progress_percent, stageName, name, percent)
}

private fun AlpineInstallResult.toMessage(context: Context): String = when (this) {
    AlpineInstallResult.AlreadyReady -> context.getString(R.string.linux_already_ready)
    is AlpineInstallResult.BaseInstalled -> context.getString(R.string.linux_base_install_complete, version)
    is AlpineInstallResult.ToolsInstalled -> context.getString(R.string.linux_install_complete, version)
    AlpineInstallResult.BaseNotInstalled -> context.getString(R.string.linux_base_required)
    is AlpineInstallResult.UnsupportedAbi -> context.getString(R.string.linux_unsupported_abi, abi)
    AlpineInstallResult.RootUnavailable -> context.getString(R.string.linux_root_unavailable)
    AlpineInstallResult.BusyBoxUnavailable -> context.getString(R.string.linux_busybox_unavailable)
    AlpineInstallResult.EnvironmentUnavailable -> context.getString(R.string.linux_environment_unavailable)
    is AlpineInstallResult.Failed -> message ?: context.getString(R.string.linux_stage_failed, stage.displayName(context))
}

private fun DebianInstallResult.toMessage(context: Context): String = when (this) {
    DebianInstallResult.AlreadyReady -> context.getString(R.string.linux_debian_already_ready)
    is DebianInstallResult.BaseInstalled -> context.getString(R.string.linux_debian_base_install_complete, version)
    is DebianInstallResult.ToolsInstalled -> context.getString(R.string.linux_debian_install_complete, version)
    DebianInstallResult.BaseNotInstalled -> context.getString(R.string.linux_base_required)
    is DebianInstallResult.UnsupportedAbi -> context.getString(R.string.linux_unsupported_abi, abi)
    DebianInstallResult.RootUnavailable -> context.getString(R.string.linux_root_unavailable)
    DebianInstallResult.BusyBoxUnavailable -> context.getString(R.string.linux_busybox_unavailable)
    DebianInstallResult.EnvironmentUnavailable -> context.getString(R.string.linux_environment_unavailable)
    is DebianInstallResult.Failed -> message ?: context.getString(R.string.linux_stage_failed, stage.displayName(context))
}

private fun PackageProfileInstallResult.toMessage(
    context: Context,
    profileTitle: String,
): String = when (this) {
    PackageProfileInstallResult.AlreadyReady ->
        context.getString(R.string.linux_profile_already_ready, profileTitle)
    PackageProfileInstallResult.EnvironmentNotReady -> context.getString(R.string.linux_base_required)
    is PackageProfileInstallResult.DependencyMissing -> {
        val dependencyTitle = packageProfileUis
            .firstOrNull { it.profile.id == profileId }
            ?.let { context.getString(it.titleRes) }
            ?: profileId
        context.getString(R.string.linux_profile_dependency_missing, dependencyTitle)
    }
    PackageProfileInstallResult.Installed ->
        context.getString(R.string.linux_profile_installed, profileTitle)
    is PackageProfileInstallResult.Failed -> context.getString(
        R.string.linux_profile_stage_failed,
        PackageProfileInstallProgress(stage).summary(context, profileTitle),
    )
}

private fun ApkAnalysisInstallResult.toMessage(context: Context): String = when (this) {
    ApkAnalysisInstallResult.AlreadyReady -> context.getString(R.string.linux_apk_analysis_ready)
    ApkAnalysisInstallResult.EnvironmentNotReady -> context.getString(R.string.linux_base_required)
    is ApkAnalysisInstallResult.InsufficientSpace ->
        context.getString(
            R.string.linux_insufficient_space,
            requiredBytes.toReadableSize(context),
            availableBytes.toReadableSize(context),
        )
    ApkAnalysisInstallResult.Installed -> context.getString(R.string.linux_apk_analysis_installed)
    is ApkAnalysisInstallResult.Failed -> context.getString(R.string.linux_apk_stage_failed, stage.displayName(context))
}

private fun AndroidBuildInstallResult.toMessage(context: Context): String = when (this) {
    AndroidBuildInstallResult.AlreadyReady -> context.getString(R.string.linux_android_build_already_ready)
    AndroidBuildInstallResult.UnsupportedDistribution ->
        context.getString(R.string.linux_android_build_debian_only_summary)
    is AndroidBuildInstallResult.UnsupportedAbi -> context.getString(R.string.linux_unsupported_abi, abi)
    AndroidBuildInstallResult.EnvironmentNotReady -> context.getString(R.string.linux_base_required)
    is AndroidBuildInstallResult.InsufficientSpace ->
        context.getString(
            R.string.linux_insufficient_space,
            requiredBytes.toReadableSize(context),
            availableBytes.toReadableSize(context),
        )
    AndroidBuildInstallResult.Installed -> context.getString(R.string.linux_android_build_installed)
    is AndroidBuildInstallResult.Failed ->
        context.getString(R.string.linux_apk_stage_failed, stage.displayName(context))
}

private fun AndroidNdkInstallResult.toMessage(context: Context): String = when (this) {
    AndroidNdkInstallResult.AlreadyReady ->
        context.getString(R.string.linux_android_ndk_ready, LinuxAndroidNdkInstaller.NDK_VERSION)
    AndroidNdkInstallResult.UnsupportedDistribution ->
        context.getString(R.string.linux_android_build_debian_only_summary)
    is AndroidNdkInstallResult.UnsupportedAbi -> context.getString(R.string.linux_unsupported_abi, abi)
    AndroidNdkInstallResult.AndroidBuildToolsRequired ->
        context.getString(R.string.linux_android_ndk_build_required)
    is AndroidNdkInstallResult.InsufficientSpace ->
        context.getString(
            R.string.linux_insufficient_space,
            requiredBytes.toReadableSize(context),
            availableBytes.toReadableSize(context),
        )
    AndroidNdkInstallResult.Installed -> context.getString(R.string.linux_android_ndk_installed)
    is AndroidNdkInstallResult.Failed ->
        context.getString(
            R.string.linux_apk_stage_failed,
            when (stage) {
                AndroidNdkInstallStage.CHECKING -> context.getString(R.string.linux_apk_stage_checking)
                AndroidNdkInstallStage.INSTALLING -> context.getString(R.string.linux_android_ndk_installing)
                AndroidNdkInstallStage.VERIFYING -> context.getString(R.string.linux_android_ndk_verifying)
                AndroidNdkInstallStage.COMPLETE -> context.getString(R.string.linux_android_ndk_installed)
            },
        )
}

private fun AndroidBuildInstallStage.displayName(context: Context): String = context.getString(
    when (this) {
        AndroidBuildInstallStage.CHECKING -> R.string.linux_apk_stage_checking
        AndroidBuildInstallStage.DOWNLOADING -> R.string.linux_android_build_stage_downloading
        AndroidBuildInstallStage.INSTALLING_JAVA -> R.string.linux_apk_stage_installing_java
        AndroidBuildInstallStage.ACTIVATING -> R.string.linux_android_build_stage_activating
        AndroidBuildInstallStage.INSTALLING_SDK -> R.string.linux_android_build_stage_installing_sdk
        AndroidBuildInstallStage.VERIFYING -> R.string.linux_android_build_stage_verifying
        AndroidBuildInstallStage.COMPLETE -> R.string.linux_android_build_stage_complete
    },
)

private fun AlpineInstallStage.displayName(context: Context): String = context.getString(
    when (this) {
        AlpineInstallStage.CHECKING -> R.string.linux_stage_checking
        AlpineInstallStage.DOWNLOADING -> R.string.linux_stage_downloading
        AlpineInstallStage.EXTRACTING -> R.string.linux_stage_extracting
        AlpineInstallStage.INSTALLING_TOOLS -> R.string.linux_stage_installing_tools
        AlpineInstallStage.COMPLETE -> R.string.linux_stage_complete
    },
)

private fun DebianInstallStage.displayName(context: Context): String = context.getString(
    when (this) {
        DebianInstallStage.CHECKING -> R.string.linux_stage_checking
        DebianInstallStage.DOWNLOADING -> R.string.linux_stage_downloading
        DebianInstallStage.EXTRACTING -> R.string.linux_stage_extracting
        DebianInstallStage.INSTALLING_TOOLS -> R.string.linux_stage_installing_tools
        DebianInstallStage.COMPLETE -> R.string.linux_stage_complete
    },
)

private fun ApkAnalysisInstallStage.displayName(context: Context): String = context.getString(
    when (this) {
        ApkAnalysisInstallStage.CHECKING -> R.string.linux_apk_stage_checking
        ApkAnalysisInstallStage.DOWNLOADING -> R.string.linux_apk_stage_downloading
        ApkAnalysisInstallStage.PREPARING -> R.string.linux_apk_stage_preparing
        ApkAnalysisInstallStage.INSTALLING_JAVA -> R.string.linux_apk_stage_installing_java
        ApkAnalysisInstallStage.ACTIVATING -> R.string.linux_apk_stage_activating
        ApkAnalysisInstallStage.VERIFYING -> R.string.linux_apk_stage_verifying
        ApkAnalysisInstallStage.COMPLETE -> R.string.linux_apk_stage_complete
    },
)
