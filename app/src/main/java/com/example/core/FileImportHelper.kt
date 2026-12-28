package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

data class ImportedFileResult(
    val displayName: String,
    val contentType: String,
    val extractedText: String,
    val statusNote: String = ""
)

object FileImportHelper {

    fun queryDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    return cursor.getString(idx) ?: "Imported File"
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Imported File"
    }

    fun persistReadPermission(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    fun readDocument(context: Context, uri: Uri): Result<ImportedFileResult> = runCatching {
        val name = queryDisplayName(context, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()

        when {
            mime.startsWith("video/") || ext in setOf("mp4", "mov", "mkv", "webm") -> {
                persistReadPermission(context, uri)
                ImportedFileResult(
                    displayName = name.substringBeforeLast('.').ifBlank { name },
                    contentType = "VIDEO",
                    extractedText = "",
                    statusNote = "Local video linked. Tap Extract Transcript to transcribe offline with Whisper."
                )
            }
            mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "flac", "ogg", "opus", "aac") -> {
                persistReadPermission(context, uri)
                ImportedFileResult(
                    displayName = name.substringBeforeLast('.').ifBlank { name },
                    contentType = "AUDIO",
                    extractedText = "",
                    statusNote = "Audio file linked. Tap Extract Transcript to transcribe offline with Whisper, or import SRT/VTT."
                )
            }
            ext == "srt" -> {
                val raw = readUtf8Text(context, uri)
                ImportedFileResult(
                    displayName = name.substringBeforeLast('.').ifBlank { name },
                    contentType = "SRT",
                    extractedText = raw
                )
            }
            ext == "vtt" -> {
                val raw = readUtf8Text(context, uri)
                ImportedFileResult(
                    displayName = name.substringBeforeLast('.').ifBlank { name },
                    contentType = "VTT",
                    extractedText = raw
                )
            }
            mime == "application/pdf" || ext == "pdf" -> {
                val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Could not read PDF file.")
                val extracted = extractReadablePdfText(rawBytes)
                val note = if (extracted.isBlank()) {
                    "This PDF appears scanned or compressed. Paste text manually or use a plain TXT copy."
                } else {
                    "Extracted plain text segments from PDF. Review and edit if formatting looks unusual."
                }
                ImportedFileResult(
                    displayName = name.substringBeforeLast('.').ifBlank { name },
                    contentType = "PDF",
                    extractedText = extracted,
                    statusNote = note
                )
            }
            else -> {
                val raw = readUtf8Text(context, uri)
                ImportedFileResult(
                    displayName = name.substringBeforeLast('.').ifBlank { name },
                    contentType = "TXT",
                    extractedText = raw
                )
            }
        }
    }

    fun readUtf8Text(context: Context, uri: Uri): String {
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).readText()
        } ?: error("Could not open selected file.")
    }

    /**
     * Lightweight offline fallback extractor for uncompressed PDF text strings inside parentheses.
     * Avoids bundling large native PDF libraries while clearly informing users if a PDF is scanned/compressed.
     */
    private fun extractReadablePdfText(bytes: ByteArray): String {
        val ascii = String(bytes, StandardCharsets.ISO_8859_1)
        val regex = Regex("""\(([^()\\]{2,200})\)\s*Tj""")
        val chunks = regex.findAll(ascii)
            .map { it.groupValues[1].trim() }
            .filter { s -> s.any { it.isLetter() } && s.count { it.code in 32..126 } > s.length * 0.8 }
            .toList()
        return chunks.joinToString(" ").replace(Regex("\\s+"), " ").trim()
    }
}
