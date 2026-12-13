package app.applepatches.patches.applemusic

import app.morphe.patcher.patch.bytecodePatch

private val lyricsSettingsResources = settingsStrings("lyrics", "applepatches_lrclib_lyrics")

internal val lyricsSettingsPatch = bytecodePatch {
    dependsOn(lyricsSettingsResources, appleMusicSettingsPatch)

    execute {
        enableSettingsEntry("lyrics")
        preserveLargerTextPreference()
    }
}
