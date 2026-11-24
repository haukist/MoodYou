package io.github.haukist.moodyou.data.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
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
      val msg = "選択されたフォルダへの書き込み権限がありません"
      preferencesRepository.recordAutoBackupResult(System.currentTimeMillis(), msg, success = false)
      return@withContext SafBackupResult(false, message = msg)
    }

    return@withContext try {
      val (zipBytes, entryCount) = backupManager.exportBackupZipBytes()
      val passphrase: CharArray? = if (prefs.autoBackupEncryptEnabled) {
        KeystorePassphraseVault.unwrap(prefs.autoBackupEncryptedPassphrase)
          ?.takeIf { it.isNotEmpty() }
          ?: run {
            val msg = "自動暗号化パスフレーズが復号できませんでした"
            preferencesRepository.recordAutoBackupResult(System.currentTimeMillis(), msg, success = false)
            return@withContext SafBackupResult(false, message = msg)
          }
      } else {
        null
      }

      val isEncrypted = passphrase != null
      val outBytes = try {
        if (passphrase != null) {
          BackupCrypto.encrypt(zipBytes, passphrase)
        } else {
          zipBytes
        }
      } finally {
        passphrase?.fill('\u0000')
      }

      val stamp = LocalDateTime.now().format(TIMESTAMP_FMT)
      val fileName = if (isEncrypted) "${FILE_PREFIX}$stamp.moodyou.enc" else "${FILE_PREFIX}$stamp.zip"
      val mimeType = if (isEncrypted) "application/octet-stream" else "application/zip"
      val created = folder.createFile(mimeType, fileName)
        ?: throw IllegalStateException("バックアップファイルを作成できませんでした")

      try {
        context.contentResolver.openOutputStream(created.uri, "w")?.use { it.write(outBytes) }
          ?: throw IllegalStateException("ファイル出力ストリームを開けませんでした")
      } catch (e: Exception) {
        runCatching { created.delete() }
        throw e
      }

      pruneOldGenerations(folder)

      val now = System.currentTimeMillis()
      val status = "${if (isEncrypted) "暗号化" else "ZIP"}保存済み ($entryCount 件)"
      preferencesRepository.recordAutoBackupResult(now, status, success = true)
      SafBackupResult(
        success = true,
        fileName = created.name ?: fileName,
        entryCount = entryCount,
        encrypted = isEncrypted,
        message = "SAFフォルダに自動バックアップを保存しました（$status）",
      )
    } catch (e: Exception) {
      val msg = "自動バックアップ失敗: ${e.message ?: "不明なエラー"}"
      preferencesRepository.recordAutoBackupResult(System.currentTimeMillis(), msg, success = false)
      SafBackupResult(false, message = msg)
    }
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
      }
    }
  }
}
