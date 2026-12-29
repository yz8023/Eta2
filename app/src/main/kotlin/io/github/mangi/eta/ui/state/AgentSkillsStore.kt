package io.github.mangi.eta.ui.state

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import java.io.File
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.skill.ExternalSkillImporter
import io.github.mangi.eta.agent.skill.ExternalSkillScanOutcome
import io.github.mangi.eta.agent.skill.SkillRuntime
import io.github.mangi.eta.ui.model.ExternalSkillAppUi
import io.github.mangi.eta.ui.model.AgentSkillsUiState
import io.github.mangi.eta.ui.model.SkillItemUi
import io.github.mangi.eta.ui.model.SkillNoticeUi
import io.github.mangi.eta.ui.model.SkillEditorUiState
import io.github.mangi.eta.ui.model.SkillReplacementUi
import io.github.mangi.eta.ui.model.canDeleteUserSkill
import io.github.mangi.eta.ui.model.displayTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

private const val BUILTIN_RESTORE_BUSY_ID = "__builtin_restore_all__"

/** Skills 管理页状态：列表、开关、删除与本地 ZIP 安装的二次确认流程。 */
internal class AgentSkillsStore(
    context: Context,
    private val scope: CoroutineScope,
    skillZipImportGateway: SkillZipImportGateway? = null,
) {
    private val appContext = context.applicationContext
    private val skillZipImportGateway = skillZipImportGateway ?: CoreSkillZipImportGateway(appContext)
    private var skillNoticeSequence = 0L
    private var pendingSkillZipUri: Uri? = null
    private var pendingSkillZipSha256: String? = null
    private val toggleMutex = Mutex()
    private val toggleGeneration = HashMap<String, Long>()
    private val toggleRevision = AtomicLong(0L)

    var skillsState by mutableStateOf(AgentSkillsUiState(isLoading = true))
        private set

    fun refreshSkills() {
        val startRevision = toggleRevision.get()
        scope.launch(Dispatchers.IO) {
            val entries = runCatching {
                SkillRuntime.createIndexService(appContext)
                    .listSkillsForManagement(forceRefresh = true)
            }.getOrElse {
                withContext(Dispatchers.Main) {
                    skillsState = skillsState.copy(
                        isLoading = false,
                        notice = skillsState.notice ?: newSkillNotice(
                            title = appContext.getString(R.string.state_unable_to_read_skills_599082),
                            message = appContext.getString(R.string.state_the_skill_list_is_temporarily_unavailable_please_try_29b0be),
                            isError = true,
                        ),
                    )
                }
                return@launch
            }
            val items = entries.map { entry ->
                val capabilities = buildList {
                    if (entry.hasScripts) add("scripts")
                    if (entry.hasReferences) add("references")
                    if (entry.hasAssets) add("assets")
                    if (entry.hasEvals) add("evals")
                }
                SkillItemUi(
                    id = entry.id,
                    name = entry.name,
                    displayName = entry.displayName,
                    description = entry.description,
                    source = entry.source,
                    enabled = entry.enabled,
                    installed = entry.installed,
                    capabilities = capabilities,
                    readable = entry.readable,
                )
            }
            withContext(Dispatchers.Main) {
                if (toggleRevision.get() != startRevision) {
                    refreshSkills()
                } else {
                    skillsState = skillsState.copy(skills = items, isLoading = false)
                }
            }
        }
    }

    fun toggleSkill(skillId: String, enabled: Boolean) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        val current = skillsState.skills.firstOrNull {
            it.id == skillId && it.installed && it.readable
        } ?: return
        if (current.enabled == enabled) return
        val generation = (toggleGeneration[skillId] ?: 0L) + 1L
        toggleGeneration[skillId] = generation
        toggleRevision.incrementAndGet()
        skillsState = skillsState.copy(
            skills = skillsState.skills.map { item ->
                if (item.id == skillId) item.copy(enabled = enabled) else item
            },
        )
        scope.launch(Dispatchers.Main.immediate) {
            toggleMutex.withLock {
                val succeeded = withContext(Dispatchers.IO) {
                    runCatching {
                        SkillRuntime.createIndexService(appContext).setSkillEnabled(skillId, enabled)
                    }.isSuccess
                }
                if (!succeeded && toggleGeneration[skillId] == generation) {
                    skillsState = skillsState.copy(
                        skills = skillsState.skills.map { item ->
                            if (item.id == skillId) item.copy(enabled = !enabled) else item
                        },
                        notice = newSkillNotice(
                            title = appContext.getString(R.string.state_unable_to_update_skills_04e56c),
                            message = appContext.getString(R.string.state_the_skill_switch_has_not_changed_please_try_again_la_fa262f),
                            isError = true,
                        ),
                    )
                    refreshSkills()
                }
            }
        }
    }

    fun exportSkillZip(skillId: String, destinationUriValue: String) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        val uri = runCatching { Uri.parse(destinationUriValue) }.getOrNull()
            ?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
        val skill = skillsState.skills.firstOrNull { it.id == skillId && it.installed && it.readable }
        if (uri == null || skill == null) {
            skillsState = skillsState.copy(
                notice = newSkillNotice(
                    title = appContext.getString(R.string.skills_export_failed),
                    message = appContext.getString(R.string.skills_export_unavailable),
                    isError = true,
                ),
            )
            return
        }
        skillsState = skillsState.copy(busySkillId = skillId, notice = null)
        scope.launch(Dispatchers.IO) {
            var temporary: File? = null
            val result = runCatching {
                val archive = File.createTempFile("eta-skill-export-", ".zip", appContext.cacheDir)
                temporary = archive
                archive.outputStream().use { output ->
                    SkillRuntime.createIndexService(appContext).exportSkillArchive(skillId, output)
                }
                val output = appContext.contentResolver.openOutputStream(uri, "wt")
                    ?: throw java.io.IOException("导出目标不可写")
                output.use { target ->
                    archive.inputStream().use { input -> input.copyTo(target, DEFAULT_BUFFER_SIZE * 8) }
                }
            }
            temporary?.delete()
            withContext(Dispatchers.Main) {
                skillsState = skillsState.copy(
                    busySkillId = null,
                    notice = if (result.isSuccess) {
                        newSkillNotice(
                            title = appContext.getString(R.string.skills_exported),
                            message = appContext.getString(R.string.skills_exported_summary, skill.displayTitle),
                            isError = false,
                        )
                    } else {
                        newSkillNotice(
                            title = appContext.getString(R.string.skills_export_failed),
                            message = appContext.getString(R.string.skills_export_failed_summary),
                            isError = true,
                        )
                    },
                )
            }
        }
    }

    fun openSkillEditor(skillId: String) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        val skill = skillsState.skills.firstOrNull { it.id == skillId && it.installed && it.readable } ?: return
        skillsState = skillsState.copy(
            editor = SkillEditorUiState(
                id = skill.id,
                displayTitle = skill.displayTitle,
                source = skill.source,
                isLoading = true,
            ),
            notice = null,
        )
        scope.launch(Dispatchers.IO) {
            val content = runCatching {
                SkillRuntime.createIndexService(appContext).readSkillMarkdown(skillId)
            }
            withContext(Dispatchers.Main) {
                if (skillsState.editor?.id != skillId) return@withContext
                skillsState = skillsState.copy(
                    editor = content.fold(
                        onSuccess = { markdown ->
                            skillsState.editor?.copy(
                                content = markdown,
                                savedContent = markdown,
                                isLoading = false,
                            )
                        },
                        onFailure = {
                            null
                        },
                    ),
                    notice = if (content.isSuccess) null else newSkillNotice(
                        title = appContext.getString(R.string.skills_editor_load_failed),
                        message = appContext.getString(R.string.skills_editor_load_failed_summary),
                        isError = true,
                    ),
                )
            }
        }
    }

    fun updateSkillEditorDraft(content: String) {
        val editor = skillsState.editor ?: return
        if (editor.isLoading || editor.isSaving) return
        skillsState = skillsState.copy(editor = editor.copy(content = content, notice = null))
    }

    fun saveSkillEditor() {
        val editor = skillsState.editor ?: return
        if (editor.isLoading || editor.isSaving || skillsState.isImporting || skillsState.busySkillId != null) return
        skillsState = skillsState.copy(editor = editor.copy(isSaving = true, notice = null), notice = null)
        scope.launch(Dispatchers.IO) {
            val saved = runCatching {
                SkillRuntime.createIndexService(appContext)
                    .updateSkillMarkdown(editor.id, editor.content)
            }
            withContext(Dispatchers.Main) {
                if (skillsState.editor?.id != editor.id) return@withContext
                skillsState = skillsState.copy(
                    editor = if (saved.isSuccess) null else editor.copy(
                        isSaving = false,
                        notice = saved.exceptionOrNull()?.message
                            ?: appContext.getString(R.string.skills_editor_save_failed_summary),
                    ),
                    notice = saved.fold(
                        onSuccess = {
                            newSkillNotice(
                                title = appContext.getString(R.string.skills_editor_saved),
                                message = if (editor.source == "builtin") {
                                    appContext.getString(R.string.skills_editor_builtin_saved, editor.displayTitle)
                                } else {
                                    appContext.getString(R.string.skills_editor_saved_summary, editor.displayTitle)
                                },
                                isError = false,
                            )
                        },
                        onFailure = {
                            newSkillNotice(
                                title = appContext.getString(R.string.skills_editor_save_failed),
                                message = it.message ?: appContext.getString(R.string.skills_editor_save_failed_summary),
                                isError = true,
                            )
                        },
                    ),
                )
            }
            if (saved.isSuccess) refreshSkills()
        }
    }

    fun cancelSkillEditor() {
        if (skillsState.editor?.isSaving == true) return
        skillsState = skillsState.copy(editor = null)
    }

    fun setAllSkillsEnabled(enabled: Boolean) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        val targets = skillsState.skills.filter { it.installed }
        if (targets.isEmpty()) return
        skillsState = skillsState.copy(
            skills = skillsState.skills.map { item ->
                if (item.installed) item.copy(enabled = enabled) else item
            },
            notice = null,
        )
        scope.launch(Dispatchers.IO) {
            val index = SkillRuntime.createIndexService(appContext)
            val failed = targets.count { skill ->
                runCatching { index.setSkillEnabled(skill.id, enabled) }.isFailure
            }
            withContext(Dispatchers.Main) {
                refreshSkills()
                if (failed > 0) {
                    skillsState = skillsState.copy(
                        notice = newSkillNotice(
                            title = appContext.getString(R.string.state_unable_to_update_skills_04e56c),
                            message = appContext.getString(R.string.skills_toggle_all_failed_summary, failed),
                            isError = true,
                        ),
                    )
                }
            }
        }
    }

    fun deleteAllUserSkills() {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        val targets = skillsState.skills.filter { it.canDeleteUserSkill }
        if (targets.isEmpty()) return
        skillsState = skillsState.copy(busySkillId = targets.first().id, notice = null)
        scope.launch(Dispatchers.IO) {
            val index = SkillRuntime.createIndexService(appContext)
            val failed = targets.count { skill ->
                runCatching { index.deleteSkill(skill.id) }.getOrDefault(false).not()
            }
            withContext(Dispatchers.Main) {
                skillsState = skillsState.copy(busySkillId = null)
                refreshSkills()
                if (failed > 0) {
                    skillsState = skillsState.copy(
                        notice = newSkillNotice(
                            title = appContext.getString(R.string.state_unable_to_delete_skill_1583c9),
                            message = appContext.getString(R.string.skills_delete_all_failed_summary, failed),
                            isError = true,
                        ),
                    )
                } else {
                    skillsState = skillsState.copy(
                        notice = newSkillNotice(
                            title = appContext.getString(R.string.state_skill_has_been_deleted_34c29b),
                            message = appContext.getString(R.string.skills_delete_all_success_summary, targets.size),
                            isError = false,
                        ),
                    )
                }
            }
        }
    }

    fun deleteSkill(skillId: String) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        val skill = skillsState.skills.firstOrNull { it.id == skillId }
            ?.takeIf { it.installed }
            ?: return
        val skillName = skill.displayTitle.safeSkillDisplayName()
        skillsState = skillsState.copy(busySkillId = skillId, notice = null)
        scope.launch(Dispatchers.IO) {
            val succeeded = runCatching {
                SkillRuntime.createIndexService(appContext).deleteSkill(skillId)
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                skillsState = skillsState.copy(
                    busySkillId = null,
                    notice = if (succeeded) {
                        newSkillNotice(
                            title = appContext.getString(R.string.state_skill_has_been_deleted_34c29b),
                            message = appContext.getString(R.string.skill_deleted_message, skillName),
                            isError = false,
                        )
                    } else {
                        newSkillNotice(
                            title = appContext.getString(R.string.state_unable_to_delete_skill_1583c9),
                            message = appContext.getString(R.string.state_deletion_is_not_complete_eta_will_try_to_recover_whe_c4297e),
                            isError = true,
                        )
                    },
                )
            }
            refreshSkills()
        }
    }

    fun importSkillZip(uriValue: String) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        val uri = runCatching { Uri.parse(uriValue) }.getOrNull()
            ?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
        if (uri == null) {
            skillsState = skillsState.copy(
                notice = newSkillNotice(
                    title = appContext.getString(R.string.state_unable_to_read_skill_pack_a53563),
                    message = appContext.getString(R.string.state_please_select_the_zip_file_provided_by_the_system_fi_fea145),
                    isError = true,
                ),
            )
            return
        }
        pendingSkillZipUri = uri
        pendingSkillZipSha256 = null
        launchSkillZipImport(
            uri = uri,
            replaceUserSkill = false,
            expectedReplacementId = null,
            expectedArchiveSha256 = null,
        )
    }

    fun requestRootAndRescan() {
        if (skillsState.isRequestingRoot) return
        skillsState = skillsState.copy(isRequestingRoot = true, externalRootRequired = false, notice = null)
        val probe = RootAccess.request(appContext)
        scope.launch {
            try {
                // 授权弹窗可能停留很久；等待探测结束再扫描，避免在用户点允许之前就判定失败。
                withTimeoutOrNull(30_000L) { probe.join() }
                delay(250L)
                scanExternalSkills(null)
            } finally {
                skillsState = skillsState.copy(isRequestingRoot = false)
            }
        }
    }

    fun scanExternalSkills(packageName: String?) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        skillsState = skillsState.copy(
            isScanningExternal = true,
            externalRootRequired = false,
            notice = null,
        )
        scope.launch(Dispatchers.IO) {
            val outcome = ExternalSkillImporter.scan(appContext, packageName)
            withContext(Dispatchers.Main) {
                skillsState = when (outcome) {
                    is ExternalSkillScanOutcome.Success -> skillsState.copy(
                        isScanningExternal = false,
                        externalRootRequired = false,
                        externalApps = outcome.apps.map { app ->
                            ExternalSkillAppUi(
                                packageName = app.packageName,
                                appLabel = app.appLabel,
                                skillCount = app.skillDirectories.size,
                                skillNames = app.skillNames,
                            )
                        },
                    )
                    is ExternalSkillScanOutcome.NoApps -> skillsState.copy(
                        isScanningExternal = false,
                        externalRootRequired = false,
                        externalApps = emptyList(),
                        notice = newSkillNotice(
                            title = appContext.getString(R.string.skills_external_not_found),
                            message = outcome.detail,
                            isError = false,
                        ),
                    )
                    is ExternalSkillScanOutcome.RootRequired -> skillsState.copy(
                        isScanningExternal = false,
                        externalRootRequired = true,
                        externalApps = emptyList(),
                        notice = newSkillNotice(
                            title = appContext.getString(R.string.skills_external_root_required),
                            message = listOfNotNull(
                                appContext.getString(R.string.skills_external_scan_failed_summary),
                                outcome.detail,
                            ).filter(String::isNotBlank).joinToString("\n"),
                            isError = true,
                        ),
                    )
                    is ExternalSkillScanOutcome.Failed -> skillsState.copy(
                        isScanningExternal = false,
                        notice = newSkillNotice(
                            title = appContext.getString(R.string.skills_external_scan_failed),
                            message = listOfNotNull(
                                appContext.getString(R.string.skills_external_scan_failed_summary),
                                outcome.message,
                            ).filter(String::isNotBlank).joinToString("\n"),
                            isError = true,
                        ),
                    )
                }
            }
        }
    }

    fun importExternalSkills(packageName: String) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        skillsState = skillsState.copy(isImporting = true, notice = null)
        scope.launch(Dispatchers.IO) {
            val result = ExternalSkillImporter.import(appContext, packageName)
            withContext(Dispatchers.Main) {
                skillsState = skillsState.copy(
                    isImporting = false,
                    notice = result.fold(
                        onSuccess = { imported ->
                            newSkillNotice(
                                title = appContext.getString(R.string.skills_external_imported),
                                message = appContext.getString(
                                    R.string.skills_external_imported_summary,
                                    imported.imported.size,
                                    imported.skipped.size,
                                ),
                                isError = false,
                            )
                        },
                        onFailure = {
                            newSkillNotice(
                                title = appContext.getString(R.string.skills_external_import_failed),
                                message = appContext.getString(R.string.skills_external_import_failed_summary),
                                isError = true,
                            )
                        },
                    ),
                )
                if (result.isSuccess) refreshSkills()
            }
        }
    }

    fun confirmSkillZipReplacement() {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        val uri = pendingSkillZipUri
        if (uri == null) {
            pendingSkillZipSha256 = null
            skillsState = skillsState.copy(
                replacement = null,
                notice = newSkillNotice(
                    title = appContext.getString(R.string.state_unable_to_continue_installation_136d7c),
                    message = appContext.getString(R.string.state_skill_pack_is_no_longer_available_please_select_the__7cdfb4),
                    isError = true,
                ),
            )
            return
        }
        val replacementId = skillsState.replacement?.id
        val archiveSha256 = pendingSkillZipSha256
        if (replacementId == null || archiveSha256 == null) {
            pendingSkillZipUri = null
            pendingSkillZipSha256 = null
            skillsState = skillsState.copy(
                replacement = null,
                notice = newSkillNotice(
                    title = appContext.getString(R.string.state_unable_to_continue_installation_136d7c),
                    message = appContext.getString(R.string.state_replacement_confirmation_has_expired_please_select_t_fce9f2),
                    isError = true,
                ),
            )
            return
        }
        launchSkillZipImport(
            uri = uri,
            replaceUserSkill = true,
            expectedReplacementId = replacementId,
            expectedArchiveSha256 = archiveSha256,
        )
    }

    fun cancelSkillZipReplacement() {
        if (skillsState.isImporting) return
        pendingSkillZipUri = null
        pendingSkillZipSha256 = null
        skillsState = skillsState.copy(replacement = null)
    }

    private fun launchSkillZipImport(
        uri: Uri,
        replaceUserSkill: Boolean,
        expectedReplacementId: String?,
        expectedArchiveSha256: String?,
    ) {
        skillsState = skillsState.copy(
            isImporting = true,
            replacement = null,
            notice = null,
        )
        scope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                skillZipImportGateway.installLocalZip(
                    openStream = {
                        appContext.contentResolver.openInputStream(uri)
                            ?: error(appContext.getString(R.string.state_ui_unable_to_open_selection_9f0004))
                    },
                    replaceUserSkill = replaceUserSkill,
                    expectedReplacementId = expectedReplacementId,
                    expectedArchiveSha256 = expectedArchiveSha256,
                )
            }.getOrElse {
                SkillZipImportOutcome.Failure(SkillZipImportOutcome.FailureCode.READ_FAILED)
            }
            withContext(Dispatchers.Main) {
                applySkillZipImportOutcome(outcome)
            }
        }
    }

    private fun applySkillZipImportOutcome(outcome: SkillZipImportOutcome) {
        when (outcome) {
            is SkillZipImportOutcome.Success -> {
                val installed = outcome.skills.singleOrNull()
                pendingSkillZipUri = null
                pendingSkillZipSha256 = null
                skillsState = skillsState.copy(
                    isImporting = false,
                    replacement = null,
                    notice = if (installed == null) {
                        skillZipFailureNotice(SkillZipImportOutcome.FailureCode.MULTIPLE_SKILLS)
                    } else {
                        newSkillNotice(
                            title = appContext.getString(R.string.state_skill_installed_b07e54),
                            message = appContext.getString(
                                R.string.skill_enabled_message,
                                installed.name.safeSkillDisplayName(),
                            ),
                            isError = false,
                        )
                    },
                )
                if (installed != null) refreshSkills()
            }

            is SkillZipImportOutcome.Conflict -> {
                val conflict = outcome.skills.singleOrNull()
                val archiveSha256 = outcome.archiveSha256
                if (
                    conflict != null &&
                    conflict.source == "user" &&
                    conflict.replaceAllowed &&
                    archiveSha256 != null
                ) {
                    val existingName = skillsState.skills
                        .firstOrNull { it.id == conflict.id && it.installed }
                        ?.name
                        .orEmpty()
                        .ifBlank { conflict.name }
                    pendingSkillZipSha256 = archiveSha256
                    skillsState = skillsState.copy(
                        isImporting = false,
                        replacement = SkillReplacementUi(
                            id = conflict.id,
                            name = existingName.safeSkillDisplayName(),
                        ),
                        notice = null,
                    )
                } else {
                    pendingSkillZipUri = null
                    pendingSkillZipSha256 = null
                    skillsState = skillsState.copy(
                        isImporting = false,
                        replacement = null,
                        notice = skillZipFailureNotice(
                            if (conflict?.source == "builtin") {
                                SkillZipImportOutcome.FailureCode.BUILTIN_CONFLICT
                            } else if (conflict != null && conflict.replaceAllowed) {
                                SkillZipImportOutcome.FailureCode.PACKAGE_CHANGED
                            } else if (conflict != null && !conflict.replaceAllowed) {
                                SkillZipImportOutcome.FailureCode.TARGET_NOT_REPLACEABLE
                            } else {
                                SkillZipImportOutcome.FailureCode.MULTIPLE_SKILLS
                            },
                        ),
                    )
                }
            }

            is SkillZipImportOutcome.Failure -> {
                pendingSkillZipUri = null
                pendingSkillZipSha256 = null
                skillsState = skillsState.copy(
                    isImporting = false,
                    replacement = null,
                    notice = skillZipFailureNotice(outcome.code),
                )
                if (outcome.code == SkillZipImportOutcome.FailureCode.RECOVERY_REQUIRED) {
                    refreshSkills()
                }
            }
        }
    }

    private fun skillZipFailureNotice(code: SkillZipImportOutcome.FailureCode): SkillNoticeUi {
        val message = when (code) {
            SkillZipImportOutcome.FailureCode.INVALID_ARCHIVE -> appContext.getString(R.string.state_ui_the_selected_file_is_not_a_valid_zip_package_bff052)
            SkillZipImportOutcome.FailureCode.ARCHIVE_LIMIT_EXCEEDED -> appContext.getString(R.string.state_ui_the_skill_pack_exceeds_the_safe_size_or_file_num_42e151)
            SkillZipImportOutcome.FailureCode.UNSAFE_ARCHIVE -> appContext.getString(R.string.state_ui_the_skill_pack_contains_an_unsafe_file_path_and__d8cfc0)
            SkillZipImportOutcome.FailureCode.NO_SKILL -> appContext.getString(R.string.state_ui_skill_md_not_found_in_zip_a57975)
            SkillZipImportOutcome.FailureCode.MULTIPLE_SKILLS -> appContext.getString(R.string.state_ui_the_local_zip_must_contain_only_one_skill_b89daf)
            SkillZipImportOutcome.FailureCode.INVALID_SKILL -> appContext.getString(R.string.state_ui_skill_md_is_missing_required_information_or_is_i_debe6e)
            SkillZipImportOutcome.FailureCode.PACKAGE_CHANGED -> appContext.getString(R.string.state_ui_the_zip_content_has_changed_please_reselect_and__ab8b12)
            SkillZipImportOutcome.FailureCode.BUILTIN_CONFLICT -> appContext.getString(R.string.state_ui_built_in_skills_with_the_same_name_are_protected_446ad3)
            SkillZipImportOutcome.FailureCode.TARGET_NOT_REPLACEABLE ->
                appContext.getString(R.string.state_ui_the_target_with_the_same_name_is_not_a_user_skil_00474b)
            SkillZipImportOutcome.FailureCode.READ_FAILED -> appContext.getString(R.string.state_ui_the_selected_file_cannot_be_read_please_select_a_7265b9)
            SkillZipImportOutcome.FailureCode.STORAGE_FAILED -> appContext.getString(R.string.state_ui_unable_to_save_skills_original_skills_have_been__9d4748)
            SkillZipImportOutcome.FailureCode.RECOVERY_REQUIRED ->
                appContext.getString(R.string.state_ui_the_installation_failed_and_automatic_recovery_d_0d9e01)
        }
        return newSkillNotice(
            title = appContext.getString(R.string.state_unable_to_install_skill_0ec70b),
            message = message,
            isError = true,
        )
    }

    fun reinstallBuiltin(skillId: String) {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        skillsState = skillsState.copy(busySkillId = skillId)
        scope.launch(Dispatchers.IO) {
            val succeeded = runCatching {
                SkillRuntime.createIndexService(appContext).installBuiltinSkill(skillId)
            }.isSuccess
            withContext(Dispatchers.Main) {
                skillsState = skillsState.copy(
                    busySkillId = null,
                    notice = if (succeeded) {
                        skillsState.notice
                    } else {
                        newSkillNotice(
                            title = appContext.getString(R.string.state_unable_to_restore_skills_6b3d23),
                            message = appContext.getString(R.string.state_the_built_in_skills_have_not_changed_please_try_agai_34e5e3),
                            isError = true,
                        )
                    },
                )
            }
            if (succeeded) refreshSkills()
        }
    }

    /** 一键恢复全部内置 Skills：重新落盘并重新启用所有内置条目。 */
    fun reinstallAllBuiltins() {
        if (skillsState.isImporting || skillsState.busySkillId != null) return
        skillsState = skillsState.copy(busySkillId = BUILTIN_RESTORE_BUSY_ID)
        scope.launch(Dispatchers.IO) {
            val service = SkillRuntime.createIndexService(appContext)
            val builtinIds = runCatching {
                service.listSkillsForManagement(forceRefresh = true)
                    .filter { it.source == io.github.mangi.eta.agent.skill.BUILTIN_SKILL_SOURCE }
                    .map { it.id }
                    .distinct()
            }.getOrDefault(emptyList())
            val restored = builtinIds.count { id ->
                runCatching { service.installBuiltinSkill(id) }.isSuccess
            }
            withContext(Dispatchers.Main) {
                skillsState = skillsState.copy(
                    busySkillId = null,
                    notice = newSkillNotice(
                        title = appContext.getString(
                            if (restored > 0) {
                                R.string.skills_restore_defaults_done
                            } else {
                                R.string.skills_restore_defaults_failed
                            },
                        ),
                        message = if (restored > 0) {
                            appContext.getString(R.string.skills_restore_defaults_done_summary, restored)
                        } else {
                            appContext.getString(R.string.state_the_built_in_skills_have_not_changed_please_try_agai_34e5e3)
                        },
                        isError = restored == 0,
                    ),
                )
            }
            if (restored > 0) refreshSkills()
        }
    }

    fun dismissSkillNotice() {
        skillsState = skillsState.copy(notice = null)
    }

    private fun newSkillNotice(
        title: String,
        message: String,
        isError: Boolean,
    ): SkillNoticeUi = SkillNoticeUi(
        id = ++skillNoticeSequence,
        title = title,
        message = message,
        isError = isError,
    )

    private fun String.safeSkillDisplayName(): String =
        lineSequence().firstOrNull().orEmpty().trim().ifBlank { appContext.getString(R.string.state_ui_unnamed_skill_a58008) }.take(80)
}
