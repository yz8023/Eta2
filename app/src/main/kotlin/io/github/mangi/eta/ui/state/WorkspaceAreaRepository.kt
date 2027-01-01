package io.github.mangi.eta.ui.state

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.project.ProjectWorkingDirResolver
import io.github.mangi.eta.agent.terminal.ConversationWorkspace
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalPrivateStorage
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.repository.ExternalConversationRepository
import io.github.mangi.eta.data.repository.ProjectRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class WorkspaceAreaOption(
    val id: String,
    val title: String,
    val summary: String,
    val path: String,
    val requiresRoot: Boolean = false,
    val customLocationId: String? = null,
    val group: String = "",
)

internal object WorkspaceAreaRepository {
    suspend fun list(
        context: Context,
        conversationId: String?,
        activeProjectId: String?,
        awaitRoot: Boolean = true,
    ): List<WorkspaceAreaOption> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (awaitRoot) RootAccess.awaitOrRetryIfPreviouslyGranted(appContext)
        val executionContext = TerminalExecutionContext.capture(appContext)
        val conversationProjectId = conversationId
            ?.let { EtaDatabase.get(appContext).conversationDao().conversationProjectId(it) }
        val projectId = activeProjectId ?: conversationProjectId
        val project = projectId?.let { ProjectRepository.get(appContext, it) }
        val areas = mutableListOf<WorkspaceAreaOption>()
        val origin = conversationId?.let {
            ExternalConversationRepository.importedConversationOrigin(appContext, it)
        }

        origin?.let { sourceOrigin ->
            sourceOrigin.workspacePath?.let { originalPath ->
                areas += WorkspaceAreaOption(
                    id = "origin:${conversationId.orEmpty()}",
                    title = appContext.getString(
                        R.string.capability_workspace_original_area,
                        sourceOrigin.sourceLabel,
                    ),
                    summary = appContext.getString(R.string.capability_workspace_original_area_summary),
                    path = originalPath,
                    requiresRoot = true,
                )
            }
        }
        if (conversationId != null && origin != null && origin.workspacePath == null && RootAccess.isGranted) {
            val sourceDataRoot = origin.databasePath.substringBeforeLast("/databases/", "")
            if (sourceDataRoot.isNotBlank()) {
                val filesRoot = File(sourceDataRoot, "files")
                areas += WorkspaceAreaOption(
                    id = "origin-files:$conversationId",
                    title = appContext.getString(
                        R.string.capability_workspace_original_files_area,
                        origin.sourceLabel,
                    ),
                    summary = appContext.getString(R.string.capability_workspace_original_files_area_summary),
                    path = filesRoot.absolutePath,
                    requiresRoot = true,
                )
            }
        }

        project?.let { selectedProject ->
            val resolved = ProjectWorkingDirResolver.resolve(selectedProject, executionContext)
            val path = resolved?.androidCwd?.takeIf(String::isNotBlank)
                ?: resolved?.readableHostDir?.absolutePath
            if (path != null) {
                areas += WorkspaceAreaOption(
                    id = "project:${selectedProject.id}",
                    title = appContext.getString(
                        R.string.capability_workspace_project_area,
                        selectedProject.name,
                    ),
                    summary = appContext.getString(R.string.capability_workspace_project_area_summary),
                    path = path,
                    requiresRoot = path.startsWith("/data/") &&
                        !path.startsWith(appContext.filesDir.absolutePath),
                )
            }
        }

        if (conversationId != null) {
            val localPath = ConversationWorkspace.pathFor(executionContext, conversationId)
            if (localPath != null) {
                areas += WorkspaceAreaOption(
                    id = "conversation:$conversationId",
                    title = appContext.getString(R.string.capability_workspace_conversation_area),
                    summary = appContext.getString(R.string.capability_workspace_conversation_area_summary),
                    path = localPath,
                    requiresRoot = localPath.startsWith(TerminalRuntime.ROOT_WORKSPACE_PATH),
                )
            }
        }

        if (RootAccess.isGranted || executionContext.linuxBackend == LinuxExecutionBackend.CHROOT) {
            areas += WorkspaceAreaOption(
                id = "root-workspace",
                title = appContext.getString(R.string.capability_workspace_root_area),
                summary = appContext.getString(R.string.capability_workspace_root_area_summary),
                path = TerminalRuntime.ROOT_WORKSPACE_PATH,
                requiresRoot = true,
            )
        }

        val privatePath = TerminalPrivateStorage.workspace(appContext.filesDir).absolutePath
        areas += WorkspaceAreaOption(
            id = "eta-workspace",
            title = appContext.getString(R.string.capability_workspace_private),
            summary = appContext.getString(R.string.capability_workspace_private_summary),
            path = privatePath,
        )
        WorkspaceDirectoryRegistry.list(appContext).forEach { saved ->
            areas += WorkspaceAreaOption(
                id = "saved:${saved.id}",
                title = saved.name,
                summary = saved.path,
                path = saved.path,
                requiresRoot = saved.path.startsWith("/data/") &&
                    !saved.path.startsWith(appContext.filesDir.absolutePath),
                customLocationId = saved.id,
                group = saved.group,
            )
        }
        areas.distinctBy { it.path }
    }
}
