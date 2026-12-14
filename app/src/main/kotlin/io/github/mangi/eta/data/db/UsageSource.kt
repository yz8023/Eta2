package io.github.mangi.eta.data.db

/** 用量来源，用于统计页按请求类型分组。 */
internal enum class UsageSource {
    CHAT,
    COMPRESSION,
    TITLE,
    SUGGESTION,
    TRANSLATION,
    MEMORY,
    OCR,
}
