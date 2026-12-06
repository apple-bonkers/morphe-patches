package app.applepatches.patches.applemusic

import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val lrcRedLyricsPatch = bytecodePatch(
    name = "lrc.red lyrics",
    description = "Loads synced word/line TTML, Lyricsfile, and LRC lyrics from lrc.red alongside local LRC files, pasted lyrics, per-song overrides, timing offsets, LRC export, and a source indicator.",
) {
    dependsOn(externalLyricsBasePatch)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        enableLyricsFeature("lrcRed")
    }
}
