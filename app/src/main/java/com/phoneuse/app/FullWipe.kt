package com.phoneuse.app

import com.phoneuse.i18n.tr
import android.app.NotificationManager
import android.content.Context
import com.phoneuse.chat.ChatDb
import com.phoneuse.chat.ChatDbSchema
import com.phoneuse.phone.NotificationStore
import com.phoneuse.proactive.ProactiveSystem
import com.phoneuse.routine.DeferredRun
import com.phoneuse.routine.RoutineSystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings "모든 데이터 지우기", all of it in one place and off the main thread: conversations, the
 * notification history, nudges and typed asks, usage counts, routines with their reminders, queued runs and
 * geofences, memories and app tips, the "나에 대해" text, this app's notifications in the shade, the camera
 * cache, and finally the database file is compacted so deleted text leaves the disk. Connector sign-ins stay
 * (the dialog says so). Each part fails on its own, so one broken store never keeps the rest; the result names
 * the parts that failed.
 */
object FullWipe {
    private val LOG: java.util.logging.Logger = java.util.logging.Logger.getLogger("FullWipe")

    /** Runs every part; returns the names of those that failed. */
    suspend fun run(context: Context): List<String> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        runParts(
            listOf(
                "Chats" to {
                    ReadAloud.stop()
                    for (c in AppGraph.chats.conversations().first()) AppGraph.chats.delete(c.id)
                },
                "Notification history" to { NotificationStore.get(app).clear() },
                "Proactive help" to { ProactiveSystem.get(app).clearNow() },
                "Usage" to { AppGraph.usage.clear() },
                "Routines" to {
                    val routines = RoutineSystem.get(app)
                    val store = routines.store
                    for (r in store.all()) store.delete(r.id)
                    store.removeReminders(store.reminders().mapTo(HashSet()) { it.id })
                    store.editDeferred { emptyList<DeferredRun>() to Unit }
                    store.fires = emptyList()
                    routines.geofences.clear()
                    // Re-plans from the now-empty store: the next alarm is cancelled.
                    routines.changed()
                },
                "Memories" to {
                    AppGraph.memories.deleteAll()
                    AppGraph.memories.deleteAllTips()
                },
                "About me" to {
                    val p = AppGraph.settings.personalization.first()
                    if (p.about.isNotEmpty()) AppGraph.settings.setPersonalization(p.copy(about = ""))
                },
                "Notifications" to { app.getSystemService(NotificationManager::class.java)?.cancelAll() },
                "Temporary photos" to { File(app.cacheDir, "camera").deleteRecursively() },
                // Last, after every delete: deleted text leaves the full-text segments and the free pages.
                "Storage cleanup" to {
                    val db = ChatDb.get(app).writable
                    ChatDbSchema.compact.forEach(db::execSQL)
                },
            ),
        )
    }

    /** Runs each part in order whatever the others do; the names of the parts that threw. */
    suspend fun runParts(parts: List<Pair<String, suspend () -> Unit>>): List<String> =
        parts.mapNotNull { (name, block) ->
            try {
                block()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LOG.warning("wiping $name failed: ${e.javaClass.simpleName}")
                name
            }
        }

    /** What the toast says after [run]. */
    fun resultText(failed: List<String>): String =
        if (failed.isEmpty()) "Erased all chats and memories"
        else "Couldn't erase some items: ${failed.joinToString(", ")}"
}
