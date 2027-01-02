package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation

private fun EditorMutation.legacySourcePaths(): List<String> = when (this) {
    is EditorMutation.AddMediaToMain -> sourcePaths
    is EditorMutation.AddOverlayFromPath -> listOf(sourcePath)
    is EditorMutation.AddAudioFromPath -> listOf(sourcePath)
    is EditorMutation.AddStickerFromPath -> listOf(sourcePath)
    is EditorMutation.ReplaceClipMedia -> listOf(sourcePath)
    is EditorMutation.SetBackgroundImage -> listOf(sourcePath)
    is EditorMutation.CreateCollageFromPaths -> sourcePaths
    is EditorMutation.CreateAutoCutFromPaths -> sourcePaths
    else -> emptyList()
}.filter(String::isNotBlank)

private fun EditorMutation.legacySourcePathDetails(): Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue> {
    val paths = legacySourcePaths()
    if (paths.isEmpty()) return emptyMap()
    return mapOf(
        "sourcePaths" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(paths.joinToString("\n")),
    )
}

private fun EditorMutation.legacyResourcePayloadDetails(): Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue> = when (this) {
    is EditorMutation.SetClipBackground -> mapOf(
        "clipId" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(clipId),
        "backgroundJson" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(backgroundJson),
    )
    is EditorMutation.SetProjectBackground -> mapOf(
        "backgroundJson" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(backgroundJson),
    )
    is EditorMutation.SetTimelineExtra -> mapOf(
        "timelineExtraKey" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(key),
        "timelineExtraValue" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(value?.toString() ?: "null"),
    )
    else -> emptyMap()
}

internal fun EditorMutation.legacyUnverifiedSideEffects(): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
    val clipTargets = when (this) {
        is EditorMutation.UpdateClipProperties -> setOf(clipId)
        is EditorMutation.UpdateClipPropertiesBatch -> updates.map { it.clipId }.toSet()
        is EditorMutation.DeleteClips -> clipIds.toSet()
        is EditorMutation.ReplaceClipMedia -> setOf(clipId)
        is EditorMutation.RestackClip -> setOf(clipId)
        is EditorMutation.SetClipBackground -> setOf(clipId)
        is EditorMutation.SetClipLoudnessMatch -> setOf(clipId)
        is EditorMutation.AddCutoutStroke -> setOf(clipId)
        is EditorMutation.SetClipKeyframes -> updates.map { it.clipId }.toSet()
        is EditorMutation.ClearClipKeyframes -> setOf(clipId)
        is EditorMutation.SetEffectKeyframes -> updates.map { it.clipId }.toSet()
        is EditorMutation.ToggleClipKeyframe -> setOf(clipId)
        is EditorMutation.SetClipSpeed -> setOf(clipId)
        is EditorMutation.SetClipSpeedCurve -> setOf(clipId)
        is EditorMutation.SetClipTransform -> setOf(clipId)
        is EditorMutation.SetClipRotation -> setOf(clipId)
        is EditorMutation.ApplyClipAnimation -> setOf(clipId)
        is EditorMutation.ApplyVideoQualitySettings -> setOf(clipId)
        is EditorMutation.SetLayerReach -> setOf(clipId)
        is EditorMutation.SetLastingText -> setOf(clipId)
        is EditorMutation.AutoSplitText -> setOf(clipId)
        is EditorMutation.ArrangeClip -> setOf(clipId, targetClipId)
        is EditorMutation.ReattachAudio -> setOf(clipId)
        else -> emptySet()
    }
    val kind = when (this) {
        is EditorMutation.AddMediaToMain,
        is EditorMutation.AddOverlayFromPath,
        is EditorMutation.AddAudioFromPath,
        is EditorMutation.AddStickerFromPath,
        is EditorMutation.CreateCollageFromPaths,
        is EditorMutation.CreateAutoCutFromPaths,
        is EditorMutation.ReplaceClipMedia -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED

        is EditorMutation.ReverseClip,
        is EditorMutation.ExtractAudio,
        is EditorMutation.FreezeClip -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED

        is EditorMutation.SetBackgroundImage,
        is EditorMutation.SetCanvasSize,
        is EditorMutation.SetCollageLayout,
        is EditorMutation.SetProjectBackground,
        is EditorMutation.SetTimelineExtra,
        is EditorMutation.SetMainClipsFill -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED

        is EditorMutation.UpdateClipProperties,
        is EditorMutation.UpdateClipPropertiesBatch,
        is EditorMutation.SetClipBackground,
        is EditorMutation.SetClipLoudnessMatch,
        is EditorMutation.AddCutoutStroke,
        is EditorMutation.SetClipKeyframes,
        is EditorMutation.ClearClipKeyframes,
        is EditorMutation.SetEffectKeyframes,
        is EditorMutation.ToggleClipKeyframe,
        is EditorMutation.SetClipSpeed,
        is EditorMutation.SetClipSpeedCurve,
        is EditorMutation.SetClipTransform,
        is EditorMutation.SetClipRotation,
        is EditorMutation.ApplyClipAnimation,
        is EditorMutation.ApplyVideoQualitySettings,
        is EditorMutation.SetLayerReach,
        is EditorMutation.SetLastingText,
        is EditorMutation.AutoSplitText,
        is EditorMutation.ArrangeClip,
        is EditorMutation.RestackClip,
        is EditorMutation.ReattachAudio -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED

        else -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER
    }
    val detail = when (kind) {
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED ->
            "The complete native project snapshot is retained, but exact created asset IDs and external-file cleanup/rollback state are not independently exposed."
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED ->
            "The complete native project snapshot is retained, but exact derived-media identity and external-file cleanup/rollback state are not independently exposed."
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED ->
            "The complete native project snapshot is retained, but external resource/file identity and cleanup state are not independently exposed."
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED ->
            "The complete native project snapshot is retained, but a typed clip-property delta and external side-effect rollback status are not independently exposed."
        else ->
            "The complete native project snapshot is retained, but the timeline projection alone does not prove whether secondary native effects occurred."
    }
    return listOf(
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = kind,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            affectedIds = clipTargets,
            details = mapOf(
                "legacyEvidence" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(detail),
            ) + legacySourcePathDetails() + legacyResourcePayloadDetails(),
        ),
    )
}



internal fun EditorMutation.legacyAppliedSideEffects(
    identities: io.github.artcraftandroid.capcraft.application.editor.MutationIdentityDelta,
): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
    val kind = when (this) {
        is EditorMutation.AddMediaToMain,
        is EditorMutation.AddOverlayFromPath,
        is EditorMutation.AddAudioFromPath,
        is EditorMutation.AddStickerFromPath,
        is EditorMutation.CreateCollageFromPaths,
        is EditorMutation.CreateAutoCutFromPaths,
        is EditorMutation.ReplaceClipMedia -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED

        is EditorMutation.ReverseClip,
        is EditorMutation.ExtractAudio,
        is EditorMutation.FreezeClip -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED

        is EditorMutation.SetBackgroundImage,
        is EditorMutation.SetCanvasSize,
        is EditorMutation.SetCollageLayout,
        is EditorMutation.SetProjectBackground,
        is EditorMutation.SetTimelineExtra -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED

        is EditorMutation.UpdateClipProperties,
        is EditorMutation.UpdateClipPropertiesBatch,
        is EditorMutation.DeleteClips,
        is EditorMutation.RestackClip,
        is EditorMutation.SetClipBackground,
        is EditorMutation.SetClipLoudnessMatch,
        is EditorMutation.AddCutoutStroke,
        is EditorMutation.SetClipKeyframes,
        is EditorMutation.ClearClipKeyframes,
        is EditorMutation.SetEffectKeyframes,
        is EditorMutation.ToggleClipKeyframe,
        is EditorMutation.SetClipSpeed,
        is EditorMutation.SetClipSpeedCurve,
        is EditorMutation.SetClipTransform,
        is EditorMutation.SetClipRotation,
        is EditorMutation.ApplyClipAnimation,
        is EditorMutation.ApplyVideoQualitySettings,
        is EditorMutation.SetLayerReach,
        is EditorMutation.SetLastingText,
        is EditorMutation.AutoSplitText,
        is EditorMutation.ArrangeClip,
        is EditorMutation.ReattachAudio,
        is EditorMutation.SetMainClipsFill -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED

        else -> io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER
    }

    val explicitTargets = when (this) {
        is EditorMutation.UpdateClipProperties -> setOf(clipId)
        is EditorMutation.UpdateClipPropertiesBatch -> updates.map { it.clipId }.toSet()
        is EditorMutation.DeleteClips -> clipIds.toSet()
        is EditorMutation.RestackClip -> setOf(clipId)
        is EditorMutation.SetClipBackground -> setOf(clipId)
        is EditorMutation.SetClipLoudnessMatch -> setOf(clipId)
        is EditorMutation.AddCutoutStroke -> setOf(clipId)
        is EditorMutation.SetClipKeyframes -> updates.map { it.clipId }.toSet()
        is EditorMutation.ClearClipKeyframes -> setOf(clipId)
        is EditorMutation.SetEffectKeyframes -> updates.map { it.clipId }.toSet()
        is EditorMutation.ToggleClipKeyframe -> setOf(clipId)
        is EditorMutation.SetClipSpeed -> setOf(clipId)
        is EditorMutation.SetClipSpeedCurve -> setOf(clipId)
        is EditorMutation.SetClipTransform -> setOf(clipId)
        is EditorMutation.SetClipRotation -> setOf(clipId)
        is EditorMutation.ApplyClipAnimation -> setOf(clipId)
        is EditorMutation.ApplyVideoQualitySettings -> setOf(clipId)
        is EditorMutation.SetLayerReach -> setOf(clipId)
        is EditorMutation.SetLastingText -> setOf(clipId)
        is EditorMutation.AutoSplitText -> setOf(clipId)
        is EditorMutation.ArrangeClip -> setOf(clipId, targetClipId)
        is EditorMutation.ReattachAudio -> setOf(clipId)
        is EditorMutation.ReverseClip -> setOf(clipId)
        is EditorMutation.ExtractAudio -> setOf(clipId)
        is EditorMutation.FreezeClip -> setOf(clipId)
        is EditorMutation.ReplaceClipMedia -> setOf(clipId)
        is EditorMutation.MoveClip -> setOf(clipId)
        is EditorMutation.TrimClip -> setOf(clipId)
        is EditorMutation.DuplicateClip -> setOf(clipId)
        is EditorMutation.SplitClips -> clipIds.toSet()
        is EditorMutation.ReorderMainClip -> setOf(clipId)
        is EditorMutation.MoveClipToMain -> setOf(clipId)
        is EditorMutation.MoveClipToOverlay -> setOf(clipId)
        is EditorMutation.SetBackgroundImage -> clipId?.let { setOf(it) } ?: emptySet()
        else -> emptySet()
    }

    val affectedIds = when (kind) {
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED ->
            (explicitTargets + identities.createdAssets.map { it.value }).toSet()

        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED ->
            (explicitTargets + identities.modifiedClips.map { it.value } + identities.createdClips.map { it.value }).toSet()

        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED ->
            (explicitTargets + identities.modifiedTracks.map { it.value }).toSet()

        else -> (
            explicitTargets +
                identities.createdClips.map { it.value } +
                identities.removedClips.map { it.value } +
                identities.createdTracks.map { it.value } +
                identities.removedTracks.map { it.value }
            ).toSet()
    }

    val description = when (kind) {
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED ->
            "The native operation completed; the full project snapshot was captured and any projected new asset identities are listed."
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED ->
            "The native derived-media operation completed; the full project snapshot was captured and projected new asset identities are listed."
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED ->
            "The project-resource operation completed; its full native document state is retained in the canonical snapshot."
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED ->
            "The clip operation completed; the full native document state is retained in the canonical snapshot."
        else ->
            "The operation completed; the resulting full native project state is retained in the canonical snapshot."
    }
    return listOf(
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = kind,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
            affectedIds = affectedIds,
            details = mapOf(
                "canonicalSnapshot" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(description),
            ) + legacySourcePathDetails(),
        ),
    )
}

internal fun io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot.toMutationIdentityDelta(
    after: io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot,
): io.github.artcraftandroid.capcraft.application.editor.MutationIdentityDelta {
    val beforeTracks = tracks.associateBy { it.id }
    val afterTracks = after.tracks.associateBy { it.id }
    val beforeClips = tracks.flatMap { it.clips }.associateBy { it.id }
    val afterClips = after.tracks.flatMap { it.clips }.associateBy { it.id }
    val beforeAssets = assets.associateBy { it.id }
    val afterAssets = after.assets.associateBy { it.id }
    return io.github.artcraftandroid.capcraft.application.editor.MutationIdentityDelta(
        createdClips = afterClips.keys - beforeClips.keys,
        removedClips = beforeClips.keys - afterClips.keys,
        modifiedClips = (beforeClips.keys intersect afterClips.keys)
            .filterTo(linkedSetOf()) { beforeClips[it] != afterClips[it] },
        createdTracks = afterTracks.keys - beforeTracks.keys,
        removedTracks = beforeTracks.keys - afterTracks.keys,
        modifiedTracks = (beforeTracks.keys intersect afterTracks.keys)
            .filterTo(linkedSetOf()) { beforeTracks[it] != afterTracks[it] },
        createdAssets = afterAssets.keys - beforeAssets.keys,
        removedAssets = beforeAssets.keys - afterAssets.keys,
        modifiedAssets = (beforeAssets.keys intersect afterAssets.keys)
            .filterTo(linkedSetOf()) { beforeAssets[it] != afterAssets[it] },
        evidenceLevel = io.github.artcraftandroid.capcraft.application.editor.MutationIdentityEvidenceLevel.PARTIAL,
    )
}
