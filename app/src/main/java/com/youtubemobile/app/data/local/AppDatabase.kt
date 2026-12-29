package com.youtubemobile.app.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val email: String,
    val displayName: String,
    val avatarUrl: String,
    val channelId: String? = null,
    val channelHandle: String? = null,
    val hasYouTubeScope: Boolean = false,
    val lastUsedEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "watch_history", primaryKeys = ["accountKey", "videoId"])
data class WatchHistoryEntity(
    val accountKey: String,
    val videoId: String,
    val title: String,
    val channelId: String,
    val channelTitle: String,
    val thumbnailUrl: String,
    val durationFormatted: String,
    val durationSeconds: Long,
    val viewCount: Long,
    val sourceType: String,
    val directStreamUrl: String?,
    val resumePositionMs: Long,
    val watchedAtEpochMs: Long
)

@Entity(tableName = "saved_library_videos", primaryKeys = ["accountKey", "collectionId", "videoId"])
data class SavedLibraryVideoEntity(
    val accountKey: String,
    /** "WATCH_LATER" or a local/remote playlist ID */
    val collectionId: String,
    val videoId: String,
    val title: String,
    val channelId: String,
    val channelTitle: String,
    val thumbnailUrl: String,
    val durationFormatted: String,
    val durationSeconds: Long,
    val viewCount: Long,
    val sourceType: String,
    val directStreamUrl: String?,
    val syncedRemotePlaylistItemId: String? = null,
    val addedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "local_playlists")
data class LocalPlaylistEntity(
    @PrimaryKey val playlistId: String,
    val accountKey: String,
    val title: String,
    val description: String,
    val privacyStatus: String = "private",
    val syncedYoutubePlaylistId: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "search_history", primaryKeys = ["accountKey", "query"])
data class SearchHistoryEntity(
    val accountKey: String,
    val query: String,
    val searchedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "offline_downloads")
data class OfflineDownloadEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channelTitle: String,
    val thumbnailUrl: String,
    val durationFormatted: String,
    val durationSeconds: Long,
    val localFilePath: String,
    val fileSizeBytes: Long,
    val licenseLabel: String,
    val status: String, // "DOWNLOADING", "COMPLETED", "FAILED"
    val progressPercent: Int,
    val downloadedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "cached_feeds")
data class CachedFeedEntity(
    @PrimaryKey val cacheKey: String,
    val payloadJson: String,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "followed_channels", primaryKeys = ["accountKey", "channelId"])
data class FollowedChannelEntity(
    val accountKey: String,
    val channelId: String,
    val title: String,
    val avatarUrl: String,
    val handle: String = "",
    val followedAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface FollowedChannelDao {
    @Query("SELECT * FROM followed_channels WHERE accountKey = :accountKey ORDER BY followedAtEpochMs DESC")
    suspend fun getFollowedChannels(accountKey: String): List<FollowedChannelEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM followed_channels WHERE accountKey = :accountKey AND channelId = :channelId)")
    suspend fun isFollowed(accountKey: String, channelId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannel(channel: FollowedChannelEntity)

    @Query("DELETE FROM followed_channels WHERE accountKey = :accountKey AND channelId = :channelId")
    suspend fun unfollowChannel(accountKey: String, channelId: String)
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY lastUsedEpochMs DESC")
    fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY lastUsedEpochMs DESC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: AccountEntity)

    @Query("DELETE FROM accounts WHERE email = :email")
    suspend fun deleteAccount(email: String)
}

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history WHERE accountKey = :accountKey ORDER BY watchedAtEpochMs DESC LIMIT 200")
    fun observeHistory(accountKey: String): Flow<List<WatchHistoryEntity>>

    @Query(
        """
        SELECT * FROM watch_history
        WHERE accountKey = :accountKey
          AND resumePositionMs >= 5000
          AND (durationSeconds <= 0 OR resumePositionMs < (durationSeconds * 1000 - 8000))
        ORDER BY watchedAtEpochMs DESC
        LIMIT 30
        """
    )
    fun observeContinueWatching(accountKey: String): Flow<List<WatchHistoryEntity>>

    @Query("SELECT resumePositionMs FROM watch_history WHERE accountKey = :accountKey AND videoId = :videoId LIMIT 1")
    suspend fun getResumePosition(accountKey: String, videoId: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entry: WatchHistoryEntity)

    @Query("DELETE FROM watch_history WHERE accountKey = :accountKey AND videoId = :videoId")
    suspend fun removeHistoryItem(accountKey: String, videoId: String)

    @Query("DELETE FROM watch_history WHERE accountKey = :accountKey")
    suspend fun clearHistory(accountKey: String)
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM saved_library_videos WHERE accountKey = :accountKey AND collectionId = :collectionId ORDER BY addedAtEpochMs DESC")
    fun observeCollectionVideos(accountKey: String, collectionId: String): Flow<List<SavedLibraryVideoEntity>>

    @Query("SELECT * FROM saved_library_videos WHERE accountKey = :accountKey AND collectionId = :collectionId ORDER BY addedAtEpochMs DESC")
    suspend fun getCollectionVideos(accountKey: String, collectionId: String): List<SavedLibraryVideoEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM saved_library_videos WHERE accountKey = :accountKey AND collectionId = :collectionId AND videoId = :videoId)")
    fun observeIsInCollection(accountKey: String, collectionId: String, videoId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollectionVideo(item: SavedLibraryVideoEntity)

    @Query("DELETE FROM saved_library_videos WHERE accountKey = :accountKey AND collectionId = :collectionId AND videoId = :videoId")
    suspend fun removeCollectionVideo(accountKey: String, collectionId: String, videoId: String)

    @Query("SELECT * FROM local_playlists WHERE accountKey = :accountKey ORDER BY createdAtEpochMs DESC")
    fun observeLocalPlaylists(accountKey: String): Flow<List<LocalPlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalPlaylist(playlist: LocalPlaylistEntity)

    @Query("DELETE FROM local_playlists WHERE playlistId = :playlistId")
    suspend fun deleteLocalPlaylist(playlistId: String)

    @Query("DELETE FROM saved_library_videos WHERE collectionId = :playlistId")
    suspend fun clearPlaylistItems(playlistId: String)
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history WHERE accountKey = :accountKey ORDER BY searchedAtEpochMs DESC LIMIT 30")
    fun observeRecentSearches(accountKey: String): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history WHERE accountKey = :accountKey AND query LIKE :prefix || '%' ORDER BY searchedAtEpochMs DESC LIMIT 10")
    suspend fun suggestPrefix(accountKey: String, prefix: String): List<SearchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearch(item: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE accountKey = :accountKey AND query = :query")
    suspend fun deleteSearch(accountKey: String, query: String)

    @Query("DELETE FROM search_history WHERE accountKey = :accountKey")
    suspend fun clearAllSearches(accountKey: String)
}

@Dao
interface OfflineDownloadDao {
    @Query("SELECT * FROM offline_downloads ORDER BY downloadedAtEpochMs DESC")
    fun observeDownloads(): Flow<List<OfflineDownloadEntity>>

    @Query("SELECT * FROM offline_downloads WHERE videoId = :videoId LIMIT 1")
    suspend fun getDownload(videoId: String): OfflineDownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(entity: OfflineDownloadEntity)

    @Query("DELETE FROM offline_downloads WHERE videoId = :videoId")
    suspend fun deleteDownload(videoId: String)
}

@Dao
interface CachedFeedDao {
    @Query("SELECT * FROM cached_feeds WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getCache(cacheKey: String): CachedFeedEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCache(entity: CachedFeedEntity)
}

@Database(
    entities = [
        AccountEntity::class,
        WatchHistoryEntity::class,
        SavedLibraryVideoEntity::class,
        LocalPlaylistEntity::class,
        SearchHistoryEntity::class,
        OfflineDownloadEntity::class,
        CachedFeedEntity::class,
        FollowedChannelEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun libraryDao(): LibraryDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun offlineDownloadDao(): OfflineDownloadDao
    abstract fun cachedFeedDao(): CachedFeedDao
    abstract fun followedChannelDao(): FollowedChannelDao

    companion object {
        const val WATCH_LATER_COLLECTION = "WATCH_LATER"
        const val GUEST_ACCOUNT_KEY = "guest_local"
    }
}
