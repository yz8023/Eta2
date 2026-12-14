package io.github.mangi.eta.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 一次模型请求的 token 用量流水。
 *
 * 与消息分开保存：删除会话后统计仍然保留；标题生成、压缩等不落到消息里的请求也能记录。
 */
@Entity(
    tableName = "usage_record",
    indices = [Index(value = ["created_at"])],
)
internal data class UsageRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    // UsageSource 名称
    val source: String,
    @ColumnInfo(name = "provider_id")
    val providerId: String?,
    @ColumnInfo(name = "model_id")
    val modelId: String?,
    @ColumnInfo(name = "model_name")
    val modelName: String?,
    @ColumnInfo(name = "conversation_id")
    val conversationId: String?,
    @ColumnInfo(name = "prompt_tokens")
    val promptTokens: Int,
    @ColumnInfo(name = "completion_tokens")
    val completionTokens: Int,
    @ColumnInfo(name = "cached_tokens")
    val cachedTokens: Int,
)
