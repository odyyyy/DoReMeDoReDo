package com.example.musicplayer.domain.model

/**
 * Represents a user-selected music folder and its display details.
 *
 * @property uri String representation of the Storage Access Framework tree URI.
 * @property displayName Human-readable display name of the selected folder.
 * @property isAccessPersisted Result of the read-access check performed when the
 *   folder settings were read: either a persisted read grant exists or the tree
 *   document is readable right now. It is a snapshot of the check, so callers do
 *   not have to repeat the (content-provider backed) verification.
 */
data class SelectedFolder(
    val uri: String,
    val displayName: String,
    val isAccessPersisted: Boolean = true,
)
