package io.github.mangi.eta.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationHistoryOrganizerTest {
    @Test
    fun continuationTitlesShareTheirOriginalTopicFolder() {
        val groups = ConversationHistoryOrganizer.group(
            listOf(
                conversation("one", "续聊（多显示器焦点修复）1"),
                conversation("two", "续聊（多显示器焦点修复）2"),
            ),
        )

        assertEquals(1, groups.size)
        assertEquals(ConversationHistoryGroupKind.TOPIC, groups.single().kind)
        assertEquals("多显示器焦点修复", groups.single().label)
        assertEquals(setOf("one", "two"), groups.single().conversations.map { it.id }.toSet())
    }

    @Test
    fun continuationCleanupPreservesNumbersInOriginalTitles() {
        val groups = ConversationHistoryOrganizer.group(
            listOf(
                conversation("one", "续聊（版本 4）1"),
                conversation("two", "版本 4"),
            ),
        )

        assertEquals(1, groups.size)
        assertEquals("版本 4", groups.single().label)
        assertEquals(setOf("one", "two"), groups.single().conversations.map { it.id }.toSet())
    }

    @Test
    fun ordinaryTitlesKeepTheirTrailingVersionNumber() {
        val groups = ConversationHistoryOrganizer.group(
            listOf(conversation("one", "版本 4")),
        )

        assertEquals("版本 4", groups.single().label)
    }

    @Test
    fun imageWorkIsGroupedByTitleCategory() {
        val groups = ConversationHistoryOrganizer.group(
            listOf(
                conversation("one", "生成一张蓝色海报"),
                conversation("two", "制作手机壁纸"),
            ),
        )

        assertEquals(1, groups.size)
        assertEquals(ConversationHistoryGroupKind.CATEGORY, groups.single().kind)
        assertEquals("images", groups.single().label)
        assertEquals(2, groups.single().conversations.size)
    }

    @Test
    fun externalSourceGroupsItsIndexRowsWithoutUsingPreviews() {
        val groups = ConversationHistoryOrganizer.group(
            listOf(
                conversation("one", "绘图工作流", preview = "same preview"),
                conversation("two", "Linux 环境排查", preview = "same preview"),
            ),
            sourceAppLabel = "Melon Code",
        )

        assertEquals(1, groups.size)
        assertEquals(ConversationHistoryGroupKind.APPLICATION, groups.single().kind)
        assertEquals("Melon Code", groups.single().label)
        assertTrue(groups.single().outline.none { it == "same preview" })
    }

    @Test
    fun projectMetadataGroupsChatsWithoutReadingMessageContent() {
        val groups = ConversationHistoryOrganizer.group(
            listOf(
                conversation("one", "第一主题", projectId = "p1", projectName = "测试项目"),
                conversation("two", "第二主题", projectId = "p1", projectName = "测试项目"),
            ),
        )

        assertEquals(1, groups.size)
        assertEquals(ConversationHistoryGroupKind.PROJECT, groups.single().kind)
        assertEquals("测试项目", groups.single().label)
        assertEquals(setOf("第一主题", "第二主题"), groups.single().outline.toSet())
    }

    @Test
    fun aiOrganizedGroupsAreUsedForTopicsAndRecognizedApplications() {
        val groups = ConversationHistoryOrganizer.group(
            listOf(
                conversation("one", "续聊：/data/media/0/Download/测试", aiGroupLabel = "拼多多"),
                conversation("two", "续聊：/data/media/0/Download/测试2", aiGroupLabel = "拼多多"),
                conversation("three", "偏好记忆整理", aiGroupLabel = "模型与 API"),
            ),
        )

        assertEquals(2, groups.size)
        val pdd = groups.single { it.label == "拼多多" }
        assertEquals(ConversationHistoryGroupKind.APPLICATION, pdd.kind)
        assertEquals(2, pdd.conversations.size)
        val modelApi = groups.single { it.label == "模型与 API" }
        assertEquals(ConversationHistoryGroupKind.TOPIC, modelApi.kind)
    }

    private fun conversation(
        id: String,
        title: String,
        preview: String = "unused preview",
        projectId: String? = null,
        projectName: String? = null,
        aiGroupLabel: String? = null,
    ) = ConversationSummaryUi(
        id = id,
        title = title,
        preview = preview,
        timeLabel = "",
        updatedAtMillis = id.toLongOrNull() ?: id.hashCode().toLong(),
        mode = ConversationModeUi.Chat,
        projectId = projectId,
        projectName = projectName,
        aiGroupLabel = aiGroupLabel,
    )
}
