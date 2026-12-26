package com.rayyan.soundscope.player.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.rayyan.soundscope.player.data.local.entity.TrackEntity
import java.io.File

object MediaItemMapper {

    fun toMediaItem(track: TrackEntity): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumArtist(track.artist)
            .setAlbumTitle(track.album)
            .setGenre(track.genre ?: track.parentGenre)

        track.releaseYear?.takeIf { it in 1900..2100 }?.let {
            metadataBuilder.setReleaseYear(it)
        }

        track.coverUriString?.takeIf { it.isNotBlank() }?.let {
            metadataBuilder.setArtworkUri(Uri.parse(it))
        }

        val mediaUri = when {
            track.contentUriString.isNotBlank() -> Uri.parse(track.contentUriString)
            track.filePath.isNotBlank() -> Uri.fromFile(File(track.filePath))
            else -> Uri.EMPTY
        }

        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(mediaUri)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }
}
