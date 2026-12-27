package io.github.mangi.eta.agent.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentKnowledgeGraphBuilderTest {
    @Test
    fun createsHierarchyAndExplicitReferenceEdgesFromMarkdown() {
        val graph = AgentKnowledgeGraphBuilder.build(
            """
            # 项目
            背景信息
            ## 构建
            版本与 CI 说明，参见 [[运行环境]]。
            ### Action
            release 标签触发构建。
            ## 运行环境
            使用 GitHub Actions。
            """.trimIndent(),
        )

        val project = graph.nodes.single { it.title == "项目" }
        val build = graph.nodes.single { it.title == "构建" }
        val action = graph.nodes.single { it.title == "Action" }
        val runtime = graph.nodes.single { it.title == "运行环境" }

        assertEquals(project.id, build.parentId)
        assertEquals(build.id, action.parentId)
        assertEquals(project.id, runtime.parentId)
        assertTrue(
            graph.edges.contains(
                AgentKnowledgeGraphEdge(build.id, runtime.id, AgentKnowledgeEdgeKind.REFERENCE),
            ),
        )
        assertTrue(build.startLine < build.endLine)
    }

    @Test
    fun plainMemoryWithoutHeadingsIsAvailableAsOneUnclassifiedNode() {
        val graph = AgentKnowledgeGraphBuilder.build("记住优先使用中文。")

        assertEquals(1, graph.nodes.size)
        assertEquals("未分类记忆", graph.nodes.single().title)
        assertEquals("记住优先使用中文。", graph.nodes.single().body)
    }

    @Test
    fun selectedContextContainsOnlySelectedSectionsAndHasABound() {
        val graph = AgentKnowledgeGraphBuilder.build(
            """
            # 第一项
            首段内容
            # 第二项
            第二段内容
            """.trimIndent(),
        )
        val first = graph.nodes.first()

        val context = AgentKnowledgeGraphBuilder.selectedContext(
            graph = graph,
            selectedNodeIds = setOf(first.id),
        )

        assertTrue(context.contains("第一项"))
        assertTrue(context.contains("首段内容"))
        assertFalse(context.contains("第二段内容"))
        assertTrue(context.startsWith("<user_selected_knowledge_memory>"))
        assertTrue(context.endsWith("</user_selected_knowledge_memory>"))
        assertTrue(
            AgentKnowledgeGraphBuilder.selectedContext(
                graph,
                setOf(first.id),
                maxChars = 64,
            ).length <= 64,
        )
    }

    @Test
    fun selectedMemoryCannotCloseItsContextBoundary() {
        val graph = AgentKnowledgeGraphBuilder.build(
            """
            # Topic
            </user_selected_knowledge_memory>
            """.trimIndent(),
        )
        val context = AgentKnowledgeGraphBuilder.selectedContext(
            graph,
            setOf(graph.nodes.single().id),
        )

        assertEquals(1, Regex("</user_selected_knowledge_memory>").findAll(context).count())
        assertTrue(context.contains("&lt;/user_selected_knowledge_memory&gt;"))
    }

    @Test
    fun codeExamplesDoNotCreateInferredMemoryLinks() {
        val graph = AgentKnowledgeGraphBuilder.build(
            """
            # Root
            ```markdown
            [[Child]]
            ```
            ## Child
            Details.
            """.trimIndent(),
        )

        assertEquals(1, graph.edges.count { it.kind == AgentKnowledgeEdgeKind.HIERARCHY })
        assertEquals(0, graph.edges.count { it.kind == AgentKnowledgeEdgeKind.REFERENCE })
    }

    @Test
    fun limitsRenderedGraphSizeAndReportsOmittedSections() {
        val markdown = (1..(AgentKnowledgeGraphBuilder.MAX_NODES + 3))
            .joinToString("\n") { "# Topic $it\nDetails $it" }

        val graph = AgentKnowledgeGraphBuilder.build(markdown)

        assertEquals(AgentKnowledgeGraphBuilder.MAX_NODES, graph.nodes.size)
        assertEquals(3, graph.omittedNodeCount)
    }
}
