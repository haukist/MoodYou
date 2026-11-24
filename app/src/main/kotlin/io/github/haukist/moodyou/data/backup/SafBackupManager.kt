package io.github.haukist.moodyou.data.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import io.github.haukist.moodyou.data.preferences.AutoBackupEncryptionConfig
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class SafBackupResult(
  val success: Boolean,
  val fileName: String? = null,
  val entryCount: Int = 0,
  val encrypted: Boolean = false,
  val message: String,
)

object SafBackupManager {
  private const val TAG = "SafBackupManager"
  private const val FILE_PREFIX = "moodyou_auto_"
  private const val MAX_GENERATIONS = 5
  private val TIMESTAMP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

  suspend fun performBackup(
    context: Context,
    backupManager: BackupManager,
    preferencesRepository: UserPreferencesRepository,
  ): SafBackupResult = withContext(Dispatchers.IO) {
    val prefs = preferencesRepository.getCurrent()
    val rawUri = prefs.autoBackupFolderUri
    if (rawUri.isNullOrBlank()) {
      return@withContext SafBackupResult(false, message = "バックアップ先フォルダが未設定です")
    }

    val treeUri = runCatching { Uri.parse(rawUri) }.getOrNull()
      ?: return@withContext SafBackupResult(false, message = "フォルダURIが不正です")
    val folder = DocumentFile.fromTreeUri(context, treeUri)
    if (folder == null || !folder.exists() || !folder.canWrite()) {
      return@withContext recordFailure(preferencesRepository, "選択されたフォルダへの書き込み権限がありません")
    }

    executeArchiveBackup(context, backupManager, preferencesRepository, folder)
  }

  private suspend fun executeArchiveBackup(
    context: Context,
    backupManager: BackupManager,
    preferencesRepository: UserPreferencesRepository,
    folder: DocumentFile,
  ): SafBackupResult = try {
    val encryptionConfig = preferencesRepository.getAutoBackupEncryptionConfigStrict()
    if (encryptionConfig.enabled && encryptionConfig.encryptedPassphrase.isNullOrBlank()) {
      recordFailure(preferencesRepository, "自動暗号化パスフレーズが未設定です")
    } else {
      val (zipBytes, entryCount) = backupManager.exportBackupZipBytes()
      writeAndRecordBackup(context, preferencesRepository, folder, zipBytes, entryCount, encryptionConfig)
    }
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    recordFailure(preferencesRepository, "自動バックアップ失敗: ${e.message ?: "不明なエラー"}")
  }

  private suspend fun writeAndRecordBackup(
    context: Context,
    preferencesRepository: UserPreferencesRepository,
    folder: DocumentFile,
    zipBytes: ByteArray,
    entryCount: Int,
    encryptionConfig: AutoBackupEncryptionConfig,
  ): SafBackupResult {
    val isEncrypted = encryptionConfig.enabled
    try {
      val outBytes = buildPayloadBytes(zipBytes, encryptionConfig)
        ?: return recordFailure(preferencesRepository, "自動暗号化パスフレーズが復号できませんでした")

      val stamp = LocalDateTime.now().format(TIMESTAMP_FMT)
      val fileName = if (isEncrypted) "${FILE_PREFIX}$stamp.moodyou.enc" else "${FILE_PREFIX}$stamp.zip"
      val mimeType = if (isEncrypted) "application/octet-stream" else "application/zip"
      val created = writeDocumentBytes(context, folder, mimeType, fileName, outBytes)

      runCatching { pruneOldGenerations(folder) }
        .onFailure { Log.w(TAG, "Failed to prune old auto-backup generations", it) }

      val status = "${if (isEncrypted) "暗号化" else "ZIP"}保存済み ($entryCount 件)"
      preferencesRepository.recordAutoBackupResult(System.currentTimeMillis(), status, success = true)
      return SafBackupResult(
        success = true,
        fileName = created.name ?: fileName,
        entryCount = entryCount,
        encrypted = isEncrypted,
        message = "SAFフォルダに自動バックアップを保存しました（$status）",
      )
    } finally {
      zipBytes.fill(0)
    }
  }

  private fun buildPayloadBytes(
    zipBytes: ByteArray,
    encryptionConfig: AutoBackupEncryptionConfig,
  ): ByteArray? {
    if (!encryptionConfig.enabled) return zipBytes
    val passphrase = KeystorePassphraseVault.unwrap(encryptionConfig.encryptedPassphrase)
      ?.takeIf { it.isNotEmpty() }
      ?: return null
    return try {
      BackupCrypto.encrypt(zipBytes, passphrase)
    } finally {
      passphrase.fill('\u0000')
    }
  }

  private fun writeDocumentBytes(
    context: Context,
    folder: DocumentFile,
    mimeType: String,
    fileName: String,
    bytes: ByteArray,
  ): DocumentFile {
    val created = folder.createFile(mimeType, fileName)
      ?: throw IllegalStateException("バックアップファイルを作成できませんでした")
    try {
      context.contentResolver.openOutputStream(created.uri, "w")?.use { it.write(bytes) }
        ?: throw IllegalStateException("ファイル出力ストリームを開けませんでした")
      return created
    } catch (t: Throwable) {
      runCatching { created.delete() }
        .onFailure { Log.w(TAG, "Failed to delete incomplete auto-backup file", it) }
      throw t
    }
  }

  private suspend fun recordFailure(
    preferencesRepository: UserPreferencesRepository,
    message: String,
  ): SafBackupResult {
    preferencesRepository.recordAutoBackupResult(System.currentTimeMillis(), message, success = false)
    return SafBackupResult(false, message = message)
  }

  private fun pruneOldGenerations(folder: DocumentFile) {
    val autoFiles = folder.listFiles()
      .filter { file ->
        val name = file.name ?: return@filter false
        file.isFile && file.length() > 0L && name.startsWith(FILE_PREFIX) &&
          (name.endsWith(".zip") || name.endsWith(".moodyou.enc"))
      }
      .sortedByDescending { it.name ?: "" }

    if (autoFiles.size > MAX_GENERATIONS) {
      autoFiles.drop(MAX_GENERATIONS).forEach { old ->
        runCatching { old.delete() }
          .onFailure { Log.w(TAG, "Failed to prune old backup ${old.name}", it) }
      }
    }
  }
}
