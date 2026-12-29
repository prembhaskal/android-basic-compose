package com.prem.callarchive.di

import android.content.ContentResolver
import android.content.Context
import com.prem.callarchive.domain.PhoneNormalizer
import com.prem.callarchive.domain.resolveRegion
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DeviceModule {

    @Provides
    fun provideContentResolver(@ApplicationContext context: Context): ContentResolver =
        context.contentResolver

    @Provides
    @Singleton
    fun providePhoneNormalizer(@ApplicationContext context: Context): PhoneNormalizer =
        PhoneNormalizer(resolveRegion(context))
}
