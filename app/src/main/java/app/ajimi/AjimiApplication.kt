package app.ajimi

import android.app.Application
import app.ajimi.data.outing.OutingReminders
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class AjimiApplication : Application() {
    @Inject lateinit var outingReminders: OutingReminders

    override fun onCreate() {
        super.onCreate()
        // Aussi quand seule la synchro réveille l'app : les sorties ajoutées par les autres membres ont leur rappel.
        outingReminders.start()
    }
}
