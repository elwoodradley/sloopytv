package tv.sloopy.core.player

/**
 * Notices a live stream that has stopped without saying so. The player library only reports a
 * failure when the connection breaks or the server answers badly; a feed that goes quiet with the
 * socket open, trickles a few bytes, or keeps sending audio with no video frames leaves the
 * player buffering or "playing" a still picture for ever, and the viewer's only cure is to
 * change channel and back. Fed a tick every couple of seconds, this says when to do that for them.
 *
 * Two signs: buffering that lasts [bufferingMs] without a break, or the rendered-frame count of a
 * stream with video not moving for [frozenMs] while the player claims to be playing. After a
 * verdict the clocks start again, so a stream that stays stuck gets one verdict per period.
 */
class StallWatch(private val bufferingMs: Long = 10_000, private val frozenMs: Long = 8_000) {
    enum class Verdict { OK, BUFFERING, FROZEN }

    private var bufferingSince = -1L
    private var frames = -1L
    private var framesChangedAt = -1L

    /** Call when a stream is (re)opened, so the old stream's counts do not condemn the new one. */
    fun reset() { bufferingSince = -1; frames = -1; framesChangedAt = -1 }

    /**
     * @param now a monotonic clock in ms.
     * @param buffering the player is waiting for data and the viewer wants it playing.
     * @param playing the player says it is playing.
     * @param rendered video frames rendered so far on this stream, or null when the stream has
     *   no video (radio) or the count is not known yet.
     */
    fun tick(now: Long, buffering: Boolean, playing: Boolean, rendered: Long?): Verdict {
        if (buffering) {
            if (bufferingSince < 0) bufferingSince = now
            if (now - bufferingSince >= bufferingMs) { bufferingSince = now; return Verdict.BUFFERING }
        } else bufferingSince = -1
        if (playing && rendered != null) {
            if (rendered != frames) { frames = rendered; framesChangedAt = now }
            else if (now - framesChangedAt >= frozenMs) { framesChangedAt = now; return Verdict.FROZEN }
        } else { frames = -1; framesChangedAt = -1 }
        return Verdict.OK
    }
}
