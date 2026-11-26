package io.github.haukist.moodyou.data.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lifecycle-safe wrapper around [MediaRecorder] and [MediaPlayer] for voice memos.
 *
 * Threading: public methods are called from the main thread. Blocking native setup
 * (`MediaRecorder.prepare()/start()`) runs on [ioDispatcher], and playback uses
 * `MediaPlayer.prepareAsync()` so neither blocks the UI thread.
 */
class VoiceMemoController(
  context: Context,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  /** Longest single recording; it stops on its own at this length. */
  val maxRecordingMs: Long = MAX_RECORDING_MS,
) {
  init {
    // MediaRecorder treats 0 or less as "no limit" and takes an Int.
    require(maxRecordingMs in 1L..Int.MAX_VALUE.toLong()) { "maxRecordingMs out of range: $maxRecordingMs" }
  }

  private val appContext = context.applicationContext
  private val recordStartMutex = Mutex()

  private var recorder: MediaRecorder? = null
  private var activeRecordFile: File? = null
  private var activeRelativePath: String? = null
  private var recordStartElapsedMs: Long = 0L
  private var activeLimitFlag: AtomicBoolean? = null
  private var recordingFocus: AudioFocusRequest? = null
  private val _recordingAutoStopCount = MutableStateFlow(0)

  /**
   * Incremented whenever a recording stops on its own at [maxRecordingMs]. The file is kept;
   * the UI should call [stopRecording] to collect it.
   */
  val recordingAutoStopCount: StateFlow<Int> = _recordingAutoStopCount.asStateFlow()

  private val audioFocus = SpeechAudioFocus(appContext.getSystemService(AudioManager::class.java))
  private var playbackFocus: AudioFocusRequest? = null

  private var player: MediaPlayer? = null
  private var playerPrepared: Boolean = false
  private val _playingPathState = MutableStateFlow<String?>(null)

  /** Relative path of the memo currently playing (or preparing), observable by UI. */
  val playingPathState: StateFlow<String?> = _playingPathState.asStateFlow()

  val playingPath: String?
    get() = _playingPathState.value

  private class StartedRecording(
    val recorder: MediaRecorder,
    val file: File,
    val relativePath: String,
    val startedAtElapsedMs: Long,
    /** Set by the recorder's info listener, which is attached before recording starts. */
    val limitReached: AtomicBoolean,
  )

  /**
   * Starts a new recording and returns its relative path, or null on failure.
   *
   * If the calling coroutine is cancelled while the recorder is being prepared off the main
   * thread (e.g. the editor is disposed), the just-started recorder is stopped and its file
   * deleted so no recorder is left running unattended.
   */
  suspend fun startRecording(): String? = recordStartMutex.withLock {
    stopRecording(discard = true)
    stopPlayback()
    // Taken before starting so other apps' audio is already paused when the microphone opens.
    // Recording keeps going if another app takes the focus later.
    val focus = audioFocus.request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE) {}
    val started = withContext(NonCancellable + ioDispatcher) { prepareAndStartRecorder() }
    if (started == null || !currentCoroutineContext().isActive) {
      started?.let { withContext(NonCancellable + ioDispatcher) { discardStartedRecording(it) } }
      audioFocus.abandon(focus)
      return@withLock null
    }
    recorder = started.recorder
    activeRecordFile = started.file
    activeRelativePath = started.relativePath
    recordStartElapsedMs = started.startedAtElapsedMs
    activeLimitFlag = started.limitReached
    recordingFocus = focus
    // The limit may already have been hit before this point (very short limits).
    if (started.limitReached.get()) onRecordingLimitReached()
    started.relativePath
  }

  private fun onRecordingLimitReached() {
    audioFocus.abandon(recordingFocus)
    recordingFocus = null
    _recordingAutoStopCount.value += 1
  }

  private fun prepareAndStartRecorder(): StartedRecording? {
    val (file, relativePath) = try {
      MediaStorageHelper.createVoiceMemoFile(appContext)
    } catch (e: Exception) {
      Log.w(TAG, "Failed to allocate voice memo file", e)
      return null
    }
    var rec: MediaRecorder? = null
    return try {
      rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        MediaRecorder(appContext)
      } else {
        @Suppress("DEPRECATION")
        MediaRecorder()
      }
      rec.setAudioSource(MediaRecorder.AudioSource.MIC)
      rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
      rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
      rec.setAudioEncodingBitRate(96_000)
      rec.setAudioSamplingRate(44_100)
      rec.setOutputFile(file.absolutePath)
      // Bounds a forgotten recording (~22 MB at 96 kbps) so it stays well within backup limits.
      rec.setMaxDuration(maxRecordingMs.toInt())
      val limitReached = AtomicBoolean(false)
      // Attached before start() so the event cannot be missed. Events are delivered on the main
      // looper because this thread has none.
      rec.setOnInfoListener { mr, what, _ ->
        if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED && !limitReached.getAndSet(true)) {
          if (mr === recorder) onRecordingLimitReached()
        }
      }
      rec.prepare()
      rec.start()
      StartedRecording(rec, file, relativePath, SystemClock.elapsedRealtime(), limitReached)
    } catch (e: Exception) {
      Log.w(TAG, "Failed to start voice memo recording", e)
      rec?.let { runCatching { it.release() } }
      file.delete()
      null
    }
  }

  private fun discardStartedRecording(started: StartedRecording) {
    runCatching { started.recorder.stop() }
    runCatching { started.recorder.release() }
    started.file.delete()
  }

  /** Stops the active recording and returns `(relativePath, durationMs)`, or null on failure/discard. */
  fun stopRecording(discard: Boolean = false): Pair<String, Long>? {
    val rec = recorder ?: return null
    val path = activeRelativePath
    val file = activeRecordFile
    val elapsed = SystemClock.elapsedRealtime() - recordStartElapsedMs
    // The native recorder can finish at the limit before its info event reaches the main thread,
    // so reaching the limit by elapsed time counts as well.
    val limitReached = activeLimitFlag?.get() == true || elapsed >= maxRecordingMs
    val duration = if (limitReached) maxRecordingMs else elapsed.coerceAtLeast(500L)
    recorder = null
    activeRecordFile = null
    activeRelativePath = null
    activeLimitFlag = null
    audioFocus.abandon(recordingFocus)
    recordingFocus = null

    // After MAX_DURATION_REACHED the recorder has already finalized the file and stop() fails; the
    // recording must be kept in that case rather than thrown away.
    val stopped = limitReached || runCatching { rec.stop() }.isSuccess
    runCatching { rec.release() }
    val output = file?.takeIf { stopped && !discard && it.exists() }
    if (output == null || path == null) {
      file?.delete()
      return null
    }
    return path to duration
  }

  /**
   * Toggles playback of [relativePath]. Returns true when playback was requested (preparation
   * continues asynchronously), false when playback stopped or could not be started.
   * Completion and asynchronous failures are reported through [playingPathState].
   */
  fun togglePlayback(relativePath: String): Boolean {
    if (playingPath == relativePath && player != null) {
      stopPlayback()
      return false
    }
    stopPlayback()
    val file = MediaStorageHelper.resolveSafeFile(appContext, relativePath) ?: return false
    if (!file.isFile) return false
    var mp: MediaPlayer? = null
    return try {
      val created = MediaPlayer()
      mp = created
      created.setDataSource(file.absolutePath)
      created.setOnPreparedListener { prepared ->
        if (player === prepared) {
          playerPrepared = true
          runCatching { prepared.start() }.onFailure { stopPlayback() }
        }
      }
      created.setOnCompletionListener { done ->
        if (player === done) stopPlayback()
      }
      created.setOnErrorListener { failed, what, extra ->
        Log.w(TAG, "Voice memo playback error what=$what extra=$extra")
        if (player === failed) stopPlayback()
        true
      }
      created.setAudioAttributes(
        AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_MEDIA)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
          .build(),
      )
      player = created
      playerPrepared = false
      _playingPathState.value = relativePath
      // Pause other audio while a memo plays, and stop when another app takes the focus.
      playbackFocus = audioFocus.request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
          if (player === created) stopPlayback()
        }
      }
      created.prepareAsync()
      true
    } catch (e: Exception) {
      Log.w(TAG, "Failed to start voice memo playback", e)
      if (player === mp) {
        stopPlayback()
      } else {
        mp?.let { runCatching { it.release() } }
      }
      false
    }
  }

  fun currentProgressFraction(): Float {
    val mp = player ?: return 0f
    if (!playerPrepared) return 0f
    return runCatching {
      val dur = mp.duration
      if (dur <= 0) 0f else (mp.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
    }.getOrDefault(0f)
  }

  fun stopPlayback() {
    val mp = player
    player = null
    playerPrepared = false
    _playingPathState.value = null
    audioFocus.abandon(playbackFocus)
    playbackFocus = null
    // release() is valid in every MediaPlayer state (including Preparing) and stops playback.
    mp?.let { runCatching { it.release() } }
  }

  /** Stops playback only when the currently playing memo is one of [relativePaths]. */
  fun stopPlaybackIfPlaying(relativePaths: Collection<String>) {
    val current = playingPath ?: return
    if (current in relativePaths) stopPlayback()
  }

  fun releaseAll() {
    stopRecording(discard = true)
    stopPlayback()
  }

  companion object {
    private const val TAG = "VoiceMemoController"

    /** Longest single voice memo; recording stops on its own at this length. */
    const val MAX_RECORDING_MS = 30L * 60L * 1000L
  }
}

/** Audio focus for voice memos (speech). Best effort: a denial never blocks recording or playback. */
private class SpeechAudioFocus(private val audioManager: AudioManager?) {
  fun request(gain: Int, onChange: (Int) -> Unit): AudioFocusRequest? {
    val manager = audioManager ?: return null
    val attributes = AudioAttributes.Builder()
      .setUsage(AudioAttributes.USAGE_MEDIA)
      .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
      .build()
    val request = AudioFocusRequest.Builder(gain)
      .setAudioAttributes(attributes)
      .setOnAudioFocusChangeListener(onChange, Handler(Looper.getMainLooper()))
      .build()
    return request.takeIf { manager.requestAudioFocus(it) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED }
  }

  fun abandon(request: AudioFocusRequest?) {
    request?.let { audioManager?.abandonAudioFocusRequest(it) }
  }
}
