package CelSuite.HenryJayz.Cellium.core

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * The Android system SpeechRecognizer (Google app) plays its own fixed "ding"
 * whenever startListening() is called. There is no public API to turn it off,
 * so we briefly mute the media + notification streams around the recognizer
 * start, restore the user's exact volumes right after, and play Cel's own
 * chosen assistant start-up sound in the freed-up slot.
 */
object SttBeepSilencer {
    private val handler = Handler(Looper.getMainLooper())
    private var savedMusic = -1
    private var savedNotif = -1
    private var pendingRestore: Runnable? = null

    @Synchronized
    private fun muteNow(context: Context) {
        if (savedMusic >= 0) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            savedMusic = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            savedNotif = am.getStreamVolume(AudioManager.STREAM_NOTIFICATION)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
        }
    }

    @Synchronized
    private fun restoreNow(context: Context) {
        if (savedMusic < 0) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        runCatching {
            am?.setStreamVolume(AudioManager.STREAM_MUSIC, savedMusic.coerceAtLeast(0), 0)
            am?.setStreamVolume(AudioManager.STREAM_NOTIFICATION, savedNotif.coerceAtLeast(0), 0)
        }
        savedMusic = -1
        savedNotif = -1
    }

    /** Call immediately before SpeechRecognizer.startListening(). */
    fun muteForStart(context: Context, restoreAfterMs: Long = 700L) {
        val app = context.applicationContext
        muteNow(app)
        pendingRestore?.let { handler.removeCallbacks(it) }
        val restore = Runnable { restoreNow(app) }
        pendingRestore = restore
        handler.postDelayed(restore, restoreAfterMs.coerceIn(200L, 2_000L))
    }

    /** Restore volumes right away (e.g. when leaving Live Mode or stopping the service). */
    fun restore(context: Context) {
        val app = context.applicationContext
        pendingRestore?.let { handler.removeCallbacks(it) }
        pendingRestore = null
        restoreNow(app)
    }

    /**
     * Play the user's chosen assistant start-up sound once the muted window is
     * over. Uses [fromPrefs] so the latest selection always wins.
     */
    fun playChimeAfterRestore(
        context: Context,
        soundEngine: CelliumSoundEngine,
        fromPrefs: CelSuite.HenryJayz.Cellium.core.CelliumPreferences,
        delayMs: Long = 760L,
    ) {
        val app = context.applicationContext
        handler.postDelayed({
            runCatching {
                soundEngine.enabled = fromPrefs.soundsEnabled
                soundEngine.hapticsEnabled = fromPrefs.hapticsEnabled
                soundEngine.masterVolume = fromPrefs.sfxVolume
                soundEngine.startupSoundId = fromPrefs.startupSoundId
                soundEngine.startupSoundCustomPath = fromPrefs.startupSoundCustomPath
                soundEngine.startupSoundShuffleEnabled = fromPrefs.startupSoundShuffleEnabled
                soundEngine.startupSoundExcludedIds = fromPrefs.startupSoundExcludedIds
                soundEngine.deletedStartupSoundIds = fromPrefs.deletedStartupSoundIds
                soundEngine.playAssistantSummon()
            }
        }, delayMs.coerceIn(0L, 3_000L))
    }
}
