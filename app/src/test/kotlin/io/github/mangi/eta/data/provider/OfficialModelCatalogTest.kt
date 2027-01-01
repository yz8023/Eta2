package io.github.mangi.eta.data.provider

import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.data.model.Model
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class OfficialModelCatalogTest {
    @Test
    fun catalogWindowAppliesByDefaultAndYieldsToUserOverride() {
        val model = OfficialModelCatalog.modelsForProvider(BuiltinProviders.providerById(BuiltinProviders.DEEPSEEK_ID)!!).first()
        assertTrue(model.contextWindow!! > 0)
        assertNull(model.contextWindowOverride)
        assertEquals(model.contextWindow, model.effectiveContextWindow)
        assertEquals(64_000, model.copy(contextWindowOverride = 64_000).effectiveContextWindow)
    }

    @Test
    fun openAiPresetsHaveTheDocumentedWindowConfiguredForRuntime() {
        val models = OfficialModelCatalog.modelsForProvider(BuiltinProviders.providerById(BuiltinProviders.OPENAI_ID)!!)
        assertEquals(
            setOf(
                "gpt-6.3-astra",
                "gpt-6.2-sol",
                "gpt-6.1-terra",
                "gpt-6.1-sol",
                "gpt-6-luna",
                "gpt-6-astra",
            ),
            models.mapTo(mutableSetOf()) { it.modelId },
        )
        models.forEach { model ->
            assertEquals(1_050_000, model.contextWindow)
            assertEquals(1_050_000, model.effectiveContextWindow)
            assertEquals(64_000, model.copy(contextWindowOverride = 64_000).effectiveContextWindow)
        }
    }

    @Test
    fun revisionOnlyOffersNewModelsAndEveryModelIdIsUnique() {
        BuiltinProviders.PROVIDERS.forEach { provider ->
            val models = OfficialModelCatalog.modelsForProvider(provider)
            val added = OfficialModelCatalog.modelsAddedSince(provider, revision = 0)

            assertEquals(models.size, models.map { it.modelId.lowercase() }.toSet().size)
            assertEquals(models.indices.toList(), models.map { it.sortOrder })
            assertTrue(models.all { it.source == ModelSource.CATALOG })
            assertTrue(added.all { addition -> models.any { it.modelId == addition.modelId } })
            assertTrue(OfficialModelCatalog.modelsAddedSince(provider, OfficialModelCatalog.CURRENT_REVISION).isEmpty())
        }
    }

    @Test
    fun newPresetsUseCurrentPlatformIdsAndCapabilities() {
        fun models(providerId: String) = OfficialModelCatalog.modelsForProvider(
            BuiltinProviders.providerById(providerId)!!
        ).associateBy { it.modelId }

        assertEquals(
            setOf(
                "gpt-6.3-astra",
                "gpt-6.2-sol",
                "gpt-6.1-terra",
                "gpt-6.1-sol",
                "gpt-6-luna",
                "gpt-6-astra",
            ),
            models(BuiltinProviders.OPENAI_ID).keys,
        )
        assertEquals(1_050_000, models(BuiltinProviders.OPENAI_ID).getValue("gpt-6.1-sol").contextWindow)
        assertEquals(1_050_000, models(BuiltinProviders.OPENAI_ID).getValue("gpt-6-astra").contextWindow)
        assertEquals(1_050_000, models(BuiltinProviders.OPENAI_ID).getValue("gpt-6.3-astra").contextWindow)
        assertTrue(models(BuiltinProviders.OPENAI_ID).getValue("gpt-6.2-sol").supportsTools)
        assertTrue(models(BuiltinProviders.ANTHROPIC_ID).getValue("claude-opus-5-5").supportsTools)
        assertTrue(models(BuiltinProviders.ANTHROPIC_ID).getValue("claude-opus-5-6").supportsTools)
        assertTrue(models(BuiltinProviders.BAILIAN_ID).getValue("qwen3.8-flash").supportsVision)
        assertTrue(models(BuiltinProviders.BAILIAN_ID).getValue("qwen4-max").supportsVision)
        assertTrue(models(BuiltinProviders.MOONSHOT_ID).containsKey("kimi-k3.2-flash"))
        assertTrue(models(BuiltinProviders.VOLCENGINE_ID).containsKey("doubao-seed-2-2-turbo-261215"))
        assertTrue(models(BuiltinProviders.MINIMAX_ID).containsKey("MiniMax-M4"))
        assertTrue(models(BuiltinProviders.HUNYUAN_ID).containsKey("deepseek/deepseek-v4.1-flash-1214"))
        assertFalse("video" in models(BuiltinProviders.BAILIAN_ID).getValue("kimi-k3").inputModalities)
        assertTrue(models(BuiltinProviders.DEEPSEEK_ID).getValue("deepseek-flash").supportsVision)
        assertFalse("deepseek-v4-flash" in models(BuiltinProviders.DEEPSEEK_ID))
        assertFalse("kimi-k2.5" in models(BuiltinProviders.KIMI_ID))
        assertTrue("audio" in models(BuiltinProviders.MIMO_ID).getValue("mimo-v2.6-pro").inputModalities)
        assertTrue("video" in models(BuiltinProviders.MINIMAX_ID).getValue("MiniMax-M3").inputModalities)
        assertEquals(1_000_000, models(BuiltinProviders.STEPFUN_ID).getValue("step-5-preview").contextWindow)
    }

    @Test
    fun revisionEightAddsUpstreamModelsWithoutRemovingExistingPresets() {
        val expectedNewModels = mapOf(
            BuiltinProviders.OPENAI_ID to setOf("gpt-6.3-astra", "gpt-6.2-sol", "gpt-6.1-terra"),
            BuiltinProviders.ANTHROPIC_ID to setOf(
                "claude-fable-5-2",
                "claude-opus-5-6",
                "claude-sonnet-5-6",
            ),
            BuiltinProviders.BAILIAN_ID to setOf("qwen4-max", "deepseek-v4.1-flash-1214"),
            BuiltinProviders.VOLCENGINE_ID to setOf(
                "doubao-seed-2-2-turbo-261215",
                "deepseek-v4-1-flash-261214",
            ),
            BuiltinProviders.KIMI_ID to setOf("kimi-k3.1-pro", "kimi-k3.2-flash"),
            BuiltinProviders.MINIMAX_ID to setOf("MiniMax-M4", "MiniMax-M3.1-Flash", "DeepSeek-Flash"),
            BuiltinProviders.HUNYUAN_ID to setOf("deepseek/deepseek-v4.1-flash-1214"),
        )

        expectedNewModels.forEach { (providerId, expectedIds) ->
            val provider = BuiltinProviders.providerById(providerId)!!
            assertEquals(
                expectedIds,
                OfficialModelCatalog.modelsAddedSince(provider, revision = 7).mapTo(mutableSetOf()) { it.modelId },
            )
        }
        assertTrue(
            OfficialModelCatalog.modelsForProvider(BuiltinProviders.providerById(BuiltinProviders.OPENAI_ID)!!)
                .any { it.modelId == "gpt-6.1-sol" },
        )
        assertTrue(
            OfficialModelCatalog.modelsForProvider(BuiltinProviders.providerById(BuiltinProviders.MINIMAX_ID)!!)
                .any { it.modelId == "MiniMax-M3" },
        )
    }
}
