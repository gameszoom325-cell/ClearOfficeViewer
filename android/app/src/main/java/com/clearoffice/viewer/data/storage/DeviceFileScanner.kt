package com.clearoffice.viewer.data.storage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.clearoffice.viewer.data.model.DeviceFileItem
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.StorageLocationSummary
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class OpenedDocumentInfo(
    val documentKey: String,
    val uri: Uri,
    val localFile: File,
    val displayName: String,
    val extension: String,
    val kind: DocumentKind,
    val sizeBytes: Long,
    val canWriteOriginal: Boolean
)

class DeviceFileScanner(private val context: Context) {

    fun importedDirectory(): File {
        val dir = File(context.filesDir, "imported")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasMediaImageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            hasAllFilesAccess()
        }
    }

    fun getStorageLocations(): List<StorageLocationSummary> {
        val externalRoot = Environment.getExternalStorageDirectory()
        val stat = runCatching { StatFs(externalRoot.absolutePath) }.getOrNull()
        val freeBytes = stat?.availableBytes ?: 0L
        val totalBytes = stat?.totalBytes ?: 0L
        val internalSummary = if (totalBytes > 0) {
            "${formatGb(freeBytes)} free of ${formatGb(totalBytes)}"
        } else {
            "Phone internal storage"
        }

        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val documentsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val importedDir = importedDirectory()

        val downloadsCount = countSupportedFiles(downloadsDir)
        val documentsCount = countSupportedFiles(documentsDir)
        val importedCount = countSupportedFiles(importedDir)

        return listOf(
            StorageLocationSummary(
                id = "internal",
                title = "Internal storage",
                subtitle = internalSummary,
                iconName = "smartphone",
                directoryPath = externalRoot.absolutePath
            ),
            StorageLocationSummary(
                id = "downloads",
                title = "Downloads",
                subtitle = if (downloadsCount > 0) "$downloadsCount supported files" else "Browse Downloads",
                iconName = "download",
                directoryPath = downloadsDir.absolutePath
            ),
            StorageLocationSummary(
                id = "documents",
                title = "Documents",
                subtitle = if (documentsCount > 0) "$documentsCount supported files" else "Browse Documents",
                iconName = "folder",
                directoryPath = documentsDir.absolutePath
            ),
            StorageLocationSummary(
                id = "imported",
                title = "Imported files",
                subtitle = "$importedCount files · Offline available",
                iconName = "drive_file_move",
                directoryPath = importedDir.absolutePath
            )
        )
    }

    fun listDirectory(directoryPath: String, filterKind: DocumentKind? = null): List<DeviceFileItem> {
        val dir = File(directoryPath)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val children = dir.listFiles() ?: return emptyList()

        val items = mutableListOf<DeviceFileItem>()
        for (file in children) {
            if (file.name.startsWith(".")) continue
            if (file.isDirectory) {
                items.add(
                    DeviceFileItem(
                        id = file.absolutePath,
                        uri = Uri.fromFile(file),
                        filePath = file.absolutePath,
                        displayName = file.name,
                        extension = "",
                        kind = DocumentKind.UNKNOWN,
                        sizeBytes = 0L,
                        lastModifiedEpochMs = file.lastModified(),
                        isDirectory = true,
                        sourceLabel = directoryPath
                    )
                )
            } else if (DocumentKind.isSupportedFileName(file.name)) {
                val kind = DocumentKind.fromFileName(file.name)
                if (filterKind == null || kind == filterKind) {
                    items.add(file.toDeviceFileItem(directoryPath))
                }
            }
        }

        // Also supplement via MediaStore when browsing public Downloads / Documents without MANAGE_EXTERNAL_STORAGE
        if (items.none { !it.isDirectory } && directoryPath != importedDirectory().absolutePath) {
            items.addAll(queryMediaStoreDocuments(filterKind, directoryFilter = dir.name))
        }

        return items.sortedWith(
            compareByDescending<DeviceFileItem> { it.isDirectory }
                .thenByDescending { it.lastModifiedEpochMs }
        )
    }

    fun scanAllDeviceDocuments(filterKind: DocumentKind? = null, limit: Int = 150): List<DeviceFileItem> {
        val byPath = LinkedHashMap<String, DeviceFileItem>()

        // 1. Always include imported app-private documents
        listDirectory(importedDirectory().absolutePath, filterKind)
            .filter { !it.isDirectory }
            .forEach { byPath[it.id] = it }

        // 2. Direct scan if permission granted
        if (hasAllFilesAccess()) {
            val dirs = listOf(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
            )
            for (d in dirs) {
                collectFilesRecursive(d, filterKind, maxDepth = 3, out = byPath, limit = limit)
                if (byPath.size >= limit) break
            }
        }

        // 3. MediaStore query for visible documents & images
        queryMediaStoreDocuments(filterKind, directoryFilter = null, limit = limit).forEach { item ->
            byPath.putIfAbsent(item.id, item)
        }

        return byPath.values
            .sortedByDescending { it.lastModifiedEpochMs }
            .take(limit)
    }

    private fun collectFilesRecursive(
        dir: File,
        filterKind: DocumentKind?,
        maxDepth: Int,
        out: MutableMap<String, DeviceFileItem>,
        limit: Int
    ) {
        if (maxDepth < 0 || out.size >= limit || !dir.exists() || !dir.isDirectory) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (out.size >= limit) break
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) {
                collectFilesRecursive(f, filterKind, maxDepth - 1, out, limit)
            } else if (DocumentKind.isSupportedFileName(f.name)) {
                val kind = DocumentKind.fromFileName(f.name)
                if (filterKind == null || kind == filterKind) {
                    out.putIfAbsent(f.absolutePath, f.toDeviceFileItem(dir.name))
                }
            }
        }
    }

    private fun queryMediaStoreDocuments(
        filterKind: DocumentKind?,
        directoryFilter: String?,
        limit: Int = 100
    ): List<DeviceFileItem> {
        val results = mutableListOf<DeviceFileItem>()
        val contentUri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(
                contentUri,
                projection,
                null,
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val dataIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)

                while (cursor.moveToNext() && results.size < limit) {
                    val name = cursor.getString(nameIdx) ?: continue
                    val path = cursor.getString(dataIdx)
                    if (!directoryFilter.isNullOrBlank() && path != null &&
                        !path.contains("/$directoryFilter/", ignoreCase = true)
                    ) {
                        continue
                    }
                    val mime = cursor.getString(mimeIdx)
                    val kind = DocumentKind.fromFileName(name, mime)
                    if (kind == DocumentKind.UNKNOWN) continue
                    if (filterKind != null && kind != filterKind) continue

                    val rowId = cursor.getLong(idIdx)
                    val uri = Uri.withAppendedPath(contentUri, rowId.toString())
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                    val modifiedMs = cursor.getLong(modIdx) * 1000L
                    val sizeBytes = cursor.getLong(sizeIdx)

                    results.add(
                        DeviceFileItem(
                            id = path ?: uri.toString(),
                            uri = uri,
                            filePath = path,
                            displayName = name,
                            extension = ext,
                            kind = kind,
                            sizeBytes = sizeBytes,
                            lastModifiedEpochMs = modifiedMs,
                            isDirectory = false,
                            sourceLabel = directoryFilter ?: "Device"
                        )
                    )
                }
            }
        }
        return results
    }

    fun prepareDocumentForOpening(uri: Uri, persistImportCopy: Boolean = false): OpenedDocumentInfo? {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }

        if (uri.scheme == "file") {
            val rawFile = uri.path?.let { File(it) } ?: return null
            val file = runCatching { rawFile.canonicalFile }.getOrDefault(rawFile)
            if (!file.exists()) return null
            val kind = DocumentKind.fromFileName(file.name)
            return OpenedDocumentInfo(
                documentKey = file.canonicalPath,
                uri = Uri.fromFile(file),
                localFile = file,
                displayName = file.name,
                extension = file.extension.lowercase(Locale.US),
                kind = kind,
                sizeBytes = file.length(),
                canWriteOriginal = file.canWrite()
            )
        }

        val (name, reportedSize) = queryUriMetadata(uri)
        val mime = context.contentResolver.getType(uri)
        val kind = DocumentKind.fromFileName(name, mime)
        val ext = name.substringAfterLast('.', "").ifBlank { inferExt(kind) }.lowercase(Locale.US)

        // If user imports file explicitly, copy into filesDir/imported; otherwise cache working copy
        val targetDir = if (persistImportCopy) importedDirectory() else File(context.cacheDir, "viewer_work").apply { mkdirs() }
        val safeName = sanitizeFileName(if (name.contains('.')) name else "$name.$ext")
        val targetFile = if (persistImportCopy) {
            uniqueTargetFile(targetDir, safeName)
        } else {
            val hash = uri.toString().hashCode().toUInt().toString(16)
            File(targetDir, "${hash}_$safeName")
        }

        val copied = context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output)
            }
            true
        } ?: false

        if (!copied || !targetFile.exists()) return null

        val key = if (persistImportCopy) targetFile.absolutePath else uri.toString()
        val finalUri = if (persistImportCopy) Uri.fromFile(targetFile) else uri
        return OpenedDocumentInfo(
            documentKey = key,
            uri = finalUri,
            localFile = targetFile,
            displayName = if (persistImportCopy) targetFile.name else safeName,
            extension = ext,
            kind = DocumentKind.fromFileName(safeName, mime),
            sizeBytes = if (targetFile.length() > 0) targetFile.length() else reportedSize,
            canWriteOriginal = true
        )
    }

    fun copyIntoUri(sourceFile: File, destUri: Uri): Boolean {
        return try {
            if (destUri.scheme == "file") {
                val destPath = destUri.path ?: return false
                val dest = File(destPath)
                if (dest.absolutePath != sourceFile.absolutePath) {
                    sourceFile.copyTo(dest, overwrite = true)
                }
                true
            } else {
                context.contentResolver.openOutputStream(destUri, "wt")?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } != null
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun queryUriMetadata(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "document"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.let { if (it.isNotBlank()) name = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        return name to size
    }

    private fun countSupportedFiles(dir: File): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        return dir.listFiles()?.count { !it.isDirectory && DocumentKind.isSupportedFileName(it.name) } ?: 0
    }

    private fun File.toDeviceFileItem(sourceLabel: String): DeviceFileItem {
        return DeviceFileItem(
            id = absolutePath,
            uri = Uri.fromFile(this),
            filePath = absolutePath,
            displayName = name,
            extension = extension.lowercase(Locale.US),
            kind = DocumentKind.fromFileName(name),
            sizeBytes = length(),
            lastModifiedEpochMs = lastModified(),
            isDirectory = false,
            sourceLabel = sourceLabel
        )
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "document" }
    }

    private fun uniqueTargetFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "")
        var idx = 1
        while (candidate.exists()) {
            val next = if (ext.isNotEmpty()) "${base}_$idx.$ext" else "${base}_$idx"
            candidate = File(dir, next)
            idx++
        }
        return candidate
    }

    private fun inferExt(kind: DocumentKind): String = when (kind) {
        DocumentKind.PDF -> "pdf"
        DocumentKind.WORD -> "docx"
        DocumentKind.POWERPOINT -> "pptx"
        DocumentKind.EXCEL -> "xlsx"
        DocumentKind.XML -> "xml"
        DocumentKind.IMAGE -> "png"
        DocumentKind.HTML -> "html"
        DocumentKind.UNKNOWN -> "bin"
    }

    companion object {
        fun formatFileSize(bytes: Long): String {
            if (bytes <= 0) return "0 B"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            return when {
                mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
                kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
                else -> "$bytes B"
            }
        }

        fun formatGb(bytes: Long): String {
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f GB", gb)
        }

        fun formatRelativeDateTime(epochMs: Long): String {
            if (epochMs <= 0) return "Recently"
            val targetCal = Calendar.getInstance().apply { timeInMillis = epochMs }
            val today = Calendar.getInstance()
            val timeFmt = SimpleDateFormat("h:mm a", Locale.US)
            val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)
            return when {
                isSameDay(targetCal, today) -> "Today, ${timeFmt.format(Date(epochMs))}"
                isYesterday(targetCal, today) -> "Yesterday, ${timeFmt.format(Date(epochMs))}"
                else -> dateFmt.format(Date(epochMs))
            }
        }

        fun formatTimeOnly(epochMs: Long): String {
            val timeFmt = SimpleDateFormat("h:mm a", Locale.US)
            return timeFmt.format(Date(epochMs))
        }

        fun formatDateOnly(epochMs: Long): String {
            val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)
            return dateFmt.format(Date(epochMs))
        }

        fun historyGroupLabel(epochMs: Long): String {
            val targetCal = Calendar.getInstance().apply { timeInMillis = epochMs }
            val today = Calendar.getInstance()
            val sevenDaysAgo = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -7) }
            return when {
                isSameDay(targetCal, today) -> "Today"
                isYesterday(targetCal, today) -> "Yesterday"
                targetCal.after(sevenDaysAgo) -> "Previous 7 days"
                else -> "Earlier"
            }
        }

        private fun isSameDay(a: Calendar, b: Calendar): Boolean {
            return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        }

        private fun isYesterday(target: Calendar, today: Calendar): Boolean {
            val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
            return isSameDay(target, yesterday)
        }
    }
}
