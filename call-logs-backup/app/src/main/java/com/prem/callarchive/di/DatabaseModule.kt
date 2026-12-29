package com.prem.callarchive.di

import android.content.Context
import androidx.room.Room
import com.prem.callarchive.data.db.CallArchiveDatabase
import com.prem.callarchive.data.db.CallLogDao
import com.prem.callarchive.data.db.SyncMetadataDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CallArchiveDatabase =
        Room.databaseBuilder(context, CallArchiveDatabase::class.java, "call_archive.db")
            .build()

    @Provides
    fun provideCallLogDao(db: CallArchiveDatabase): CallLogDao = db.callLogDao()

    @Provides
    fun provideSyncMetadataDao(db: CallArchiveDatabase): SyncMetadataDao = db.syncMetadataDao()
}
