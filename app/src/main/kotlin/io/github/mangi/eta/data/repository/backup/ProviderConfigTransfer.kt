package io.github.mangi.eta.data.repository.backup

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.db.EtaDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.withContext
import java.util.Base64

/** 仅包含服务商、模型与当前选择的轻量配置，便于通过剪贴板传递。 */
@Serializable
internal data class ProviderConfigPayload(
    val format: String = ProviderConfigTransfer.FORMAT,
    val providers: List<EtaBackupProvider> = emptyList(),
    val selectedProviderId: String? = null,
    val selectedModelId: String? = null,
    val providerCompactionRoundLimits: Map<String, Int> = emptyMap(),
)

internal data class ProviderConfigSummary(
    val providerCount: Int,
    val modelCount: Int,
)

internal class ProviderConfigException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)

internal object ProviderConfigTransfer {
    const val FORMAT = "eta2-provider-config"
    const val PREFIX = "ETA2CFG1."

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun export(context: Context): String = withContext(Dispatchers.IO) {
        val database = EtaDatabase.get(context.applicationContext)
        val settings = SettingsDataStore.settings()
        val providers = database.providerDao().providers().map {
            EtaBackupProvider(it.provider, it.models)
        }
        val payload = ProviderConfigPayload(
            providers = providers,
            selectedProviderId = settings.selectedProviderId,
            selectedModelId = settings.selectedModelId,
            providerCompactionRoundLimits = providers.mapNotNull { entry ->
                Prefs.providerAutoCompactionRoundLimit(entry.provider.id)
                    ?.let { entry.provider.id to it }
            }.toMap(),
        )
        val encoded = json.encodeToString(ProviderConfigPayload.serializer(), payload)
        PREFIX + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(encoded.toByteArray(Charsets.UTF_8))
    }

    suspend fun import(context: Context, raw: String): ProviderConfigSummary =
        withContext(Dispatchers.IO) {
            val text = raw.trim()
            if (!text.startsWith(PREFIX)) {
                throw ProviderConfigException("Unsupported provider config format")
            }
            val decoded = runCatching {
                String(
                    Base64.getUrlDecoder().decode(text.removePrefix(PREFIX)),
                    Charsets.UTF_8,
                )
            }.getOrElse { throw ProviderConfigException("Invalid provider config encoding", it) }
            val payload = runCatching {
                json.decodeFromString(ProviderConfigPayload.serializer(), decoded)
            }.getOrElse { throw ProviderConfigException("Invalid provider config data", it) }
            if (payload.format != FORMAT) {
                throw ProviderConfigException("Unsupported provider config format")
            }
            val appContext = context.applicationContext
            val database = EtaDatabase.get(appContext)
            database.withTransaction {
                payload.providers.forEach { entry ->
                    database.providerDao().replaceProvider(entry.provider, entry.models)
                }
            }
            payload.providerCompactionRoundLimits.forEach { (providerId, limit) ->
                Prefs.setProviderAutoCompactionRoundLimit(providerId, limit)
            }
            val providerIds = payload.providers.mapTo(mutableSetOf()) { it.provider.id }
            val selectedProviderId = payload.selectedProviderId?.takeIf { it in providerIds }
            if (selectedProviderId != null) {
                val modelIds = payload.providers
                    .filter { it.provider.id == selectedProviderId }
                    .flatMap { it.models }
                    .mapTo(mutableSetOf()) { it.id }
                SettingsDataStore.setSelection(
                    selectedProviderId,
                    payload.selectedModelId?.takeIf { it in modelIds },
                )
            }
            ProviderConfigSummary(
                providerCount = payload.providers.size,
                modelCount = payload.providers.sumOf { it.models.size },
            )
        }
}
