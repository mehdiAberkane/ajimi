package app.ajimi.data.outing

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.ajimi.widget.OutingWidget
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Le téléphone change de fuseau (AJI-139) : « 20 h » est l'heure du lieu, les rappels et le widget sont donc recalculés. */
@AndroidEntryPoint
class TimeZoneReceiver : BroadcastReceiver() {
    @Inject lateinit var reminders: OutingReminders

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIMEZONE_CHANGED) return
        // Android garde l'app éveillée jusqu'à finish().
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runCatching { reminders.refresh() }
                runCatching { OutingWidget.update(context) }
            } finally {
                pending.finish()
            }
        }
    }
}
