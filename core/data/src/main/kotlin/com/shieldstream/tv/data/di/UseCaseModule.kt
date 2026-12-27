package com.shieldstream.tv.data.di

import com.shieldstream.tv.domain.PrioritizeSourcesUseCase
import com.shieldstream.tv.domain.RealDebridRepository
import com.shieldstream.tv.domain.ResolveStreamUseCase
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.TorrentioLinkResolver
import com.shieldstream.tv.domain.AllDebridLinkResolver
import com.shieldstream.tv.domain.AllDebridMagnetResolver
import com.shieldstream.tv.domain.PremiumizeLinkResolver
import com.shieldstream.tv.domain.TorBoxLinkResolver
import com.shieldstream.tv.domain.OffcloudLinkResolver
import com.shieldstream.tv.domain.DebridLinkMagnetResolver
import com.shieldstream.tv.domain.ValidateTokenUseCase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object UseCaseModule {

    @Provides
    @Singleton
    fun providePrioritizeSourcesUseCase(): PrioritizeSourcesUseCase = PrioritizeSourcesUseCase()

    @Provides
    @Singleton
    fun provideResolveStreamUseCase(
        repo: RealDebridRepository,
        torrentio: TorrentioLinkResolver,
        allDebrid: AllDebridLinkResolver,
        allDebridMagnets: AllDebridMagnetResolver,
        premiumize: PremiumizeLinkResolver,
        torbox: TorBoxLinkResolver,
        offcloud: OffcloudLinkResolver,
        debridLink: DebridLinkMagnetResolver,
    ): ResolveStreamUseCase = ResolveStreamUseCase(repo, torrentio, allDebrid, allDebridMagnets, premiumize, torbox, offcloud, debridLink)

    @Provides
    @Singleton
    fun provideValidateTokenUseCase(
        realDebrid: RealDebridRepository,
        settings: SettingsRepository,
    ): ValidateTokenUseCase = ValidateTokenUseCase(realDebrid, settings)
}
