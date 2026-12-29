package com.youtubemobile.app.di

import android.content.Context
import androidx.room.Room
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.youtubemobile.app.BuildConfig
import com.youtubemobile.app.data.auth.GoogleAuthManager
import com.youtubemobile.app.data.local.AccountDao
import com.youtubemobile.app.data.local.AppDatabase
import com.youtubemobile.app.data.local.CachedFeedDao
import com.youtubemobile.app.data.local.FollowedChannelDao
import com.youtubemobile.app.data.local.LibraryDao
import com.youtubemobile.app.data.local.OfflineDownloadDao
import com.youtubemobile.app.data.local.SearchHistoryDao
import com.youtubemobile.app.data.local.WatchHistoryDao
import com.youtubemobile.app.data.network.SmartRetryInterceptor
import com.youtubemobile.app.data.remote.YouTubeApiService
import com.youtubemobile.app.data.repository.YouTubeRepositoryImpl
import com.youtubemobile.app.data.security.KeystoreCryptoManager
import com.youtubemobile.app.domain.repository.YouTubeRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkAndDatabaseModule {

    private const val YOUTUBE_BASE_URL = "https://www.googleapis.com/youtube/v3/"

    @Provides
    @Singleton
    fun provideGson(): Gson = GsonBuilder().create()

    @Provides
    @Singleton
    @Named("youtubeOkHttp")
    fun provideYouTubeOkHttpClient(
        @ApplicationContext context: Context,
        keystore: KeystoreCryptoManager,
        authManager: GoogleAuthManager
    ): OkHttpClient {
        val cacheDir = File(context.cacheDir, "youtube_api_http_cache")
        val logging = HttpLoggingInterceptor().apply {
            redactHeader("Authorization")
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        return OkHttpClient.Builder()
            // Strict TLS/HTTPS only, no custom proxy, no disabled SSL checks
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
            .cache(Cache(cacheDir, 30L * 1024L * 1024L))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(18, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val token = runBlocking { authManager.getActiveBearerToken() }
                val apiKey = keystore.getYouTubeApiKey()

                val urlBuilder = original.url.newBuilder()
                if (apiKey.isNotBlank() && original.url.queryParameter("key") == null) {
                    urlBuilder.addQueryParameter("key", apiKey)
                }

                val reqBuilder = original.newBuilder()
                    .url(urlBuilder.build())
                    .header("Accept", "application/json")

                if (!token.isNullOrBlank()) {
                    reqBuilder.header("Authorization", "Bearer $token")
                }

                chain.proceed(reqBuilder.build())
            }
            .addInterceptor(SmartRetryInterceptor(maxRetries = 2, initialBackoffMs = 350L))
            .addInterceptor(logging)
            .build()
    }

    @Provides
    @Singleton
    @Named("mediaOkHttp")
    fun provideMediaOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(SmartRetryInterceptor(maxRetries = 2, initialBackoffMs = 300L))
            .build()
    }

    @Provides
    @Singleton
    fun provideYouTubeApiService(
        @Named("youtubeOkHttp") okHttpClient: OkHttpClient,
        gson: Gson
    ): YouTubeApiService {
        return Retrofit.Builder()
            .baseUrl(YOUTUBE_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(YouTubeApiService::class.java)
    }

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "youtube_mobile_app.db"
        ).fallbackToDestructiveMigration().build()
    }

    @Provides
    fun provideAccountDao(db: AppDatabase): AccountDao = db.accountDao()

    @Provides
    fun provideWatchHistoryDao(db: AppDatabase): WatchHistoryDao = db.watchHistoryDao()

    @Provides
    fun provideLibraryDao(db: AppDatabase): LibraryDao = db.libraryDao()

    @Provides
    fun provideSearchHistoryDao(db: AppDatabase): SearchHistoryDao = db.searchHistoryDao()

    @Provides
    fun provideOfflineDownloadDao(db: AppDatabase): OfflineDownloadDao = db.offlineDownloadDao()

    @Provides
    fun provideCachedFeedDao(db: AppDatabase): CachedFeedDao = db.cachedFeedDao()

    @Provides
    fun provideFollowedChannelDao(db: AppDatabase): FollowedChannelDao = db.followedChannelDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindingModule {
    @Binds
    @Singleton
    abstract fun bindYouTubeRepository(impl: YouTubeRepositoryImpl): YouTubeRepository
}
