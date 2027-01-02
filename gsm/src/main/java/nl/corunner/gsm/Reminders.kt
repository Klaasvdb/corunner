package nl.corunner.gsm

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.haaik.data.attempt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.corunner.plan.Air
import nl.corunner.plan.Coach
import nl.corunner.plan.Kind
import nl.corunner.plan.Weather
import java.time.LocalDate
import java.time.ZonedDateTime

/** Herinnert de avond ervoor en op de dag zelf aan een training. De wekkers mogen een paar minuten schuiven; dat spaart batterij. */
object Reminders {
    private const val CHANNEL = "trainingen"
    const val EVE = "nl.corunner.AVOND"
    const val DAY = "nl.corunner.DAG"

    private fun intent(context: Context, what: String) = PendingIntent.getBroadcast(
        context, if (what == EVE) 1 else 2, Intent(context, ReminderReceiver::class.java).setAction(what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(context: Context, d: PlanData, exercises: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        fun set(what: String, on: Boolean, minutes: Int) {
            val p = intent(context, what)
            if (!on || d.plan == null && !exercises) return alarms.cancel(p)
            val now = ZonedDateTime.now()
            var t = now.toLocalDate().atTime(minutes / 60, minutes % 60).atZone(now.zone)
            if (!t.isAfter(now)) t = now.toLocalDate().plusDays(1).atTime(minutes / 60, minutes % 60).atZone(now.zone)
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.toInstant().toEpochMilli(), p)
        }
        set(EVE, d.eveBefore, d.eveAt)
        set(DAY, d.sameDay, d.dayAt)
    }

    suspend fun show(context: Context, what: String) {
        val d = context.phone.plans.load()
        if (what == EVE && !d.eveBefore || what == DAY && !d.sameDay) return
        val today = LocalDate.now()
        val date = if (what == EVE) today.plusDays(1) else today
        val s = d.plan?.let { plan ->
            val coach = Coach(plan, context.phone.trainings.load(), d.verdicts, today)
            plan.sessions.firstOrNull { it.date == date && it.id !in coach.done }
        }
        val routine = context.phone.routine.load()
        val exercises = routine.open(date)
        if (s == null && !exercises) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val whenText = if (what == EVE) "Morgen" else "Vandaag"
        if (s == null) return post(context, "$whenText: je oefeningen", routine.list.joinToString(", ") { it.name } + ".", MainActivity.EXERCISES)
        fun tell(weather: Weather?, air: Air?, quiet: Boolean) = post(
            context, "$whenText: ${s.title.lowercase()}",
            listOfNotNull(
                if (s.kind == Kind.RACE) s.note else s.detail + s.hrHigh?.let { ", hartslag tot $it" }.orEmpty() + ".",
                weather?.let { "${it.low} tot ${it.high} °C, ${it.rain}% kans op regen." }, (weather?.warnings.orEmpty() + air?.warnings.orEmpty()).joinToString(". ").takeIf { it.isNotEmpty() }?.plus("."),
                if (exercises) "Ook je oefeningen staan op het programma." else null,
            ).joinToString(" "),
            s.id, quiet,
        )
        // Eerst melden, dan pas internet: Android geeft maar enkele seconden, en een trage dienst mag de herinnering niet kosten.
        tell(null, null, false)
        val (lat, lon) = context.phone.placeFor(s.id) ?: return
        val scope = context.phone.scope
        val weather = scope.async { Forecast.on(date, lat, lon) }
        val air = scope.async { Forecast.air(date, lat, lon) }
        withTimeoutOrNull(4000) { joinAll(weather, air) }
        if (weather.ready() != null || air.ready() != null) tell(weather.ready(), air.ready(), true)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> Deferred<T>.ready(): T? = if (isCompleted && !isCancelled) getCompleted() else null

    /** [open]: het id van een training, of [MainActivity.EXERCISES]. [quiet]: vult de melding aan zonder opnieuw te trillen. */
    private fun post(context: Context, title: String, text: String, open: String, quiet: Boolean = false) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Trainingen", NotificationManager.IMPORTANCE_DEFAULT))
        val tap = PendingIntent.getActivity(context, 3, Intent(context, MainActivity::class.java).putExtra(MainActivity.SESSION, open), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            1, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_run).setContentTitle(title)
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(tap).setAutoCancel(true).setOnlyAlertOnce(quiet).build(),
        )
    }
}

/** Ook na herstarten, een update of een andere tijdzone moeten de wekkers weer juist staan. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val wait = goAsync()
        context.phone.scope.launch {
            try {
                withTimeoutOrNull(9000) {
                    context.phone.refresh()
                    val what = intent.action
                    if (what == Reminders.EVE || what == Reminders.DAY) attempt { Reminders.show(context, what) }
                }
            } finally {
                wait.finish()
            }
        }
    }
}
