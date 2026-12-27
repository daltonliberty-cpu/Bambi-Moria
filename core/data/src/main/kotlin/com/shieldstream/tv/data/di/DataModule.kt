package com.shieldstream.tv.data.di

import com.shieldstream.tv.data.repository.ApiKeysRepositoryImpl
import com.shieldstream.tv.data.repository.PelisCatalogRepositoryImpl
import com.shieldstream.tv.data.moria.MoriaDatabaseManagerImpl
import com.shieldstream.tv.domain.MoriaDatabaseManager
import com.shieldstream.tv.data.repository.TorrentioLinkResolverImpl
import com.shieldstream.tv.data.repository.AllDebridLinkResolverImpl
import com.shieldstream.tv.data.repository.AllDebridMagnetResolverImpl
import com.shieldstream.tv.data.repository.PremiumizeLinkResolverImpl
import com.shieldstream.tv.data.repository.TorBoxLinkResolverImpl
import com.shieldstream.tv.data.repository.OffcloudLinkResolverImpl
import com.shieldstream.tv.data.repository.DebridLinkMagnetResolverImpl
import com.shieldstream.tv.domain.AllDebridLinkResolver
import com.shieldstream.tv.domain.AllDebridMagnetResolver
import com.shieldstream.tv.domain.PremiumizeLinkResolver
import com.shieldstream.tv.domain.TorBoxLinkResolver
import com.shieldstream.tv.domain.OffcloudLinkResolver
import com.shieldstream.tv.domain.DebridLinkMagnetResolver
import com.shieldstream.tv.domain.TorrentioLinkResolver
import com.shieldstream.tv.data.repository.CatalogRepositoryImpl
import com.shieldstream.tv.domain.ApiKeysRepository
import com.shieldstream.tv.domain.PelisCatalogRepository
import com.shieldstream.tv.data.repository.RealDebridRepositoryImpl
import com.shieldstream.tv.data.repository.SettingsRepositoryImpl
import com.shieldstream.tv.data.repository.WatchProgressRepositoryImpl
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.RealDebridRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.SubtitleRepository
import com.shieldstream.tv.data.subtitles.SubtitleRepositoryImpl
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.data.repository.ProfileRepositoryImpl
import com.shieldstream.tv.data.repository.TraktRepositoryImpl
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.data.update.UpdateRepositoryImpl
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.data.skip.IntroDbRepository
import com.shieldstream.tv.domain.SkipSegmentsRepository
import com.shieldstream.tv.data.repository.MyListRepositoryImpl
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.WatchPlatformRepository
import com.shieldstream.tv.domain.IptvRepository
import com.shieldstream.tv.data.repository.XtreamIptvRepositoryImpl
import com.shieldstream.tv.data.repository.HomeExtrasSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindMoriaDatabaseManager(impl: MoriaDatabaseManagerImpl): MoriaDatabaseManager

    @Binds
    @Singleton
    abstract fun bindAllDebridLinkResolver(impl: AllDebridLinkResolverImpl): AllDebridLinkResolver

    @Binds
    @Singleton
    abstract fun bindAllDebridMagnetResolver(impl: AllDebridMagnetResolverImpl): AllDebridMagnetResolver

    @Binds
    @Singleton
    abstract fun bindTorrentioLinkResolver(impl: TorrentioLinkResolverImpl): TorrentioLinkResolver

    @Binds
    @Singleton
    abstract fun bindPremiumizeLinkResolver(impl: PremiumizeLinkResolverImpl): PremiumizeLinkResolver

    @Binds
    @Singleton
    abstract fun bindTorBoxLinkResolver(impl: TorBoxLinkResolverImpl): TorBoxLinkResolver

    @Binds
    @Singleton
    abstract fun bindOffcloudLinkResolver(impl: OffcloudLinkResolverImpl): OffcloudLinkResolver

    @Binds
    @Singleton
    abstract fun bindDebridLinkMagnetResolver(impl: DebridLinkMagnetResolverImpl): DebridLinkMagnetResolver

    @Binds
    @Singleton
    abstract fun bindApiKeysRepository(impl: ApiKeysRepositoryImpl): ApiKeysRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindRealDebridRepository(impl: RealDebridRepositoryImpl): RealDebridRepository

    @Binds
    @Singleton
    abstract fun bindCatalogRepository(impl: CatalogRepositoryImpl): CatalogRepository

    @Binds
    @Singleton
    abstract fun bindPelisCatalogRepository(impl: PelisCatalogRepositoryImpl): PelisCatalogRepository

    @Binds
    @Singleton
    abstract fun bindWatchPlatformRepository(impl: HomeExtrasSource): WatchPlatformRepository

    @Binds
    @Singleton
    abstract fun bindIptvRepository(impl: XtreamIptvRepositoryImpl): IptvRepository

    @Binds
    @Singleton
    abstract fun bindWatchProgressRepository(impl: WatchProgressRepositoryImpl): WatchProgressRepository

    @Binds
    @Singleton
    abstract fun bindSubtitleRepository(impl: SubtitleRepositoryImpl): SubtitleRepository

    @Binds
    @Singleton
    abstract fun bindProfileRepository(impl: ProfileRepositoryImpl): ProfileRepository

    @Binds
    @Singleton
    abstract fun bindTraktRepository(impl: TraktRepositoryImpl): TraktRepository

    @Binds
    @Singleton
    abstract fun bindUpdateRepository(impl: UpdateRepositoryImpl): UpdateRepository

    @Binds
    @Singleton
    abstract fun bindSkipSegmentsRepository(impl: IntroDbRepository): SkipSegmentsRepository

    @Binds
    @Singleton
    abstract fun bindMyListRepository(impl: MyListRepositoryImpl): MyListRepository
}
