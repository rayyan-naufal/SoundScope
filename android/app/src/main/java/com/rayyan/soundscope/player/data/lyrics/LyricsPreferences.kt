package com.rayyan.soundscope.player.data.lyrics

import android.content.Context

class LyricsPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun getDefaultProvider(): LyricsProvider {
        val raw = prefs.getString(KEY_DEFAULT_PROVIDER, LyricsProvider.LRCLIB.id)
        return LyricsProvider.fromId(raw)
    }

    fun setDefaultProvider(provider: LyricsProvider) {
        prefs.edit().putString(KEY_DEFAULT_PROVIDER, provider.id).apply()
    }

    companion object {
        private const val PREFS_NAME = "soundscope_lyrics_prefs"
        private const val KEY_DEFAULT_PROVIDER = "default_lyrics_provider"
    }
}
