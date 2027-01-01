package io.github.artcraftandroid.capcraft.application.editor

import io.github.artcraftandroid.capcraft.domain.model.AssetId
import io.github.artcraftandroid.capcraft.domain.model.ClipId
import io.github.artcraftandroid.capcraft.domain.model.ProjectId
import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import io.github.artcraftandroid.capcraft.domain.model.ProjectValue
import io.github.artcraftandroid.capcraft.domain.model.TrackId

/**
 * Application-owned vocabulary for one editor mutation transaction.
 *
 * This is a contract only. It does not execute commands, change history ownership, or claim that
 * the transitional native adapter can currently provide complete project evidence. A producer must
 * report incomplete evidence explicitly instead of manufacturing missing state or identities.
 */
data class EditorMutationTransaction(
    val transactionId: String,
    val projectId: ProjectId,
    val intent: MutationIntent,
    val origin: MutationOrigin,
    val historyGroup: MutationHistoryGroup,
    val revisions: MutationRevisionRange,
    val evidence: MutationStateEvidence,
    val identities: MutationIdentityDelta = MutationIdentityDelta(),
    val sideEffects: List<MutationSideEffect> = emptyList(),
    val outcome: MutationOutcome,
) {
    init {
        require(transactionId.isNotBlank())
    }
}

/** Stable operation identifier plus optional typed intent from the current editor API. */
data class MutationIntent(
    val operationId: String,
    val mutation: EditorMutation? = null,
    val targetIds: Set<String> = emptySet(),
) {
    init {
        require(operationId.isNotBlank())
        require(targetIds.none(String::isBlank))
    }
}

enum class MutationOrigin {
    USER,
    ASYNC_PROCESSING,
    MEDIA_IMPORT,
    PROJECT_RESOURCE,
    SYSTEM,
}

/**
 * One logical user action may contain several native commands. All commands in the same group
 * must become exactly one canonical history entry when the group closes.
 */
data class MutationHistoryGroup(
    val groupId: String?,
    val boundary: MutationHistoryBoundary,
) {
    init {
        require(
            when (boundary) {
                MutationHistoryBoundary.NONE -> groupId == null
                MutationHistoryBoundary.UNMAPPED -> groupId == null || groupId.isNotBlank()
                else -> !groupId.isNullOrBlank()
            },
        )
    }
}

enum class MutationHistoryBoundary {
    NONE,
    /** The legacy backend's gesture boundary is not yet correlated with this transaction. */
    UNMAPPED,
    ATOMIC,
    BEGIN,
    CONTINUE,
    END,
    CANCEL,
}

/** Native and canonical revisions are tracked independently until one owner is established. */
data class MutationRevisionRange(
    val nativeBefore: Long?,
    val nativeAfter: Long?,
    val canonicalBefore: Long?,
    val canonicalAfter: Long?,
) {
    init {
        require(listOfNotNull(nativeBefore, nativeAfter, canonicalBefore, canonicalAfter).all { it >= 0L })
    }
}

/**
 * Evidence quality is explicit. Timeline-only evidence must never be promoted to a full project
 * snapshot; missing evidence must not be guessed from a presentation or ID delta.
 */
sealed interface MutationStateEvidence {
    data class CompleteProject(
        val before: ProjectSnapshot,
        val after: ProjectSnapshot,
    ) : MutationStateEvidence {
        init {
            require(before.id == after.id)
        }
    }

    data class TimelineProjection(
        val beforeRevision: Long?,
        val afterRevision: Long?,
        val description: String,
    ) : MutationStateEvidence {
        init {
            require(beforeRevision == null || beforeRevision >= 0L)
            require(afterRevision == null || afterRevision >= 0L)
            require(description.isNotBlank())
        }
    }

    data class Unavailable(val reason: String) : MutationStateEvidence {
        init {
            require(reason.isNotBlank())
        }
    }
}

enum class MutationIdentityEvidenceLevel {
    UNAVAILABLE,
    PARTIAL,
    COMPLETE,
}

/** Exact identity changes; created/removed are never interpreted as lineage. */
data class MutationIdentityDelta(
    val createdClips: Set<ClipId> = emptySet(),
    val removedClips: Set<ClipId> = emptySet(),
    val modifiedClips: Set<ClipId> = emptySet(),
    val createdTracks: Set<TrackId> = emptySet(),
    val removedTracks: Set<TrackId> = emptySet(),
    val modifiedTracks: Set<TrackId> = emptySet(),
    val createdAssets: Set<AssetId> = emptySet(),
    val removedAssets: Set<AssetId> = emptySet(),
    val modifiedAssets: Set<AssetId> = emptySet(),
    val clipLineage: List<MutationClipLineage> = emptyList(),
    /** Prevents empty/unreported deltas from being mistaken for proof that nothing changed. */
    val evidenceLevel: MutationIdentityEvidenceLevel = MutationIdentityEvidenceLevel.UNAVAILABLE,
)

/** Backend-declared relationship; result IDs must be explicitly returned by the executor. */
data class MutationClipLineage(
    val kind: Kind,
    val sourceClipId: ClipId,
    val resultClipIds: Set<ClipId>,
) {
    init {
        require(resultClipIds.isNotEmpty())
        require(resultClipIds.none { it == sourceClipId })
    }

    enum class Kind { SPLIT, DUPLICATE, DERIVED_MEDIA, REPLACEMENT }
}

enum class MutationSideEffectKind {
    MAIN_LANE_PACKING,
    LINKED_CLIP_FOLLOW_UP,
    TRACK_CREATED,
    TRACK_REMOVED,
    ASSET_IMPORTED,
    ASSET_DERIVED,
    CLIP_PROPERTY_CHANGED,
    PROJECT_FORMAT_CHANGED,
    PROJECT_RESOURCE_CHANGED,
    EXTERNAL_FILE_CREATED,
    OTHER,
}

enum class MutationSideEffectStatus {
    APPLIED,
    FAILED,
    SKIPPED,
    UNKNOWN,
}

/** Captures automatic or secondary effects that are part of the same logical transaction. */
data class MutationSideEffect(
    val kind: MutationSideEffectKind,
    val status: MutationSideEffectStatus,
    val affectedIds: Set<String> = emptySet(),
    val details: Map<String, ProjectValue> = emptyMap(),
    val failureReason: String? = null,
) {
    init {
        require(affectedIds.none(String::isBlank))
        require(details.keys.all(String::isNotBlank))
        require(status != MutationSideEffectStatus.FAILED || !failureReason.isNullOrBlank())
    }
}

sealed interface MutationOutcome {
    data object InProgress : MutationOutcome
    data object Applied : MutationOutcome
    data class Rejected(val reason: String) : MutationOutcome {
        init { require(reason.isNotBlank()) }
    }
    data class PartiallyApplied(val reason: String) : MutationOutcome {
        init { require(reason.isNotBlank()) }
    }
    data class Cancelled(val reason: String? = null) : MutationOutcome
    data class RolledBack(val reason: String) : MutationOutcome {
        init { require(reason.isNotBlank()) }
    }
}


/** Optional evidence carried by a compound executor when a later step fails. */
interface MutationFailureEvidence {
    val knownSideEffects: List<MutationSideEffect>
    val postStateEvidence: MutationStateEvidence? get() = null
    val postIdentityDelta: MutationIdentityDelta? get() = null
    val revisionsBefore: MutationRevisionRange? get() = null
    val nativeRevisionAfter: Long? get() = null
    val canonicalRevisionAfter: Long? get() = null
}
