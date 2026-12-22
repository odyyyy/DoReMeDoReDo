package com.example.musicplayer.data.scanner

import com.example.musicplayer.domain.model.DiscoveredAudioFile

/** Limits the results and encoded artwork held outside the scan cache. */
internal const val METADATA_BATCH_SIZE = 16

/**
 * Reads metadata for discovered audio files.
 *
 * Implemented by [MetadataExtractor]. The narrow type keeps metadata reads
 * swappable so scan orchestration can be verified with fakes.
 */
interface MetadataExtraction {

    /**
     * Reads files off Main and hands each bounded group of results to [consume]
     * before starting the next one. Consumers should release encoded artwork
     * once it is stored. A per-file failure is returned alongside successes.
     */
    suspend fun extractInBatches(
        files: List<DiscoveredAudioFile>,
        consume: suspend (List<MetadataResult>) -> Unit,
    )
}