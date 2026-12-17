package app.ajimi.di

import app.ajimi.sync.firebase.FirebaseHttp
import app.ajimi.sync.firebase.UrlConnectionFirebaseHttp
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object FirebaseHttpModule {
    @Provides
    fun firebaseHttp(): FirebaseHttp = UrlConnectionFirebaseHttp
}
