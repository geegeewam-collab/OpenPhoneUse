package com.phoneuse.jarvis

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.phoneuse.app.AppGraph
import com.phoneuse.phone.AndroidAlarmSource
import com.phoneuse.phone.AndroidCalendarSource
import com.phoneuse.routine.RoutineSystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** What happens around Jarvis: when they met, when the user was last here, the battery, the weather and the plans. */
object JarvisLife {
    private const val TAG = "JarvisLife"
    private const val PREFS = "jarvis_life"
    private const val FIRST_DAY = "first_day"
    private const val LAST_SEEN = "last_seen"

    /** Nairobi, where his window looks out. A fixed place, so the user's own location is never sent. */
    private const val WEATHER =
        "https://api.open-meteo.com/v1/forecast?latitude=-1.286&longitude=36.817&current=temperature_2m,weather_code,cloud_cover"
    private const val WEATHER_FRESH_MS = 30 * 60_000L

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Days together, today included. The first call ever is the day they meet. */
    fun days(context: Context): Int {
        val p = prefs(context)
        val today = LocalDate.now().toEpochDay()
        val first = p.getLong(FIRST_DAY, -1L)
        if (first < 0) {
            p.edit().putLong(FIRST_DAY, today).apply()
            return 1
        }
        return (today - first).toInt().coerceAtLeast(0) + 1
    }

    /** Hours since the user was last in the room; null the first time. */
    fun awayHours(context: Context): Float? {
        val last = prefs(context).getLong(LAST_SEEN, -1L)
        return if (last < 0) null else (System.currentTimeMillis() - last).coerceAtLeast(0L) / 3_600_000f
    }

    fun seen(context: Context) = prefs(context).edit().putLong(LAST_SEEN, System.currentTimeMillis()).apply()

    /** Part of "delete all data": they meet again for the first time. */
    fun forget(context: Context) = prefs(context).edit().clear().apply()

    private const val VISITS = "visits"

    /** Counts a visit to the room and says whether the names of its things should still be shown. */
    fun stillNew(context: Context): Boolean {
        val p = prefs(context)
        val n = p.getInt(VISITS, 0)
        if (n <= NEW_VISITS) p.edit().putInt(VISITS, n + 1).apply()
        return n < NEW_VISITS
    }

    private const val NEW_VISITS = 5

    data class Power(val level: Float, val charging: Boolean)

    /** The battery, now and whenever it changes. */
    fun power(context: Context): Flow<Power> = callbackFlow {
        val app = context.applicationContext
        fun read(i: Intent?) {
            i ?: return
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            if (level >= 0) trySend(Power(level.toFloat() / scale, i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0))
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = read(intent)
        }
        read(ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED))
        awaitClose { runCatching { app.unregisterReceiver(receiver) } }
    }.distinctUntilChanged()

    private val _outside = MutableStateFlow<Outside?>(null)
    val outside: StateFlow<Outside?> = _outside.asStateFlow()
    @Volatile private var outsideAt = 0L

    /** Looks at the weather, at most every half hour. Without a connection the last look stays. */
    suspend fun lookOutside() = withContext(Dispatchers.IO) {
        if (System.currentTimeMillis() - outsideAt < WEATHER_FRESH_MS) return@withContext
        try {
            val http = AppGraph.http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
            http.newCall(Request.Builder().url(WEATHER).build()).execute().use { r ->
                if (!r.isSuccessful) return@withContext
                val now = Json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject["current"] as? JsonObject ?: return@withContext
                fun num(k: String) = (now[k] as? JsonPrimitive)?.doubleOrNull
                _outside.value = Outside(
                    Math.round(num("temperature_2m") ?: return@withContext).toInt(),
                    (num("weather_code") ?: 0.0).toInt(),
                    ((num("cloud_cover") ?: 20.0) / 100.0).toFloat().coerceIn(0f, 1f),
                )
                outsideAt = System.currentTimeMillis()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "no weather: ${e.javaClass.simpleName}")
        }
    }

    fun canReadCalendar(context: Context): Boolean = AndroidCalendarSource(context.applicationContext).canRead()

    /** Everything on the calendar in [month]. A source that cannot be read is left out. */
    suspend fun agenda(context: Context, month: YearMonth = YearMonth.now()): List<AgendaItem> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val calendar = AndroidCalendarSource(app)
        val store = safe { RoutineSystem.get(app).store }
        Agenda.build(
            month, LocalDate.now(), ZoneId.systemDefault(),
            events = safe { if (calendar.canRead()) calendar.events(month.atDay(1).atStartOfDay(), month.plusMonths(1).atDay(1).atStartOfDay()) else null }.orEmpty(),
            reminders = safe { store?.reminders() }.orEmpty(),
            alarm = safe { AndroidAlarmSource(app).next()?.withZoneSameInstant(ZoneId.systemDefault())?.toLocalDateTime() },
            routines = safe { store?.all() }.orEmpty(),
            memories = safe { AppGraph.memories.observeOnce() }.orEmpty(),
        )
    }

    private inline fun <T> safe(block: () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "a calendar source failed: ${e.javaClass.simpleName}")
        null
    }
}
