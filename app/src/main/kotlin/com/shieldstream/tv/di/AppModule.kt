package com.shieldstream.tv.di

import com.shieldstream.tv.BuildConfig
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.TraktCredentials
import com.shieldstream.tv.domain.AppVersion
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import com.shieldstream.tv.model.AppLanguage
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideSelectedContentHolder(): SelectedContentHolder = SelectedContentHolder()

    /** App "Bambi" en Trakt (local.properties → BuildConfig). Vacío = Trakt desactivado en esta compilación. */
    /** Versión instalada y repositorio de GitHub del que salen las actualizaciones. */
    @Provides
    @Singleton
    fun provideAppVersion(): AppVersion =
        AppVersion(name = BuildConfig.VERSION_NAME, isDebug = BuildConfig.DEBUG, updateRepo = "daltonliberty-cpu/Bambi-Moria", updateTagSuffix = "-iptv")

    @Provides
    @Singleton
    fun provideTraktCredentials(@ApplicationContext context: Context): TraktCredentials {
        val prefs = context.getSharedPreferences(AppLanguage.PREFS, Context.MODE_PRIVATE)
        return TraktCredentials(
            clientIdProvider = {
                if (prefs.contains("trakt_client_id")) prefs.getString("trakt_client_id", "").orEmpty()
                else BuildConfig.TRAKT_CLIENT_ID
            },
            clientSecretProvider = { BuildConfig.TRAKT_CLIENT_SECRET },
            redirectUriProvider = { BuildConfig.TRAKT_REDIRECT_URI },
        )
    }
}
