package io.github.alexmaryin.followmymus.musicBrainz.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.alexmaryin.followmymus.musicBrainz.data.local.model.NewReleaseEntity
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.enums.ReleaseType
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

@Dao
interface NewReleasesDao {

    /**
     * Ordered by `artistName ASC, firstReleaseDate DESC` so that releases from
     * the same artist are adjacent. The UI groups by `artistName` via
     * `PagingData.groupedBy` (which uses `insertSeparators` and assumes
     * adjacent same-key items); a date-only sort would scatter same-artist
     * rows and produce duplicate headers with identical LazyList keys.
     */
    @Query("SELECT * FROM new_releases WHERE state != 'DISMISSED' ORDER BY artistName ASC, firstReleaseDate DESC")
    fun getNewReleases(): PagingSource<Int, NewReleaseEntity>

    @Query("SELECT * FROM new_releases ORDER BY firstReleaseDate DESC")
    fun observeNewReleases(): Flow<List<NewReleaseEntity>>

    @Query("SELECT COUNT(*) FROM new_releases WHERE state = 'UNSEEN'")
    fun getUnseenCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNewReleases(releases: List<NewReleaseEntity>)

    /**
     * Rewrites the mutable fields of a row, deliberately excluding
     * `coverFrontUrl` and `state`. `coverFrontUrl` is populated only via
     * [updateCoverFrontUrl] so a re-sync never wipes an already-fetched
     * cover, and `state` is user-controlled.
     */
    @Query(
        "UPDATE new_releases SET artistId = :artistId, artistName = :artistName, title = :title, " +
            "disambiguation = :disambiguation, firstReleaseDate = :firstReleaseDate, " +
            "primaryType = :primaryType, secondaryTypes = :secondaryTypes, " +
            "discoveredAt = :discoveredAt " +
            "WHERE id = :id",
    )
    suspend fun updateMutableFields(
        id: String,
        artistId: String,
        artistName: String,
        title: String,
        disambiguation: String?,
        firstReleaseDate: String?,
        primaryType: ReleaseType,
        secondaryTypes: String?,
        discoveredAt: Instant,
    )

    /**
     * State- and cover-preserving upsert. The `INSERT OR IGNORE` writes new
     * rows with the default state (`UNSEEN`) and a null cover; the follow-up
     * `UPDATE` rewrites the mutable fields on every row, leaving `state` and
     * `coverFrontUrl` untouched. Existing `SEEN` / `DISMISSED` rows and
     * already-fetched covers therefore survive re-syncs.
     */
    @Transaction
    suspend fun upsertNewReleases(releases: List<NewReleaseEntity>) {
        insertNewReleases(releases)
        releases.forEach { r ->
            updateMutableFields(
                id = r.id,
                artistId = r.artistId,
                artistName = r.artistName,
                title = r.title,
                disambiguation = r.disambiguation,
                firstReleaseDate = r.firstReleaseDate,
                primaryType = r.primaryType,
                secondaryTypes = r.secondaryTypes,
                discoveredAt = r.discoveredAt,
            )
        }
    }

    @Query("UPDATE new_releases SET coverFrontUrl = :coverFrontUrl WHERE id = :id")
    suspend fun updateCoverFrontUrl(id: String, coverFrontUrl: String?)

    /**
     * Ids of rows for which a cover fetch should be skipped: rows that already
     * have a cover URL, or that have been dismissed (hidden) by the user.
     * Used on re-syncs to avoid redundant requests to the Cover Art Archive.
     */
    @Query(
        "SELECT id FROM new_releases WHERE id IN (:ids) " +
            "AND (state = 'DISMISSED' OR coverFrontUrl IS NOT NULL)",
    )
    suspend fun getIdsSkippingCoverFetch(ids: List<String>): List<String>

    @Query("UPDATE new_releases SET state = 'SEEN' WHERE id = :releaseId")
    suspend fun markSeen(releaseId: String)

    @Query("UPDATE new_releases SET state = 'DISMISSED' WHERE id = :releaseId")
    suspend fun markDismissed(releaseId: String)

    @Query("UPDATE new_releases SET state = 'UNSEEN' WHERE id = :releaseId")
    suspend fun markUnseen(releaseId: String)

    @Query("UPDATE new_releases SET state = 'UNSEEN' WHERE state = 'DISMISSED'")
    suspend fun restoreAllDismissed()

    @Query("DELETE FROM new_releases")
    suspend fun clear()
}
