package com.phoneuse.jarvis

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phoneuse.app.AppGraph
import com.phoneuse.chat.MessageRole
import com.phoneuse.ui.MainActivity
import com.phoneuse.voice.JarvisVoice
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Runs on an emulator in the build: what unit tests cannot show, his voice and what the screen looks like. */
@RunWith(AndroidJUnit4::class)
class JarvisOnPhoneTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun hisOwnVoiceIsFetchedAndSpeaks() {
        JarvisVoice.check(app)
        JarvisVoice.download(app)
        val until = SystemClock.elapsedRealtime() + 240_000
        while (JarvisVoice.state.value !is JarvisVoice.State.Ready && JarvisVoice.state.value !is JarvisVoice.State.Failed && SystemClock.elapsedRealtime() < until) Thread.sleep(300)
        Log.i("JarvisTest", "voice state ${JarvisVoice.state.value}")
        assertTrue("voice: ${JarvisVoice.state.value}", JarvisVoice.state.value == JarvisVoice.State.Ready)
        val failed = AtomicBoolean(false)
        val began = SystemClock.elapsedRealtime()
        JarvisVoice.speak(app, "Good evening, GeeGee. This is my own voice.") { failed.set(true) }
        var loud = 0f
        var first = 0L
        while (SystemClock.elapsedRealtime() - began < 40_000) {
            val l = JarvisVoice.level.value
            if (l > 0.05f && first == 0L) first = SystemClock.elapsedRealtime() - began
            loud = maxOf(loud, l)
            if (!JarvisVoice.speaking.value && (first > 0 || failed.get())) break
            Thread.sleep(20)
        }
        Log.i("JarvisTest", "first sound after $first ms, loudest $loud, failed ${failed.get()}")
        assertTrue("his voice failed and the phone's was used", !failed.get())
        assertTrue("nothing was heard", loud > 0.1f)
    }

    @Test fun pictures() {
        val out = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }
        val inst = InstrumentationRegistry.getInstrumentation()
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun shot(name: String, wait: Long) {
            Thread.sleep(wait)
            inst.uiAutomation.takeScreenshot()?.let { b -> File(out, "$name.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 70, it) } }
        }
        shot("1-open", 1500)
        shot("2-home", 6000)
        // A conversation, projected in his dark corner.
        val chat = runBlocking {
            val id = AppGraph.chats.createConversation("Saturday")
            AppGraph.chats.addMessage(id, MessageRole.USER, "What does my Saturday look like?")
            AppGraph.chats.addMessage(id, MessageRole.ASSISTANT, "Two things, GeeGee.\n\n- **10:00** Shoot at Karura Forest\n- **16:30** Call with the safari client\n\nThe morning is dry, so the shoot is safe.")
            AppGraph.chats.addMessage(id, MessageRole.USER, "Move the call to five")
            AppGraph.chats.addMessage(id, MessageRole.ASSISTANT, "Done. The call is at 17:00, which leaves you time to get back from Karura.")
            id
        }
        app.startActivity(MainActivity.openIntent(app, chat))
        shot("3-rolling", 900)
        shot("4-chat", 3500)
        inst.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        shot("5-back-home", 4500)
    }
}
