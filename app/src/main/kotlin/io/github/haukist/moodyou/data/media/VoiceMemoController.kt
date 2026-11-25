package io.github.haukist.moodyou.data.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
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
) {
  private val appContext = context.applicationContext
  private val recordStartMutex = Mutex()

  private var recorder: MediaRecorder? = null
  private var activeRecordFile: File? = null
  private var activeRelativePath: String? = null
  private var recordStartElapsedMs: Long = 0L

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
    val started = withContext(NonCancellable + ioDispatcher) { prepareAndStartRecorder() }
      ?: return@withLock null
    if (!currentCoroutineContext().isActive) {
      withContext(NonCancellable + ioDispatcher) { discardStartedRecording(started) }
      return@withLock null
    }
    recorder = started.recorder
    activeRecordFile = started.file
    activeRelativePath = started.relativePath
    recordStartElapsedMs = started.startedAtElapsedMs
    started.relativePath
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
      rec.prepare()
      rec.start()
      StartedRecording(rec, file, relativePath, SystemClock.elapsedRealtime())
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
    val duration = (SystemClock.elapsedRealtime() - recordStartElapsedMs).coerceAtLeast(500L)
    recorder = null
    activeRecordFile = null
    activeRelativePath = null

    return runCatching {
      rec.stop()
      rec.release()
      if (discard || path == null || file == null || !file.exists()) {
        file?.delete()
        null
      } else {
        path to duration
      }
    }.getOrElse {
      runCatching { rec.release() }
      file?.delete()
      null
    }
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
      player = created
      playerPrepared = false
      _playingPathState.value = relativePath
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

  private companion object {
    const val TAG = "VoiceMemoController"
  }
}
