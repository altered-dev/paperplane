package tv.airplay.music.domain.playback

import tv.airplay.domain.MusicCommand

fun musicRateCommand(playing: Boolean, supported: (MusicCommand) -> Boolean): MusicCommand? {
    val direct = if (playing) MusicCommand.PLAY else MusicCommand.PAUSE
    if (supported(direct)) return direct
    return MusicCommand.TOGGLE.takeIf(supported)
}

