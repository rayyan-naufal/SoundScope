package com.rayyan.soundscope.player.data.repository

import com.rayyan.soundscope.player.data.local.dao.PlaylistDao
import com.rayyan.soundscope.player.data.local.dao.TrackDao
import com.rayyan.soundscope.player.data.local.entity.PlaylistEntity
import com.rayyan.soundscope.player.data.local.entity.PlaylistTrackCrossRef
import com.rayyan.soundscope.player.data.local.entity.PlaylistWithTracks
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import com.rayyan.soundscope.player.data.scanner.DeviceAudioFolder
import com.rayyan.soundscope.player.data.scanner.LocalAudioScanner
import com.rayyan.soundscope.player.data.scanner.ScanProgress
import com.rayyan.soundscope.player.data.sync.MetadataSyncManager
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

class MusicRepository(
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val scanner: LocalAudioScanner
) {

    val syncManager: MetadataSyncManager by lazy {
        MetadataSyncManager(scanner.context, trackDao)
    }

    suspend fun importMetadataFromUri(uri: Uri): MetadataSyncManager.SyncResult =
        syncManager.importMetadataFromUri(uri)

    suspend fun importMetadataFromStream(inputStream: InputStream): MetadataSyncManager.SyncResult =
        syncManager.importMetadataFromStream(inputStream)

    suspend fun exportLikesToStream(outputStream: OutputStream): Int =
        syncManager.exportLikesToStream(outputStream)

    suspend fun importLikesFromStream(inputStream: InputStream): MetadataSyncManager.SyncResult =
        syncManager.importLikesFromStream(inputStream)

    // --- Tracks Observables ---
    fun getAllTracksFlow(): Flow<List<TrackEntity>> = trackDao.getAllTracksFlow()

    fun getRecentlyAddedFlow(limit: Int = 20): Flow<List<TrackEntity>> =
        trackDao.getRecentlyAddedFlow(limit)

    fun getRecentlyPlayedFlow(limit: Int = 20): Flow<List<TrackEntity>> =
        trackDao.getRecentlyPlayedFlow(limit)

    fun getLikedTracksFlow(): Flow<List<TrackEntity>> = trackDao.getLikedTracksFlow()

    fun searchTracksFlow(query: String): Flow<List<TrackEntity>> =
        trackDao.searchTracksFlow(query)

    fun filterTracksFlow(
        parentGenre: String? = null,
        genre: String? = null,
        subGenre: String? = null,
        decade: String? = null,
        tempo: String? = null,
        isLikedOnly: Boolean = false
    ): Flow<List<TrackEntity>> =
        trackDao.filterTracksFlow(
            parentGenre = parentGenre,
            genre = genre,
            subGenre = subGenre,
            decade = decade,
            tempo = tempo,
            isLikedOnly = if (isLikedOnly) 1 else 0
        )

    fun getTrackByIdFlow(trackId: Long): Flow<TrackEntity?> =
        trackDao.getTrackByIdFlow(trackId)

    suspend fun getTrackById(trackId: Long): TrackEntity? =
        trackDao.getTrackById(trackId)

    suspend fun getTracksByIds(ids: List<Long>): Map<Long, TrackEntity> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyMap()
        val result = HashMap<Long, TrackEntity>(ids.size)
        ids.distinct().chunked(500).forEach { chunk ->
            trackDao.getTracksByIds(chunk).forEach { track ->
                result[track.id] = track
            }
        }
        result
    }

    // --- Taxonomy Observables ---
    fun getDistinctDecadesFlow(): Flow<List<String>> = trackDao.getDistinctDecadesFlow()

    fun getDistinctParentGenresFlow(): Flow<List<String>> = trackDao.getDistinctParentGenresFlow()

    fun getDistinctGenresFlow(parentGenre: String? = null): Flow<List<String>> =
        trackDao.getDistinctGenresFlow(parentGenre)

    fun getDistinctSubGenresFlow(genre: String? = null): Flow<List<String>> =
        trackDao.getDistinctSubGenresFlow(genre)

    fun getDistinctTemposFlow(): Flow<List<String>> = trackDao.getDistinctTemposFlow()

    // --- Statistics Observables ---
    fun getTotalTrackCountFlow(): Flow<Int> = trackDao.getTotalCountFlow()

    fun getLikedCountFlow(): Flow<Int> = trackDao.getLikedCountFlow()

    fun getTotalDurationMsFlow(): Flow<Long?> = trackDao.getTotalDurationMsFlow()

    // --- Audio Scanning & Ingestion ---
    suspend fun discoverAudioFolders(): List<DeviceAudioFolder> = withContext(Dispatchers.IO) {
        scanner.discoverAudioFolders()
    }

    suspend fun getTotalTrackCount(): Int = withContext(Dispatchers.IO) {
        trackDao.getTotalCount()
    }

    suspend fun pruneTracksOutsideFolders(includedFolders: Set<String>): Int = withContext(Dispatchers.IO) {
        if (includedFolders.isEmpty()) return@withContext 0
        val normalizedIncluded = includedFolders
            .map { LocalAudioScanner.normalizeFolderPath(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (normalizedIncluded.isEmpty()) return@withContext 0

        val idsToDelete = trackDao.getAllTracks()
            .filter { track ->
                val parent = LocalAudioScanner.normalizeFolderPath(File(track.filePath).parent)
                parent !in normalizedIncluded
            }
            .map { it.id }

        idsToDelete.chunked(500).forEach { chunk ->
            trackDao.deleteByIds(chunk)
        }
        idsToDelete.size
    }

    fun scanAndSyncTracks(
        includedFolders: Set<String> = emptySet(),
        incremental: Boolean = false
    ): Flow<ScanProgress> = flow {
        val existingPaths = if (incremental) {
            withContext(Dispatchers.IO) { trackDao.getAllFilePaths().toHashSet() }
        } else {
            emptySet()
        }
        scanner.scanDeviceAudio(
            includedFolders = includedFolders,
            existingPaths = existingPaths,
            onBatchReady = { batch ->
                withContext(Dispatchers.IO) {
                    val uniqueBatch = batch.distinctBy { it.filePath }
                    val existingByPath = HashMap<String, TrackEntity>(uniqueBatch.size)
                    uniqueBatch.map { it.filePath }.chunked(500).forEach { pathChunk ->
                        trackDao.getTracksByPaths(pathChunk).forEach { existing ->
                            existingByPath[existing.filePath] = existing
                        }
                    }

                    val toInsert = mutableListOf<TrackEntity>()
                    val toUpdate = mutableListOf<TrackEntity>()
                    for (scanned in uniqueBatch) {
                        val existing = existingByPath[scanned.filePath]
                        if (existing != null) {
                            // Use UPDATE (never REPLACE) so ON DELETE CASCADE won't wipe playlists,
                            // and preserve imported/AI metadata and lyrics settings.
                            toUpdate.add(mergeScannedWithExisting(scanned, existing))
                        } else {
                            toInsert.add(scanned)
                        }
                    }
                    if (toUpdate.isNotEmpty()) {
                        trackDao.updateAll(toUpdate)
                    }
                    if (toInsert.isNotEmpty()) {
                        trackDao.insertAll(toInsert)
                    }
                }
            },
            onScanSeenPaths = { mediaStorePaths ->
                // Remove ghost tracks whose audio files were deleted from device storage
                withContext(Dispatchers.IO) {
                    val staleIds = trackDao.getAllTracks()
                        .filter { it.filePath.isNotBlank() && it.filePath !in mediaStorePaths }
                        .map { it.id }
                    staleIds.chunked(500).forEach { chunk ->
                        trackDao.deleteByIds(chunk)
                    }
                }
            }
        ).collect { progress ->
            emit(progress)
        }
    }.flowOn(Dispatchers.IO)

    // --- Favorites & Lyrics Metadata ---
    suspend fun toggleTrackLike(trackId: Long, isLiked: Boolean) = withContext(Dispatchers.IO) {
        trackDao.setLiked(trackId, isLiked)
    }

    suspend fun updateLyricsOffset(trackId: Long, offsetMs: Int) = withContext(Dispatchers.IO) {
        trackDao.updateLyricsOffset(trackId, offsetMs.coerceIn(-30_000, 30_000))
    }

    suspend fun updateHasLyrics(trackId: Long, hasLyrics: Boolean) = withContext(Dispatchers.IO) {
        trackDao.updateHasLyrics(trackId, hasLyrics)
    }

    suspend fun recordTrackPlay(trackId: Long, playedAt: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        trackDao.recordTrackPlay(trackId, playedAt)
    }

    // --- Playlists Management ---
    fun getAllPlaylistsFlow(): Flow<List<PlaylistEntity>> =
        playlistDao.getAllPlaylistsFlow()

    fun getAllPlaylistsWithTracksFlow(): Flow<List<PlaylistWithTracks>> =
        playlistDao.getAllPlaylistsWithTracksFlow()

    fun getPlaylistWithTracksFlow(playlistId: Long): Flow<PlaylistWithTracks?> =
        playlistDao.getPlaylistWithTracksFlow(playlistId)

    fun getTracksForPlaylistFlow(playlistId: Long): Flow<List<TrackEntity>> =
        playlistDao.getTracksForPlaylistFlow(playlistId)

    fun getPlaylistTrackCountFlow(playlistId: Long): Flow<Int> =
        playlistDao.getTrackCountFlow(playlistId)

    suspend fun createPlaylist(name: String, description: String = ""): Long = withContext(Dispatchers.IO) {
        val entity = PlaylistEntity(name = name.trim(), description = description.trim())
        playlistDao.insertPlaylist(entity)
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        playlistDao.deletePlaylistById(playlistId)
    }

    suspend fun updatePlaylist(playlistId: Long, name: String, description: String) = withContext(Dispatchers.IO) {
        val existing = playlistDao.getPlaylistById(playlistId) ?: return@withContext
        playlistDao.updatePlaylist(
            existing.copy(
                name = name.trim(),
                description = description.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: Long) = withContext(Dispatchers.IO) {
        val currentMax = playlistDao.getMaxPosition(playlistId) ?: -1
        playlistDao.addTrackToPlaylist(
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                trackId = trackId,
                position = currentMax + 1
            )
        )
        playlistDao.updateTimestamp(playlistId)
    }

    suspend fun addTracksToPlaylist(playlistId: Long, trackIds: List<Long>) = withContext(Dispatchers.IO) {
        val currentMax = playlistDao.getMaxPosition(playlistId) ?: -1
        var pos = currentMax + 1
        val crossRefs = trackIds.map { id ->
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                trackId = id,
                position = pos++
            )
        }
        playlistDao.addTracksToPlaylist(crossRefs)
        playlistDao.updateTimestamp(playlistId)
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) = withContext(Dispatchers.IO) {
        playlistDao.removeTrackFromPlaylist(playlistId, trackId)
        playlistDao.updateTimestamp(playlistId)
    }

    companion object {
        /**
         * Preserves imported/AI-tagged metadata, user likes, lyrics state, and dateAdded
         * across local audio rescans while still updating fresh MediaStore fields.
         */
        fun mergeScannedWithExisting(scanned: TrackEntity, existing: TrackEntity): TrackEntity {
            return scanned.copy(
                id = existing.id,
                releaseYear = existing.releaseYear ?: scanned.releaseYear,
                decade = existing.decade?.takeIf { it.isNotBlank() } ?: scanned.decade,
                parentGenre = existing.parentGenre?.takeIf { it.isNotBlank() } ?: scanned.parentGenre,
                genre = existing.genre?.takeIf { it.isNotBlank() } ?: scanned.genre,
                subGenre = existing.subGenre?.takeIf { it.isNotBlank() } ?: scanned.subGenre,
                styles = existing.styles?.takeIf { it.isNotBlank() } ?: scanned.styles,
                mood = existing.mood?.takeIf { it.isNotBlank() } ?: scanned.mood,
                tags = existing.tags?.takeIf { it.isNotBlank() } ?: scanned.tags,
                tempo = existing.tempo?.takeIf { it.isNotBlank() } ?: scanned.tempo,
                bitrate = if (scanned.bitrate > 0) scanned.bitrate else existing.bitrate,
                isLiked = existing.isLiked,
                isAiTagged = existing.isAiTagged,
                hasLyrics = existing.hasLyrics || scanned.hasLyrics,
                lyricsOffsetMs = existing.lyricsOffsetMs,
                playCount = existing.playCount,
                lastPlayedAt = existing.lastPlayedAt,
                dateAdded = existing.dateAdded
            )
        }
    }
}
