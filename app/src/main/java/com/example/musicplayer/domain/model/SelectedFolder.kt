package com.example.musicplayer.domain.model

/**
 * Represents a user-selected music folder and its display details.
 *
 * @property uri String representation of the Storage Access Framework tree URI.
 * @property displayName Human-readable display name of the selected folder.
 * @property isAccessPersisted Whether the system holds a persisted read grant.
 * @property canRead Whether the provider currently allows reading the tree.
 */
data class SelectedFolder(
    val uri: String,
    val displayName: String,
    val isAccessPersisted: Boolean = true,
    val canRead: Boolean = isAccessPersisted,
)
