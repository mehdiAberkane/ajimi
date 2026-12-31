package app.ajimi.di

import android.content.Context
import app.ajimi.BuildConfig
import app.ajimi.update.ApkInstaller
import app.ajimi.update.UpdateChecker
import app.ajimi.update.UpdatePrompt
import app.ajimi.update.UrlConnectionUpdateHttp
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object UpdateModule {

    @Provides
    fun updateChecker(): UpdateChecker = UpdateChecker(UrlConnectionUpdateHttp(), BuildConfig.VERSION_CODE)

    @Provides
    @Singleton
    fun updatePrompt(@ApplicationContext context: Context, checker: UpdateChecker): UpdatePrompt =
        UpdatePrompt(context, checker, BuildConfig.PUBLISHED)

    @Provides
    fun apkInstaller(@ApplicationContext context: Context): ApkInstaller = ApkInstaller(context)

    /** Dossier de cache, effacé par Android au besoin ; l'APK y est supprimé après l'installation. */
    @Provides
    @Named("updateDir")
    fun updateDir(@ApplicationContext context: Context): File = File(context.cacheDir, "updates")
}
