package io.github.mangi.eta.ui.components.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.modulebuilder.XposedModuleTaskPrompt
import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import io.github.mangi.eta.config.AgentAuthorizationMode
import io.github.mangi.eta.config.AgentCollaborationMode
import io.github.mangi.eta.config.AgentGoalStatus
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.repository.SpeechSettingsRepository
import io.github.mangi.eta.ui.markdown.EditorialLineHeightStyle
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.state.ComposerTextAttachmentStore
import io.github.mangi.eta.ui.components.SpeechDictationButton
import io.github.mangi.eta.ui.components.SpeechInputFeedback
import io.github.mangi.eta.ui.components.rememberSpeechInput
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPress
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Layers
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Send
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.LocalRoleplayChat
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.model.SkillItemUi
import io.github.mangi.eta.ui.model.displayTitle
import io.github.mangi.eta.ui.components.TopLayer
import io.github.mangi.eta.ui.components.color
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.label
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SendButtonVisualSize = 32.dp
private val StopIconSize = 13.dp

/**
 * 主操作行仅保留附件、执行模式、统计、听写和发送；授权、云图、Skills 与推理设置从加号菜单进入。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentChatInputBar(
    input: String,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    showContextUsage: Boolean,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    authorizationMode: AgentAuthorizationMode,
    onAuthorizationModeChange: (AgentAuthorizationMode) -> Unit,
    collaborationMode: AgentCollaborationMode,
    goalObjective: String,
    goalCheckpoint: String,
    goalStatus: AgentGoalStatus,
    onCollaborationModeChange: (AgentCollaborationMode) -> Unit,
    onGoalEdit: (String, String) -> Unit,
    onGoalComplete: () -> Unit,
    selectedKnowledgeMemoryTitles: List<String>,
    onClearKnowledgeMemorySelection: () -> Unit,
    onOpenConversationGraph: () -> Unit,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    conversationId: String? = null,
    activeProjectId: String? = null,
    queuedMessages: List<QueuedMessageUi> = emptyList(),
    inputSyncVersion: Int = 0,
    focusInputOnSync: Boolean = true,
    isEditingMessage: Boolean,
    editHasLaterTurns: Boolean,
    preserveFollowingMessages: Boolean,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    availableSkills: List<SkillItemUi> = emptyList(),
    selectedSkillIds: List<String> = emptyList(),
    onApplySkillSelection: (List<String>) -> Unit = {},
    onRemoveSelectedSkill: (String) -> Unit = {},
    onClearSelectedSkills: () -> Unit = {},
    onOpenSkills: () -> Unit = {},
    onCompactContext: () -> Unit,
    canCompactContext: Boolean,
    onSubmit: (String) -> Unit,
    onInterruptAndSubmit: (String) -> Unit = onSubmit,
    canContinueLastTurn: Boolean = false,
    onContinueLastTurn: (() -> Unit)? = null,
    onSteerQueuedMessage: (String) -> Unit = {},
    onRecallQueuedMessage: (String, String) -> Unit = { _, _ -> },
    onRemoveQueuedMessage: (String) -> Unit = {},
    onStop: () -> Unit,
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onAttachApp: (AgentFileReference) -> Unit,
    onAttachTextFile: (AgentFileReference) -> Unit = onAttachApp,
    onRemoveFileReference: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    glassBackdrop: Backdrop? = null,
    placeholderOverride: String? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val hapticFeedback = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val coroutineScope = rememberCoroutineScope()
    val textFieldState = rememberTextFieldState(initialText = input)
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsStateWithLifecycle(initialValue = null)
    val recognitionEnabled = speechSettings?.recognitionEnabled == true
    val dictation = rememberSpeechInput(
        onHoldResult = { recognized ->
            val spoken = recognized.trim()
            if (spoken.isEmpty()) return@rememberSpeechInput
            val draft = textFieldState.text.toString()
            val toSubmit = if (draft.isBlank()) {
                spoken
            } else {
                textFieldState.edit {
                    val range = selection
                    replace(range.min, range.max, spoken)
                    selection = TextRange(range.min + spoken.length)
                }
                textFieldState.text.toString().trim()
            }
            textFieldState.clearText()
            onSubmit(toSubmit)
        },
        onResult = { recognized ->
            textFieldState.edit {
                val range = selection
                replace(range.min, range.max, recognized)
                selection = TextRange(range.min + recognized.length)
            }
        },
    )
    val dictationState by dictation.state.collectAsStateWithLifecycle()
    var holdCancelling by remember { mutableStateOf(false) }
    var showGoalEditor by rememberSaveable { mutableStateOf(false) }
    var showChatOptions by rememberSaveable { mutableStateOf(false) }
    var moduleDraftFocusVersion by remember { mutableIntStateOf(0) }
    var savingLongTextAsFile by remember { mutableStateOf(false) }
    var longTextFileError by remember { mutableStateOf(false) }
    val isHoldingSpeech =
        dictationState.active && dictationState.holdToTalk &&
            dictationState.phase != io.github.mangi.eta.agent.voice.ui.EtaSpeechPhase.RECOGNIZING
    LaunchedEffect(isHoldingSpeech) {
        if (!isHoldingSpeech) holdCancelling = false
    }
    LaunchedEffect(isEditingMessage, recognitionEnabled) { dictation.cancel() }
    var wasEditingMessage by remember { mutableStateOf(isEditingMessage) }
    var syncedVersion by remember { mutableIntStateOf(inputSyncVersion) }
    val canSend = textFieldState.text.isNotBlank() ||
        pendingImages.isNotEmpty() ||
        pendingFileReferences.isNotEmpty()

    LaunchedEffect(isEditingMessage, inputSyncVersion) {
        // 编辑态与排队消息撤回由外部业务状态驱动；普通输入只保留在本地，避免每个字符把聊天舞台
        // 的消息流、滚动和 Markdown 一起带入重组。
        val versionChanged = inputSyncVersion != syncedVersion
        if (isEditingMessage || wasEditingMessage || versionChanged) {
            textFieldState.setTextAndPlaceCursorAtEnd(input)
        }
        if (isEditingMessage || (versionChanged && input.isNotEmpty() && focusInputOnSync)) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        wasEditingMessage = isEditingMessage
        syncedVersion = inputSyncVersion
    }
    LaunchedEffect(moduleDraftFocusVersion) {
        if (moduleDraftFocusVersion > 0) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth(),
    ) {
        if (recognitionEnabled) SpeechInputFeedback(dictation, holdCancelling = holdCancelling)
        AnimatedVisibility(
            visible = queuedMessages.isNotEmpty(),
            enter = fadeIn(tween(160)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(150)),
        ) {
            AgentChatQueueStrip(
                queuedMessages = queuedMessages,
                isStreaming = isStreaming,
                onSteer = onSteerQueuedMessage,
                onRecall = { id -> onRecallQueuedMessage(id, textFieldState.text.toString()) },
                onRemove = onRemoveQueuedMessage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (goalObjective.isNotBlank() && goalStatus != AgentGoalStatus.COMPLETED) {
            CollaborationGoalBanner(
                mode = collaborationMode,
                status = goalStatus,
                objective = goalObjective,
                checkpoint = goalCheckpoint,
                enabled = !isStreaming && !isEditingMessage,
                onEdit = { showGoalEditor = true },
                onComplete = onGoalComplete,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        } else if (collaborationMode == AgentCollaborationMode.GOAL) {
            Text(
                text = stringResource(R.string.chat_goal_first_message_hint),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = selectedKnowledgeMemoryTitles.isNotEmpty(),
            enter = fadeIn(tween(160)) + expandVertically(),
            exit = fadeOut(tween(120)) + shrinkVertically(),
        ) {
            AgentKnowledgeMemorySelectionStrip(
                titles = selectedKnowledgeMemoryTitles,
                enabled = !isStreaming && !isCompacting && !isEditingMessage,
                onClear = onClearKnowledgeMemorySelection,
            )
        }
        AnimatedVisibility(
            visible = selectedSkillIds.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            SelectedSkillsStrip(
                skills = availableSkills,
                selectedSkillIds = selectedSkillIds,
                onRemove = onRemoveSelectedSkill,
                onClear = onClearSelectedSkills,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = pendingFileReferences.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingFileReferenceStrip(
                references = pendingFileReferences,
                onRemoveReference = onRemoveFileReference,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = pendingImages.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingImageStrip(
                images = pendingImages,
                onRemoveImage = onRemoveImage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = isEditingMessage,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            Text(
                text = if (preserveFollowingMessages) {
                    stringResource(R.string.chat_edit_preserve_following)
                } else if (editHasLaterTurns) {
                    stringResource(R.string.chat_edit_replace_later)
                } else {
                    stringResource(R.string.chat_edit_replace_message)
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                // 与输入框内正文同一起点（容器 10dp + 文本 8dp）。
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
            )
        }

        val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
        val inputBg = if (!isDark && MiuixTheme.colorScheme.surfaceContainer == MiuixTheme.colorScheme.surface) {
            Color(0xFFF5F6F8)
        } else {
            MiuixTheme.colorScheme.surfaceContainer
        }
        val defaultInputBorderColor = MiuixTheme.colorScheme.outline.copy(alpha = 0.5f)
        val inputBorderColor by animateColorAsState(
            targetValue = when {
                isHoldingSpeech && holdCancelling -> StatusError.copy(alpha = 0.45f)
                isHoldingSpeech -> MiuixTheme.colorScheme.primary.copy(alpha = 0.38f)
                else -> defaultInputBorderColor
            },
            animationSpec = tween(durationMillis = 180),
            label = "input_container_border",
        )
        val inputBorderWidth by animateDpAsState(
            targetValue = if (isHoldingSpeech) 1.dp else 0.5.dp,
            animationSpec = tween(durationMillis = 160),
            label = "input_container_border_width",
        )
        val inputShape = remember { GlassShape(24.dp) }
        var inputContainerTopPx by remember { mutableFloatStateOf(0f) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    inputContainerTopPx = coordinates.boundsInWindow().top
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanel(
                        backdrop = glassBackdrop,
                        shape = inputShape,
                        style = GlassDefaults.style(isDark),
                        material = GlassMaterials.puredThinGlass(isDark),
                        stroke = GlassEdgeStrokes.forTheme(
                            isDark = isDark,
                            light = GlassEdgeStrokes.SmallLight,
                            dark = GlassEdgeStrokes.SmallDark,
                        ),
                        shadow = GlassShadows.Regular,
                        shading = false,
                        fallback = Modifier
                            .squircleSurface(
                                color = inputBg,
                                cornerRadius = 24.dp,
                            )
                            .squircleBorder(
                                width = inputBorderWidth,
                                color = inputBorderColor,
                                cornerRadius = 24.dp,
                            ),
                    )
                    .then(
                        if (isHoldingSpeech && glassBackdrop != null && isRuntimeShaderSupported()) {
                            Modifier.border(inputBorderWidth, inputBorderColor, inputShape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                WorkspaceFileMentionPicker(
                    textFieldState = textFieldState,
                    conversationId = conversationId,
                    activeProjectId = activeProjectId,
                    onAttachFilePath = onAttachFilePath,
                    modifier = Modifier.padding(bottom = 6.dp),
                )

                AnimatedVisibility(
                    visible = textFieldState.text.length >= ComposerTextAttachmentStore.OFFER_THRESHOLD_CHARS &&
                        !isEditingMessage,
                    enter = fadeIn(tween(120)) + expandVertically(),
                    exit = fadeOut(tween(100)) + shrinkVertically(tween(120)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 2.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.chat_long_text_file_offer,
                                    textFieldState.text.length,
                                ),
                                modifier = Modifier.weight(1f),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                text = stringResource(
                                    if (savingLongTextAsFile) R.string.chat_long_text_file_saving
                                    else R.string.chat_long_text_file_action,
                                ),
                                enabled = !savingLongTextAsFile && !isStreaming && !isCompacting,
                                onClick = {
                                    val draft = textFieldState.text.toString()
                                    coroutineScope.launch {
                                        savingLongTextAsFile = true
                                        longTextFileError = false
                                        try {
                                            val file = withContext(Dispatchers.IO) {
                                                ComposerTextAttachmentStore.save(context.filesDir, draft)
                                            }
                                            onAttachTextFile(
                                                AgentFileReference(
                                                    displayName = file.name,
                                                    absolutePath = file.absolutePath,
                                                    kind = AgentFileReferenceKind.File,
                                                ),
                                            )
                                            textFieldState.setTextAndPlaceCursorAtEnd(
                                                context.getString(R.string.chat_long_text_file_prompt),
                                            )
                                            moduleDraftFocusVersion += 1
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            longTextFileError = true
                                        } finally {
                                            savingLongTextAsFile = false
                                        }
                                    }
                                },
                            )
                        }
                        if (longTextFileError) {
                            Text(
                                text = stringResource(R.string.chat_long_text_file_failed),
                                modifier = Modifier.padding(start = 6.dp, bottom = 4.dp),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        // BasicTextField 的空白单行高度接近文字行高；把整块 48dp 输入区都做成焦点入口，
                        // 点击文字上下留白或左右内边距时也能调起键盘。
                        .clickable(interactionSource = null, indication = null) {
                            focusRequester.requestFocus()
                            keyboard?.show()
                        }
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    // 占位文字与输入正文共用同一行高，首字输入时基线不跳动。
                    val inputTextStyle = MiuixTheme.textStyles.body1.copy(
                        lineHeight = 22.sp,
                        lineHeightStyle = EditorialLineHeightStyle,
                    )
                    val character = LocalRoleplayChat.current
                    if (textFieldState.text.isBlank()) {
                        val hintColor by animateColorAsState(
                            targetValue = when {
                                isHoldingSpeech && holdCancelling -> StatusError
                                isHoldingSpeech -> MiuixTheme.colorScheme.primary
                                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                            },
                            animationSpec = tween(durationMillis = 150),
                            label = "input_hint_color",
                        )
                        Text(
                            text = when {
                                isHoldingSpeech && holdCancelling ->
                                    stringResource(R.string.speech_hold_release_to_cancel)
                                isHoldingSpeech -> stringResource(R.string.voice_release_to_send)
                                // 角色对话的占位文字跟随角色，避免“交给 Eta”打断沉浸感。
                                character != null && isStreaming ->
                                    stringResource(R.string.chat_character_typing, character.characterName)
                                character != null -> stringResource(R.string.chat_character_input_hint, character.characterName)
                                isStreaming -> stringResource(R.string.chat_eta_working)
                                !placeholderOverride.isNullOrBlank() -> placeholderOverride
                                else -> stringResource(R.string.chat_input_hint)
                            },
                            style = inputTextStyle,
                            color = hintColor,
                        )
                    }
                    BasicTextField(
                        state = textFieldState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                        textStyle = inputTextStyle.copy(color = MiuixTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                        lineLimits = TextFieldLineLimits.MultiLine(
                            minHeightInLines = 1,
                            maxHeightInLines = 6,
                        ),
                    )
                }

                val showStreamingSend = isStreaming && !isCompacting && canSend
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (showStreamingSend) 3.dp else 8.dp),
                ) {
                    if (isEditingMessage) {
                        IconButton(
                            onClick = onCancelMessageEdit,
                            minWidth = ChatInputActionSize,
                            minHeight = ChatInputActionSize,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                                contentDescription = stringResource(R.string.ui_cancel_edit_c698df),
                                modifier = Modifier.size(ChatInputActionIconSize),
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    } else {
                        AgentAttachmentPickerButton(
                            glassBackdrop = glassBackdrop,
                            inputContainerTopPx = inputContainerTopPx,
                            onAttachImage = onAttachImage,
                            onAttachFiles = onAttachFiles,
                            onAttachFolder = onAttachFolder,
                            onAttachFilePath = onAttachFilePath,
                            onAttachApp = onAttachApp,
                            onGenerateModule = { reference ->
                                val moduleSkill = availableSkills.firstOrNull {
                                    it.id == XposedModuleTaskPrompt.BUILTIN_SKILL_ID &&
                                        it.installed &&
                                        it.enabled
                                }
                                if (moduleSkill != null && moduleSkill.id !in selectedSkillIds) {
                                    onApplySkillSelection((selectedSkillIds + moduleSkill.id).distinct())
                                }
                                onAttachApp(reference)
                                textFieldState.setTextAndPlaceCursorAtEnd(
                                    XposedModuleTaskPrompt.appendToDraft(
                                        existing = textFieldState.text.toString(),
                                        target = reference,
                                    ),
                                )
                                moduleDraftFocusVersion += 1
                            },
                            onOpenChatOptions = { showChatOptions = true },
                        )
                        AgentCollaborationModeChip(
                            mode = collaborationMode,
                            goalObjective = goalObjective,
                            goalStatus = goalStatus,
                            enabled = !isStreaming,
                            glassBackdrop = glassBackdrop,
                            inputContainerTopPx = inputContainerTopPx,
                            onModeChange = onCollaborationModeChange,
                            onEditGoal = { showGoalEditor = true },
                            onCompleteGoal = onGoalComplete,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))

                    if (showContextUsage && contextUsage.contextTokens != null) {
                        AgentContextUsageButton(
                            usage = contextUsage,
                            inputContainerTopPx = inputContainerTopPx,
                            onCompact = onCompactContext,
                            canCompact = canCompactContext && !isStreaming,
                        )
                    }

                    if (recognitionEnabled) {
                        SpeechDictationButton(
                            controller = dictation,
                            enabled = !isCompacting,
                            holdCancelling = holdCancelling,
                            onHoldCancellingChange = { holdCancelling = it },
                        )
                    }

                    val submitCurrentDraft: (Boolean) -> Unit = { interrupt ->
                        if (canSend) {
                            dictation.cancel()
                            val submittedText = textFieldState.text.toString()
                            textFieldState.clearText()
                            if (interrupt) {
                                onInterruptAndSubmit(submittedText)
                            } else {
                                onSubmit(submittedText)
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = showStreamingSend,
                        enter = fadeIn(tween(140)) + scaleIn(tween(160), initialScale = 0.78f) + expandHorizontally(tween(160)),
                        exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.78f) + shrinkHorizontally(tween(140)),
                    ) {
                        IconButton(
                            onClick = onStop,
                            minWidth = ChatInputActionSize,
                            minHeight = ChatInputActionSize,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(SendButtonVisualSize)
                                    .clip(CircleShape)
                                    .background(MiuixTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                                    contentDescription = stringResource(R.string.chat_stop),
                                    modifier = Modifier.size(StopIconSize),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    val showPrimaryStop = isStreaming && !showStreamingSend
                    val sendCircleSize = 32.dp
                    val ink = MiuixTheme.colorScheme.onSurface.copy(alpha = 1f)
                    val sendButtonColor by animateColorAsState(
                        targetValue = when {
                            showPrimaryStop -> MiuixTheme.colorScheme.onSurface
                            canSend -> MiuixTheme.colorScheme.primary
                            else -> ink.copy(alpha = if (isDark) 0.10f else 0.06f)
                        },
                        animationSpec = tween(durationMillis = 160),
                        label = "send_button_color",
                    )
                    Box(
                        modifier = Modifier
                            .size(ChatInputActionSize)
                            .clip(CircleShape)
                            .combinedClickable(
                                enabled = isStreaming || canSend || canContinueLastTurn,
                                onClick = {
                                    if (showPrimaryStop) {
                                        onStop()
                                    } else {
                                        submitCurrentDraft(false)
                                    }
                                },
                                onLongClick = when {
                                    showStreamingSend -> {
                                        {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            submitCurrentDraft(true)
                                        }
                                    }
                                    canContinueLastTurn -> {
                                        {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onContinueLastTurn?.invoke()
                                        }
                                    }
                                    else -> null
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(sendCircleSize)
                                .clip(CircleShape)
                                .background(sendButtonColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedContent(
                                targetState = showPrimaryStop,
                                transitionSpec = {
                                    (fadeIn(tween(130)) + scaleIn(tween(160), initialScale = 0.72f))
                                        .togetherWith(
                                            fadeOut(tween(90)) +
                                                scaleOut(tween(110), targetScale = 0.72f)
                                        )
                                },
                                label = "send_stop_icon",
                            ) { stopIcon ->
                                Icon(
                                    painter = rememberSymbolPainter(
                                        if (stopIcon) {
                                            MiuixIcons.Symbol.Close1
                                        } else {
                                            MiuixIcons.Symbol.Send
                                        },
                                    ),
                                    contentDescription = when {
                                        stopIcon -> stringResource(R.string.chat_stop)
                                        isEditingMessage && preserveFollowingMessages -> stringResource(R.string.chat_save_message)
                                        else -> stringResource(R.string.chat_send)
                                    },
                                    modifier = Modifier.size(if (stopIcon) 15.dp else 17.dp),
                                    tint = when {
                                        stopIcon -> MiuixTheme.colorScheme.surface
                                        canSend -> MiuixTheme.colorScheme.onPrimary
                                        else -> MiuixTheme.colorScheme.disabledOnSurface
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        AgentChatOptionsDialog(
            show = showChatOptions,
            onDismiss = { showChatOptions = false },
            authorizationMode = authorizationMode,
            onAuthorizationModeChange = onAuthorizationModeChange,
            selectedNodeCount = selectedKnowledgeMemoryTitles.size,
            onOpenConversationGraph = {
                showChatOptions = false
                onOpenConversationGraph()
            },
            availableSkills = availableSkills,
            selectedSkillIds = selectedSkillIds,
            onApplySkillSelection = onApplySkillSelection,
            onOpenSkills = {
                showChatOptions = false
                onOpenSkills()
            },
            reasoningEffort = reasoningEffort,
            availableReasoningEfforts = availableReasoningEfforts,
            onReasoningEffortChange = onReasoningEffortChange,
            enabled = !isStreaming,
            glassBackdrop = glassBackdrop,
            inputContainerTopPx = inputContainerTopPx,
        )
        AgentGoalEditorDialog(
            show = showGoalEditor,
            objective = goalObjective,
            checkpoint = goalCheckpoint,
            onDismiss = { showGoalEditor = false },
            onSave = { objective, checkpoint ->
                showGoalEditor = false
                onGoalEdit(objective, checkpoint)
            },
        )
    }

}

@Composable
private fun AgentChatOptionsDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    authorizationMode: AgentAuthorizationMode,
    onAuthorizationModeChange: (AgentAuthorizationMode) -> Unit,
    selectedNodeCount: Int,
    onOpenConversationGraph: () -> Unit,
    availableSkills: List<SkillItemUi>,
    selectedSkillIds: List<String>,
    onApplySkillSelection: (List<String>) -> Unit,
    onOpenSkills: () -> Unit,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    enabled: Boolean,
    glassBackdrop: Backdrop?,
    inputContainerTopPx: Float,
) {
    GlassDialog(
        show = show,
        backdrop = currentGlassOverlayBackdrop() ?: glassBackdrop,
        title = stringResource(R.string.chat_more_options),
        summary = stringResource(R.string.chat_more_options_summary),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChatOptionGroup(
                title = stringResource(R.string.chat_option_authorization),
            ) {
                AuthorizationModeSelector(
                    mode = authorizationMode,
                    onModeChange = onAuthorizationModeChange,
                )
            }
            ChatOptionGroup(
                title = stringResource(R.string.chat_option_graph),
            ) {
                ConversationKnowledgeGraphChip(
                    selectedNodeCount = selectedNodeCount,
                    enabled = true,
                    onClick = onOpenConversationGraph,
                )
            }
            ChatOptionGroup(
                title = stringResource(R.string.chat_option_skills),
            ) {
                SkillPickerChip(
                    skills = availableSkills,
                    selectedSkillIds = selectedSkillIds,
                    enabled = enabled,
                    glassBackdrop = glassBackdrop,
                    inputContainerTopPx = inputContainerTopPx,
                    onApply = onApplySkillSelection,
                    onOpenSkills = onOpenSkills,
                )
            }
            if (availableReasoningEfforts.isNotEmpty()) {
                ChatOptionGroup(
                    title = stringResource(R.string.chat_option_reasoning),
                ) {
                    ThinkingEffortChip(
                        effort = reasoningEffort,
                        options = availableReasoningEfforts,
                        enabled = enabled,
                        glassBackdrop = glassBackdrop,
                        inputContainerTopPx = inputContainerTopPx,
                        onEffortChange = onReasoningEffortChange,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatOptionGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        content()
    }
}

/**
 * Skill 选择胶囊：在对话中途标记要调用的 Skill；只通过本轮系统指令注入，不改动输入框草稿。
 */
@Composable
private fun SkillPickerChip(
    skills: List<SkillItemUi>,
    selectedSkillIds: List<String>,
    enabled: Boolean,
    glassBackdrop: Backdrop?,
    inputContainerTopPx: Float,
    onApply: (List<String>) -> Unit,
    onOpenSkills: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    var pendingSkillIds by remember(selectedSkillIds) {
        mutableStateOf(selectedSkillIds.toSet())
    }
    var chipTopPx by remember { mutableFloatStateOf(0f) }
    var chipBottomPx by remember { mutableFloatStateOf(0f) }
    var measuredPopupHeightPx by remember { mutableFloatStateOf(0f) }
    val popupAnchor = rememberGlassPopupAnchor()
    val popupLayout = rememberInputBarPopupLayout(
        inputContainerTopPx = inputContainerTopPx,
        anchorTopPx = chipTopPx,
        anchorBottomPx = chipBottomPx,
        measuredHeightPx = measuredPopupHeightPx,
    )
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val ink = colors.onSurface
    val active = selectedSkillIds.isNotEmpty()
    val contentColor = if (active) {
        colors.primary
    } else {
        ink.copy(alpha = if (isDark) 0.58f else 0.54f)
    }
    val bgColor = if (active) {
        colors.primary.copy(alpha = if (isDark) 0.18f else 0.10f)
    } else {
        ink.copy(alpha = if (isDark) 0.06f else 0.038f)
    }
    val chipLabel = if (active) {
        stringResource(R.string.chat_skills_button_with_count, selectedSkillIds.size)
    } else {
        stringResource(R.string.chat_skills_button)
    }
    val chipContent: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Layers),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = contentColor,
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = chipLabel,
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
            )
        }
    }
    LaunchedEffect(enabled) {
        if (!enabled) showPopup = false
    }
    LaunchedEffect(showPopup) {
        if (showPopup) pendingSkillIds = selectedSkillIds.toSet()
    }
    val selectableSkills = remember(skills) { skills.filter { it.enabled && it.installed } }
    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .glassPopupAnchor(anchor = popupAnchor, cornerRadius = 15.dp)
                .onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    chipTopPx = bounds.top
                    chipBottomPx = bounds.bottom
                }
                .heightIn(min = 44.dp)
                .clip(CircleShape)
                .background(bgColor, CircleShape)
                .clickable(enabled = enabled, role = Role.Button) { showPopup = true }
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            chipContent()
        }
        val overlayBackdrop = currentGlassOverlayBackdrop() ?: glassBackdrop
        TopLayer {
            GlassTransformPopup(
                show = showPopup && enabled,
                onDismissRequest = { showPopup = false },
                anchor = popupAnchor,
                backdrop = overlayBackdrop,
                gap = popupLayout.gap,
                sizing = GlassPopupSizing(maxHeight = popupLayout.maxHeight),
                onMeasured = { measuredPopupHeightPx = it.height },
                anchorContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clip(CircleShape)
                            .background(bgColor, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        chipContent()
                    }
                },
            ) {
                // 顶部改为搜索框：内置技能较多时不再需要逐条翻找。
                val searchState = rememberTextFieldState()
                val query = searchState.text.toString()
                val filteredSkills = remember(selectableSkills, query) {
                    val normalized = query.trim().lowercase()
                    if (normalized.isEmpty()) {
                        selectableSkills
                    } else {
                        selectableSkills.filter { skill ->
                            skill.displayTitle.lowercase().contains(normalized) ||
                                skill.name.lowercase().contains(normalized) ||
                                skill.id.lowercase().contains(normalized)
                        }
                    }
                }
                SkillPickerSearchField(
                    state = searchState,
                    onClear = { searchState.clearText() },
                )
                if (selectableSkills.isEmpty()) {
                    GlassPopupItem(
                        text = stringResource(R.string.chat_skills_empty),
                        selected = false,
                        enabled = false,
                        onClick = { },
                    )
                    GlassPopupItem(
                        text = stringResource(R.string.chat_skills_manage),
                        selected = false,
                        onClick = {
                            showPopup = false
                            onOpenSkills()
                        },
                    )
                } else if (filteredSkills.isEmpty()) {
                    GlassPopupItem(
                        text = stringResource(R.string.chat_skills_search_empty),
                        selected = false,
                        enabled = false,
                        onClick = { },
                    )
                }
                filteredSkills.forEach { skill ->
                    val isSelected = skill.id in pendingSkillIds
                    GlassPopupItem(
                        text = skill.displayTitle,
                        selected = isSelected,
                        onClick = {
                            // 多选：点击只切换高亮，不关闭弹层。
                            pendingSkillIds = if (isSelected) {
                                pendingSkillIds - skill.id
                            } else {
                                pendingSkillIds + skill.id
                            }
                        },
                    )
                }
                GlassPopupItem(
                    text = stringResource(
                        R.string.chat_skills_apply_selection,
                        pendingSkillIds.size,
                    ),
                    selected = false,
                    onClick = {
                        if (pendingSkillIds.isEmpty()) return@GlassPopupItem
                        onApply(pendingSkillIds.toList())
                        showPopup = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SkillPickerSearchField(
    state: TextFieldState,
    onClear: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val query = state.text.toString()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(CircleShape)
            .background(
                colors.onSurface.copy(alpha = if (isDark) 0.08f else 0.055f),
                CircleShape,
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Search),
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = colors.onSurfaceVariantSummary,
        )
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(R.string.chat_skills_picker_title),
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
            BasicTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                textStyle = MiuixTheme.textStyles.body2.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        }
        if (query.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                contentDescription = null,
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClear)
                    .padding(1.dp),
                tint = colors.onSurfaceVariantSummary,
            )
        }
    }
}

/**
 * 已标记 Skills 条：只显示标记，不往输入框写任何文本；发送时由系统指令注入。
 */
@Composable
private fun SelectedSkillsStrip(
    skills: List<SkillItemUi>,
    selectedSkillIds: List<String>,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val namesById = remember(skills) { skills.associate { it.id to it.displayTitle } }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.chat_skills_marked_title, selectedSkillIds.size),
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.chat_skills_clear),
                style = MiuixTheme.textStyles.footnote1,
                color = colors.primary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(selectedSkillIds, key = { it }) { skillId ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.12f))
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                ) {
                    Text(
                        text = namesById[skillId] ?: skillId,
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.primary,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                        contentDescription = null,
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .clickable { onRemove(skillId) }
                            .padding(2.dp),
                        tint = colors.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthorizationModeSelector(
    mode: AgentAuthorizationMode,
    onModeChange: (AgentAuthorizationMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val grantColor = if (isDark) Color(0xFF9BBBA2) else Color(0xFF557D61)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AuthorizationModeOption(
                text = stringResource(R.string.chat_authorization_mode_all),
                selected = mode == AgentAuthorizationMode.AUTHORIZE_ALL,
                selectedColor = grantColor,
                modifier = Modifier.weight(1f),
                onClick = { onModeChange(AgentAuthorizationMode.AUTHORIZE_ALL) },
            )
            AuthorizationModeOption(
                text = stringResource(R.string.chat_authorization_mode_ask),
                selected = mode == AgentAuthorizationMode.ASK_EVERY_TIME,
                selectedColor = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                onClick = { onModeChange(AgentAuthorizationMode.ASK_EVERY_TIME) },
            )
        }
        Text(
            text = stringResource(
                if (mode == AgentAuthorizationMode.AUTHORIZE_ALL) {
                    R.string.chat_authorization_mode_summary_all
                } else {
                    R.string.chat_authorization_mode_summary_ask
                },
            ),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun AuthorizationModeOption(
    text: String,
    selected: Boolean,
    selectedColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val contentColor = if (selected) {
        selectedColor
    } else {
        colors.onSurface.copy(alpha = if (isDark) 0.66f else 0.62f)
    }
    val backgroundColor = if (selected) {
        selectedColor.copy(alpha = if (isDark) 0.20f else 0.11f)
    } else {
        colors.onSurface.copy(alpha = if (isDark) 0.06f else 0.038f)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(backgroundColor)
            .semantics {
                this.selected = selected
                contentDescription = text
            }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        if (selected) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = contentColor,
            )
        }
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1.copy(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 思考强度胶囊：仅含开关两态时单击直接切换，支持多档强度时展开菜单并在胶囊上直接标明英文档位。
 */
@Composable
private fun ThinkingEffortChip(
    effort: ReasoningEffort,
    options: List<ReasoningEffort>,
    enabled: Boolean,
    glassBackdrop: Backdrop?,
    inputContainerTopPx: Float,
    onEffortChange: (ReasoningEffort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    var chipTopPx by remember { mutableFloatStateOf(0f) }
    var chipBottomPx by remember { mutableFloatStateOf(0f) }
    var measuredPopupHeightPx by remember { mutableFloatStateOf(0f) }
    val active = effort != ReasoningEffort.OFF
    val interactive = enabled && options.size > 1
    val binaryToggleTarget = remember(options, effort) {
        if (options.size == 2 && ReasoningEffort.OFF in options) {
            options.firstOrNull { it != effort }
        } else {
            null
        }
    }
    val popupAnchor = rememberGlassPopupAnchor()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(interactive) {
        if (!interactive) showPopup = false
    }

    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val ink = colors.onSurface.copy(alpha = 1f)
    val contentColor by animateColorAsState(
        targetValue = if (active) {
            colors.primary
        } else {
            ink.copy(alpha = if (isDark) 0.58f else 0.54f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "thinking_content",
    )
    val bgColor by animateColorAsState(
        targetValue = if (active) {
            colors.primary.copy(alpha = if (isDark) 0.18f else 0.10f)
        } else {
            ink.copy(alpha = if (isDark) 0.06f else 0.038f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "thinking_bg",
    )

    val chipLabel = when (effort) {
        ReasoningEffort.OFF -> stringResource(R.string.reasoning_chip_off)
        ReasoningEffort.DEFAULT -> stringResource(R.string.reasoning_chip_default)
        else -> effort.displayName
    }
    val accessibilityLabel = stringResource(R.string.chat_reasoning_effort, effort.displayName)
    val interactionSource = remember { MutableInteractionSource() }
    val useTransformPopup = binaryToggleTarget == null
    val popupLayout = rememberInputBarPopupLayout(
        inputContainerTopPx = inputContainerTopPx,
        anchorTopPx = chipTopPx,
        anchorBottomPx = chipBottomPx,
        measuredHeightPx = measuredPopupHeightPx,
    )
    val chipContent: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_atom),
                contentDescription = null,
                modifier = Modifier.size(14.5.dp),
                tint = contentColor,
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = chipLabel,
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
            )
        }
    }

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .then(
                    if (useTransformPopup) {
                        Modifier
                            .glassPopupAnchor(
                                anchor = popupAnchor,
                                cornerRadius = 15.dp,
                            )
                            .onGloballyPositioned {
                                val bounds = it.boundsInWindow()
                                chipTopPx = bounds.top
                                chipBottomPx = bounds.bottom
                            }
                    } else {
                        Modifier
                    },
                )
                .heightIn(min = 44.dp)
                .clip(CircleShape)
                .background(bgColor, CircleShape)
                .glassPress(interactionSource, enabled = interactive)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = interactive,
                    role = Role.Button,
                    onClick = {
                        if (binaryToggleTarget != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onEffortChange(binaryToggleTarget)
                        } else {
                            showPopup = true
                        }
                    },
                )
                .semantics {
                    contentDescription = accessibilityLabel
                }
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            chipContent()
        }
        if (binaryToggleTarget == null) {
            val overlayBackdrop = currentGlassOverlayBackdrop() ?: glassBackdrop
            TopLayer {
                GlassTransformPopup(
                    show = showPopup && interactive,
                    onDismissRequest = { showPopup = false },
                    anchor = popupAnchor,
                    backdrop = overlayBackdrop,
                    gap = popupLayout.gap,
                    sizing = GlassPopupSizing(maxHeight = popupLayout.maxHeight),
                    onMeasured = { measuredPopupHeightPx = it.height },
                    anchorContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clip(CircleShape)
                                .background(bgColor, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            chipContent()
                        }
                    },
                ) {
                    options.forEach { option ->
                        GlassPopupItem(
                            text = option.displayName,
                            selected = option == effort,
                            onClick = {
                                showPopup = false
                                onEffortChange(option)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingImageStrip(
    images: List<PendingImageUi>,
    onRemoveImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val imagePreviewer = LocalChatImagePreviewer.current
    val itemBounds = remember { HashMap<String, Rect>() }
    var previousCount by remember { mutableIntStateOf(images.size) }
    LaunchedEffect(images.size) {
        if (images.size > previousCount && images.isNotEmpty()) {
            listState.animateScrollToItem(images.lastIndex)
        }
        previousCount = images.size
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(
            items = images,
            key = { _, item -> item.id },
        ) { index, image ->
            Box(
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = null,
                        placementSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        fadeOutSpec = tween(durationMillis = 120),
                    )
                    .attachmentItemEntrance()
                    .size(64.dp)
                    .onGloballyPositioned { coords ->
                        if (coords.isAttached) itemBounds[image.id] = coords.boundsInWindow()
                    }
                    .graphicsLayer {
                        alpha = if (imagePreviewer?.isPresenting(PendingImagesGroupKey, index) == true) 0f else 1f
                    }
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .border(
                        width = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    .then(
                        if (imagePreviewer != null) {
                            Modifier.clickable {
                                imagePreviewer.open(
                                    images = images.map { it.dataUrl },
                                    initialIndex = index,
                                    groupKey = PendingImagesGroupKey,
                                    sourceBoundsProvider = { page -> images.getOrNull(page)?.let { itemBounds[it.id] } },
                                    sourceCornerRadius = 12.dp,
                                )
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                rememberDataUrlBitmap(image.dataUrl)?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.chat_view_image),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                // 可见圆点保持小巧，触控区放大到右上角 32dp，避免误触缩略图。
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable(interactionSource = null, indication = null) { onRemoveImage(image.id) },
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(4.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.58f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                            contentDescription = stringResource(R.string.ui_remove_image_089db3),
                            modifier = Modifier.size(11.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

private const val PendingImagesGroupKey = "pending_images_strip"
