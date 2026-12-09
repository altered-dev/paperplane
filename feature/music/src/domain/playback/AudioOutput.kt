package tv.airplay.music.domain.playback

fun audiblyPlaying(intendsPlayback: Boolean, outputStarted: Boolean, focusInterrupted: Boolean): Boolean =
    intendsPlayback && outputStarted && !focusInterrupted
