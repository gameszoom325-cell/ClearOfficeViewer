package com.clearoffice.viewer.data.model

enum class SortOrder(val label: String) {
    LAST_OPENED("last opened"),
    NAME_ASC("Name A–Z"),
    SIZE_DESC("Size"),
    TYPE("Type")
}

data class HistoryRecord(
    val id: Long = 0,
    val documentKey: String,
    val uriString: String,
    val localPath: String?,
    val displayName: String,
    val extension: String,
    val kind: DocumentKind,
    val sizeBytes: Long,
    val lastOpenedEpochMs: Long,
    val openCount: Int,
    val lastPageOrSlide: Int,
    val totalPagesOrSlides: Int,
    val extraSummary: String,
    val pinned: Boolean = false
)
