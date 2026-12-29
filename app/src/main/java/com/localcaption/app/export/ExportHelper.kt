package com.localcaption.app.export

import com.localcaption.app.R
import com.localcaption.app.localText

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.localcaption.app.data.db.SessionEntity
import com.localcaption.app.data.prefs.AppSettings
import com.localcaption.app.data.repository.TranscriptionRepository
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ShareFormat(private val labelRes: Int, val mimeType: String) {
    TXT(R.string.file_plain_text_txt, "text/plain"),
    SRT(R.string.file_subtitles_srt, "application/x-subrip"),
    WAV(R.string.file_original_audio_wav, "audio/wav");

    val label: String get() = localText(labelRes)
}

object ExportHelper {
    /** Call on Dispatchers.IO. Only generated subtitles need a temporary directory. */
    suspend fun createShareIntent(
        context: Context,
        sessions: List<SessionEntity>,
        format: ShareFormat,
        repository: TranscriptionRepository,
        settings: AppSettings,
    ): Intent {
        require(sessions.isNotEmpty())
        val directory by lazy {
            val root = File(context.cacheDir, "exports").apply { mkdirs() }
            Files.createTempDirectory(root.toPath(), "share-").toFile()
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val uris = sessions.mapIndexed { index, session ->
            val prefix = if (sessions.size > 1) "${index + 1}_" else ""
            val title = sanitizeFileName(session.title).take(64)
            val name = "$prefix${title}_$stamp.${format.name.lowercase(Locale.ROOT)}"
            val file = if (format == ShareFormat.WAV) {
                check(session.endedAt != null) { localText(R.string.file_stop_recording_first, session.title) }
                checkNotNull(session.audioFilePath?.let { File(it) }?.takeIf { it.isFile && it.canRead() }) {
                    localText(R.string.file_original_audio_missing_for, session.title)
                }
            } else {
                val speakers = repository.getSpeakers(session.id).associate { it.id to com.localcaption.app.speakerName(it.label) }
                val segments = repository.getSegments(session.id)
                val content = if (format == ShareFormat.SRT) {
                    formatSrt(segments, speakers, includeSpeaker = settings.exportIncludeSpeaker)
                } else {
                    formatTxt(segments, speakers, settings.exportIncludeTimestamps, settings.exportIncludeSpeaker)
                }
                require(content.isNotBlank()) { localText(R.string.file_no_captions_to_share_for, session.title) }
                File(directory, name).apply { writeText(content, Charsets.UTF_8) }
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file, name)
        }
        val single = uris.size == 1
        return Intent(if (single) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = format.mimeType
            if (single) {
                putExtra(Intent.EXTRA_STREAM, uris.first())
                putExtra(Intent.EXTRA_SUBJECT, sessions.first().title)
            } else {
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            clipData = ClipData.newUri(context.contentResolver, format.label, uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun sanitizeFileName(title: String): String = title
        .map { if (it.isISOControl() || it in "\\/:*?\"<>|") '_' else it }
        .joinToString("")
        .replace(Regex("_{2,}"), "_")
        .trim('.', ' ')
        .ifBlank { "caption" }
}
