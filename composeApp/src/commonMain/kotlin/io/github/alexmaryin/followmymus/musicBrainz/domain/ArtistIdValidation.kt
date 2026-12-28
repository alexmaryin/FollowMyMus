package io.github.alexmaryin.followmymus.musicBrainz.domain

private val ARTIST_MBID_REGEX = Regex(
    "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
)

internal const val MAX_REMOTE_SYNC_ARTISTS = 5000
internal const val MAX_IMPORT_ARTISTS = 5000
internal const val MAX_IMPORT_FILE_BYTES = 1024 * 1024
internal const val IMPORT_CHUNK_CONCURRENCY = 4

/** Canonical MusicBrainz artist MBID: case-insensitive 8-4-4-4-12 hex UUID. */
internal fun String.isValidArtistMbid(): Boolean = ARTIST_MBID_REGEX.matches(this)

/** Returns the lowercased MBID when valid, otherwise null. */
internal fun String.normalizedArtistMbidOrNull(): String? =
    takeIf { it.isValidArtistMbid() }?.lowercase()
