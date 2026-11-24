package io.github.haukist.moodyou.data.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Lifecycle-safe wrapper around [MediaRecorder] and [MediaPlayer] for voice memos. */
class VoiceMemoController(private val context: Context) {
  private var recorder: MediaRecorder? = null
  private var activeRecordFile: File? = null
  private var activeRelativePath: String? = null
  private var recordStartMs: Long = 0L

  private var player: MediaPlayer? = null
  var playingPath: String? = null
    private set

  fun startRecording(): String? {
    stopRecording(discard = true)
    stopPlayback()
    val (file, relativePath) = MediaStorageHelper.createVoiceMemoFile(context)
    return runCatching {
      val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        MediaRecorder(context)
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
      recorder = rec
      activeRecordFile = file
      activeRelativePath = relativePath
      recordStartMs = System.currentTimeMillis()
      relativePath
    }.onFailure {
      file.delete()
      recorder = null
      activeRecordFile = null
      activeRelativePath = null
    }.getOrNull()
  }

  /** Stops the active recording and returns `(relativePath, durationMs)`, or null on failure/discard. */
  fun stopRecording(discard: Boolean = false): Pair<String, Long>? {
    val rec = recorder ?: return null
    val path = activeRelativePath
    val file = activeRecordFile
    val duration = (System.currentTimeMillis() - recordStartMs).coerceAtLeast(500L)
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

  fun togglePlayback(
    relativePath: String,
    onCompleted: () -> Unit,
  ): Boolean {
    if (playingPath == relativePath && player != null) {
      stopPlayback()
      onCompleted()
      return false
    }
    stopPlayback()
    val file = MediaStorageHelper.resolveSafeFile(context, relativePath) ?: return false
    if (!file.exists()) return false
    return runCatching {
      val mp = MediaPlayer().apply {
        setDataSource(file.absolutePath)
        setOnCompletionListener {
          stopPlayback()
          onCompleted()
        }
        prepare()
        start()
      }
      player = mp
      playingPath = relativePath
      true
    }.getOrElse {
      stopPlayback()
      false
    }
  }

  fun currentProgressFraction(): Float {
    val mp = player ?: return 0f
    return runCatching {
      val dur = mp.duration
      if (dur <= 0) 0f else (mp.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
    }.getOrDefault(0f)
  }

  fun stopPlayback() {
    player?.let { mp ->
      runCatching {
        if (mp.isPlaying) mp.stop()
      }
      runCatching { mp.release() }
    }
    player = null
    playingPath = null
  }

  fun releaseAll() {
    stopRecording(discard = true)
    stopPlayback()
  }
}
