package app.ajimi.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

/**
 * Le jour en cours, suivi tant que l'écran est affiché (AJI-131) : une appli laissée en mémoire ne reste pas sur la veille.
 * Il est relu dès que l'écran revient, puis au début de chaque minute : minuit, un voyage ou un réglage de l'heure se voient.
 *
 * @param everyMillis l'intervalle entre deux lectures, une minute au plus.
 */
class Today(private val everyMillis: Long = MINUTE_MILLIS, private val clock: () -> LocalDateTime) {
    @Inject constructor() : this(clock = { LocalDateTime.now() })

    fun now(): LocalDateTime = clock()

    val date: Flow<LocalDate> = observe { it.toLocalDate() }

    /** Ce que [of] tire de l'heure qu'il est, à chaque changement. */
    fun <T> observe(of: (LocalDateTime) -> T): Flow<T> = flow {
        while (true) {
            val now = clock()
            emit(of(now))
            delay(everyMillis - (now.second * 1_000L + now.nano / 1_000_000) % everyMillis)
        }
    }.distinctUntilChanged()

    private companion object {
        const val MINUTE_MILLIS = 60_000L
    }
}
