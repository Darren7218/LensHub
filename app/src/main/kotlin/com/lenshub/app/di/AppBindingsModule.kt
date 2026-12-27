package com.lenshub.app.di

import com.lenshub.app.widget.LensHubWidgetUpdater
import com.lenshub.domain.repository.WidgetRefresher
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindingsModule {

    @Binds
    @Singleton
    abstract fun bindWidgetRefresher(impl: LensHubWidgetUpdater): WidgetRefresher
}
