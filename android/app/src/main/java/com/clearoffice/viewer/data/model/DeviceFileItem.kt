package com.clearoffice.viewer.data.model

import android.net.Uri

data class DeviceFileItem(
    val id: String,
    val uri: Uri,
    val filePath: String?,
    val displayName: String,
    val extension: String,
    val kind: DocumentKind,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val isDirectory: Boolean = false,
    val sourceLabel: String = ""
)

data class StorageLocationSummary(
    val id: String,
    val title: String,
    val subtitle: String,
    val iconName: String,
    val directoryPath: String? = null,
    val treeUri: String? = null
)
