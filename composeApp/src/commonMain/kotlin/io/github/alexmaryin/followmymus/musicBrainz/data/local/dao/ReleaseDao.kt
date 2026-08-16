package io.github.alexmaryin.followmymus.musicBrainz.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.alexmaryin.followmymus.musicBrainz.data.local.model.ReleaseEntity
import io.github.alexmaryin.followmymus.musicBrainz.data.remote.model.enums.ReleaseType
import kotlinx.coroutines.flow.Flow

@Dao
interface ReleasesDao {

    @Query("SELECT * FROM ReleaseEntity WHERE artistId = :artistId")
    fun getArtistReleases(artistId: String): Flow<List<ReleaseEntity>>

    /**
     * Releases are sorted by the type-key aggregator
     * (primaryType + secondaryTypes joined by " + ") ascending,
     * then by `firstReleaseDate DESC`. This matches the legacy
     * `groupByCategories` UX: all Albums first, then
     * "Album + EP" / "Album + Single" / etc., then the rest in
     * alphabetical order. The `groupedBy` extension in the UI
     * can then either keep the type-key grouping (headers
     * at the type boundaries) or apply a secondary grouping
     * (e.g. year bucket) on top of this stable order.
     */
    @Query(
        "SELECT * FROM ReleaseEntity WHERE artistId = :artistId " +
            "ORDER BY (primaryType || COALESCE(NULLIF(' + ' || REPLACE(secondaryTypes, ',', ' + '), ' + '), '')) ASC, " +
            "firstReleaseDate DESC"
    )
    fun getPagedArtistReleases(artistId: String): PagingSource<Int, ReleaseEntity>

    @Query("SELECT COUNT(*) FROM ReleaseEntity WHERE artistId = :artistId")
    fun getArtistReleasesCount(artistId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReleases(releases: List<ReleaseEntity>)

    /**
     * Rewrites the mutable fields of a release, deliberately excluding the
     * `previewCoverUrl` / `fullCoverUrl` columns. Covers are populated only
     * via [updateReleaseCovers], so a re-sync never wipes an already-fetched
     * cover back to null.
     */
    @Query(
        "UPDATE ReleaseEntity SET artistId = :artistId, title = :title, " +
            "disambiguation = :disambiguation, firstReleaseDate = :firstReleaseDate, " +
            "primaryType = :primaryType, secondaryTypes = :secondaryTypes " +
            "WHERE id = :id",
    )
    suspend fun updateReleaseMutableFields(
        id: String,
        artistId: String,
        title: String,
        disambiguation: String?,
        firstReleaseDate: String?,
        primaryType: ReleaseType,
        secondaryTypes: String?,
    )

    /**
     * Cover-preserving upsert. `INSERT OR IGNORE` writes new rows (with null
     * covers); the follow-up `UPDATE` refreshes the mutable fields on every
     * row while leaving the cover columns untouched, so covers survive
     * re-syncs.
     */
    @Transaction
    suspend fun upsertReleases(releases: List<ReleaseEntity>) {
        insertReleases(releases)
        releases.forEach { r ->
            updateReleaseMutableFields(
                id = r.id,
                artistId = r.artistId,
                title = r.title,
                disambiguation = r.disambiguation,
                firstReleaseDate = r.firstReleaseDate,
                primaryType = r.primaryType,
                secondaryTypes = r.secondaryTypes,
            )
        }
    }

    @Query("UPDATE ReleaseEntity SET previewCoverUrl = :preview, fullCoverUrl = :full WHERE id = :id")
    suspend fun updateReleaseCovers(id: String, preview: String?, full: String?)

    /**
     * Ids of rows that already have a cover URL. Used on re-syncs to avoid
     * redundant requests to the Cover Art Archive.
     */
    @Query(
        "SELECT id FROM ReleaseEntity WHERE id IN (:ids) " +
            "AND (previewCoverUrl IS NOT NULL OR fullCoverUrl IS NOT NULL)",
    )
    suspend fun getIdsSkippingCoverFetch(ids: List<String>): List<String>

    @Query("DELETE FROM ReleaseEntity WHERE artistId = :artistId")
    suspend fun clearReleases(artistId: String)

    @Query("DELETE FROM ReleaseEntity")
    suspend fun clear()
}
