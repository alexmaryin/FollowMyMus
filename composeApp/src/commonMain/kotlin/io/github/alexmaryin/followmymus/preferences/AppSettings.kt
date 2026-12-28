package io.github.alexmaryin.followmymus.preferences

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/**
 * App-level settings stored in DataStore preferences (NOT in Room — these
 * survive the `musicbrainz.db` destructive migration because they live in
 * a separate `.preferences_pb` file).
 *
 * Both fields are nullable:
 * - `newReleasesLastOpenedDay == null` is the "first sync ever" signal
 *   (the floor becomes `today - 30 days`).
 * - `newReleasesLastSyncCompletedAt == null` is rendered by the UI as
 *   "never updated" until the first successful sync.
 */
data class AppSettings(
    val newReleasesLastOpenedDay: LocalDate?,
    val newReleasesLastSyncCompletedAt: Instant?,
)

/**
 * Resumable progress for a partial New Releases sync. Scoped to the window
 * identified by [floor] (query start date) and [endDay] (`today` when the
 * sync started). [completedArtistIds] are favorite artist ids whose batches
 * completed fully in that window.
 */
data class NewReleasesSyncProgress(
    val floor: LocalDate,
    val endDay: LocalDate,
    val completedArtistIds: Set<String>,
)

private val KEY_NEW_RELEASES_LAST_OPENED_DAY = stringPreferencesKey("new_releases_last_opened_day")
private val KEY_NEW_RELEASES_LAST_SYNC_COMPLETED_AT = stringPreferencesKey("new_releases_last_sync_completed_at")
private val KEY_NEW_RELEASES_SYNC_PROGRESS_FLOOR = stringPreferencesKey("new_releases_sync_progress_floor")
private val KEY_NEW_RELEASES_SYNC_PROGRESS_END_DAY = stringPreferencesKey("new_releases_sync_progress_end_day")
private val KEY_NEW_RELEASES_SYNC_COMPLETED_ARTIST_IDS = stringSetPreferencesKey("new_releases_sync_completed_artist_ids")

fun PreferenceSource.getAppSettings(): Flow<AppSettings> =
    preferences.data
        .map { p ->
            AppSettings(
                newReleasesLastOpenedDay = p[KEY_NEW_RELEASES_LAST_OPENED_DAY]?.let(LocalDate::parse),
                newReleasesLastSyncCompletedAt = p[KEY_NEW_RELEASES_LAST_SYNC_COMPLETED_AT]?.let(Instant::parse),
            )
        }
        .flowOn(Dispatchers.IO)

fun PreferenceSource.getNewReleasesSyncProgress(): Flow<NewReleasesSyncProgress?> =
    preferences.data
        .map { p ->
            val floor = p[KEY_NEW_RELEASES_SYNC_PROGRESS_FLOOR]
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: return@map null
            val endDay = p[KEY_NEW_RELEASES_SYNC_PROGRESS_END_DAY]
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: return@map null
            NewReleasesSyncProgress(
                floor = floor,
                endDay = endDay,
                completedArtistIds = p[KEY_NEW_RELEASES_SYNC_COMPLETED_ARTIST_IDS] ?: emptySet(),
            )
        }
        .flowOn(Dispatchers.IO)

/**
 * Atomically updates the floor, completion timestamp, and clears pending
 * sync progress in a single `prefs.edit { }` block.
 */
suspend fun PreferenceSource.setNewReleasesFloor(day: LocalDate, now: Instant) {
    withContext(Dispatchers.IO) {
        try {
            preferences.edit { p ->
                p[KEY_NEW_RELEASES_LAST_OPENED_DAY] = day.toString()
                p[KEY_NEW_RELEASES_LAST_SYNC_COMPLETED_AT] = now.toString()
                p.remove(KEY_NEW_RELEASES_SYNC_PROGRESS_FLOOR)
                p.remove(KEY_NEW_RELEASES_SYNC_PROGRESS_END_DAY)
                p.remove(KEY_NEW_RELEASES_SYNC_COMPLETED_ARTIST_IDS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            println("FAILED TO SAVE APP SETTINGS ON THE DISK!")
            e.printStackTrace()
        }
    }
}

suspend fun PreferenceSource.setNewReleasesSyncProgress(progress: NewReleasesSyncProgress) {
    withContext(Dispatchers.IO) {
        try {
            preferences.edit { p ->
                p[KEY_NEW_RELEASES_SYNC_PROGRESS_FLOOR] = progress.floor.toString()
                p[KEY_NEW_RELEASES_SYNC_PROGRESS_END_DAY] = progress.endDay.toString()
                p[KEY_NEW_RELEASES_SYNC_COMPLETED_ARTIST_IDS] = progress.completedArtistIds
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            println("FAILED TO SAVE APP SETTINGS ON THE DISK!")
            e.printStackTrace()
        }
    }
}

suspend fun PreferenceSource.clearNewReleasesSyncProgress() {
    withContext(Dispatchers.IO) {
        try {
            preferences.edit { p ->
                p.remove(KEY_NEW_RELEASES_SYNC_PROGRESS_FLOOR)
                p.remove(KEY_NEW_RELEASES_SYNC_PROGRESS_END_DAY)
                p.remove(KEY_NEW_RELEASES_SYNC_COMPLETED_ARTIST_IDS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            println("FAILED TO SAVE APP SETTINGS ON THE DISK!")
            e.printStackTrace()
        }
    }
}

suspend fun PreferenceSource.clearNewReleasesFloor() {
    withContext(Dispatchers.IO) {
        try {
            preferences.edit { p ->
                p.remove(KEY_NEW_RELEASES_LAST_OPENED_DAY)
                p.remove(KEY_NEW_RELEASES_LAST_SYNC_COMPLETED_AT)
                p.remove(KEY_NEW_RELEASES_SYNC_PROGRESS_FLOOR)
                p.remove(KEY_NEW_RELEASES_SYNC_PROGRESS_END_DAY)
                p.remove(KEY_NEW_RELEASES_SYNC_COMPLETED_ARTIST_IDS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            println("FAILED TO SAVE APP SETTINGS ON THE DISK!")
            e.printStackTrace()
        }
    }
}
