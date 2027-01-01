package io.github.mangi.eta.agent.device

internal enum class ScrollEvidence {
    MOVED_BY_EVENT,
    MOVED_BY_ANCHOR_MOTION,
    MOVED_BY_CONTENT_CHANGE,
    DIRECTION_MISMATCH,
    AT_BOUNDARY,
    UNVERIFIED,
}

internal enum class ScrollMovementSource {
    EVENT,
    ANCHOR_MOTION,
}

internal object ScrollEvidenceContract {
    fun normalizeAccessibilityDelta(value: Int): Int? =
        value.takeUnless { it == ACCESSIBILITY_UNDEFINED }

    /**
     * Prefer substantial content motion over a tiny opposite event caused by
     * collapsing headers or elastic scroll effects.
     */
    fun resolveMovement(
        direction: ScrollDirection,
        eventDelta: Int?,
        anchorDelta: Int?,
    ): Pair<Int?, ScrollMovementSource?> {
        val meaningfulEvent = eventDelta?.takeIf { it != 0 }
        val meaningfulAnchor = anchorDelta?.takeIf { it != 0 }
        if (
            meaningfulEvent != null &&
            meaningfulAnchor != null &&
            meaningfulEvent.sign() != direction.scrollDeltaSign &&
            meaningfulAnchor.sign() == direction.scrollDeltaSign &&
            kotlin.math.abs(meaningfulEvent) < MINOR_EVENT_JITTER_PX &&
            kotlin.math.abs(meaningfulAnchor) >= SUBSTANTIAL_ANCHOR_MOTION_PX
        ) {
            return meaningfulAnchor to ScrollMovementSource.ANCHOR_MOTION
        }
        return when {
            meaningfulEvent != null -> meaningfulEvent to ScrollMovementSource.EVENT
            meaningfulAnchor != null -> meaningfulAnchor to ScrollMovementSource.ANCHOR_MOTION
            else -> null to null
        }
    }

    fun classify(
        direction: ScrollDirection,
        delta: Int?,
        movementSource: ScrollMovementSource?,
        atBoundary: Boolean,
        contentChanged: Boolean = false,
    ): ScrollEvidence {
        if (
            delta != null &&
            delta != 0 &&
            delta.sign() != direction.scrollDeltaSign
        ) {
            return ScrollEvidence.DIRECTION_MISMATCH
        }
        if (delta != null && delta != 0) {
            return when (movementSource) {
                ScrollMovementSource.EVENT -> ScrollEvidence.MOVED_BY_EVENT
                ScrollMovementSource.ANCHOR_MOTION -> ScrollEvidence.MOVED_BY_ANCHOR_MOTION
                null -> ScrollEvidence.UNVERIFIED
            }
        }
        if (contentChanged) return ScrollEvidence.MOVED_BY_CONTENT_CHANGE
        if (atBoundary) return ScrollEvidence.AT_BOUNDARY
        return ScrollEvidence.UNVERIFIED
    }

    fun hasSubstantialContentTurnover(
        beforeAnchorKeys: List<String>,
        afterAnchorKeys: List<String>,
    ): Boolean {
        val beforeSemantic = beforeAnchorKeys.mapNotNullTo(hashSetOf(), ::semanticSignature)
        val afterSemantic = afterAnchorKeys.mapNotNullTo(hashSetOf(), ::semanticSignature)
        if (beforeSemantic.isEmpty() || afterSemantic.isEmpty()) return false
        val unionSize = (beforeSemantic + afterSemantic).size
        if (unionSize < MIN_TURNOVER_UNION_ANCHORS) return false
        val overlap = beforeSemantic.count { it in afterSemantic }
        val changed = unionSize - overlap
        return changed * 100 >= unionSize * MIN_TURNOVER_PERCENT
    }

    private fun semanticSignature(key: String): String? {
        // ScrollAnchor keys are uniqueId|class|viewId|text|description; ignore identity and geometry.
        val parts = key.split('|', limit = 5)
        if (parts.size < 5) return null
        val text = parts[3].trim()
        val description = parts[4].trim()
        if (text.isBlank() && description.isBlank()) return null
        return "$text|$description"
    }

    private fun Int.sign(): Int = when {
        this > 0 -> 1
        this < 0 -> -1
        else -> 0
    }

    private const val ACCESSIBILITY_UNDEFINED = -1
    private const val MINOR_EVENT_JITTER_PX = 24
    private const val SUBSTANTIAL_ANCHOR_MOTION_PX = 48
    private const val MIN_TURNOVER_UNION_ANCHORS = 3
    private const val MIN_TURNOVER_PERCENT = 40
}
