/*
 * CallVault: FOSS call recording, self-contained over embedded ADB
 *  Copyright (C) 2026-present The CallVault Authors
 *  This software is licensed under the GNU General Public License v3 or later, with additional terms as permitted under Section 7.
 *  The full license text is available in the LICENSE file at the root of this project.
 *  This software is distributed WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 */

package com.baba.callvault.services.recording

import com.baba.callvault.services.recording.CallAppIdentity.UidApp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Personal patch "sticky-excluded-skip". Written against upstream API only (VoipStartRun, CallAppIdentity,
 * CallCandidatesAnswer), so it passes on any upstream that stops reversing a skip for the excluded app's own call.
 *
 * The shapes are the identity reads of a real ChatGPT voice call on HyperOS (2026-12-17, uid 10198): CONFIRMED with the
 * mode owner read, then, at hang-up, the capture gone while ChatGPT's player and mode stay (PLAYBACK_ONLY), which upstream
 * turned into "skip reversed -> RECORD".
 */
class StickyExcludedSkipTest {

    private val chatgpt = 10198
    private val whatsapp = 10200
    private val apps = mapOf(chatgpt to UidApp.Pkg("com.openai.chatgpt"), whatsapp to UidApp.Pkg("com.whatsapp"))
    private val excluded = setOf("com.openai.chatgpt")

    private fun verdict(answer: String) =
        CallAppIdentity.decide(CallCandidatesAnswer.parse(answer), { apps[it] ?: UidApp.Unknown }, excluded)

    private fun ans(cap: String, play: String, mode: String) = "v1;cap=$cap;play=$play;mode=$mode;tel=empty;filtered=0;ms=2"

    private val chatgptCall = ans("$chatgpt:VC:false", "$chatgpt", "$chatgpt")
    private val chatgptCaptureClosed = ans("empty", "$chatgpt", "$chatgpt")
    private val chatgptAllGone = ans("empty", "empty", "empty")
    private val whatsappCall = ans("$whatsapp:VC:false", "$whatsapp", "$whatsapp")
    private val whatsappPlayerOnly = ans("empty", "$chatgpt,$whatsapp", "$whatsapp")
    private val capUnread = ans("unread", "$chatgpt", "$chatgpt")

    private class Queue : VoipStartRun.Scheduler {
        val now = ArrayDeque<Runnable>()
        val delayed = LinkedHashMap<Runnable, Long>()
        override fun post(work: Runnable): Boolean { now.addLast(work); return true }
        override fun postDelayed(work: Runnable, delayMs: Long): Boolean { delayed[work] = delayMs; return true }
        override fun remove(work: Runnable) { now.remove(work); delayed.remove(work) }
        fun drain() { while (now.isNotEmpty()) now.removeFirst().run() }
        fun fireDelayed() { val due = delayed.keys.toList(); delayed.clear(); due.forEach { it.run() }; drain() }
    }

    private class Effects(val answers: ArrayDeque<CallAppIdentity.Verdict>) : VoipStartRun.Effects {
        val events = mutableListOf<String>()
        override fun read(run: VoipStartRun, purpose: StartSkipFlow.Purpose): CallAppIdentity.Verdict {
            events += "read $purpose"
            return answers.removeFirst()
        }
        override fun proceed(run: VoipStartRun, read: CallAppIdentity.Verdict, confirmTookMs: Long?, trigger: String?) {
            events += "proceed"
        }
        override fun skip(run: VoipStartRun, pkg: String, read: CallAppIdentity.Verdict, confirmTookMs: Long, trigger: String) {
            events += "skip $pkg"
        }
        override fun reverse(run: VoipStartRun, read: CallAppIdentity.Verdict) { events += "reverse ${read.identity.kind}" }
        override fun endedUndecided(run: VoipStartRun) { events += "ended undecided" }
        override fun stepFailed(run: VoipStartRun, step: VoipStartRun.StepName, failure: VoipStartRun.StepFailure, final: Boolean) {
            events += "failed"
        }
    }

    /** Skips a ChatGPT call (R1 + R2), then runs one skip-watch read per [watch] answer. */
    private fun skippedThenWatch(vararg watch: String): List<String> {
        val q = Queue()
        val fx = Effects(ArrayDeque((listOf(chatgptCall, chatgptCall) + watch).map(::verdict)))
        val run = VoipStartRun(1, q, fx) { 0L }
        run.begin(); q.drain(); q.fireDelayed()
        repeat(watch.size) { run.onAudioChange(); q.drain() }
        return fx.events
    }

    @Test fun `ChatGPT's hang-up shape (capture closed, its player and mode still there) keeps the skip`() {
        val events = skippedThenWatch(chatgptCaptureClosed, chatgptAllGone)
        assertEquals(listOf("read R1", "read R2", "skip com.openai.chatgpt", "read WATCH", "read WATCH"), events)
    }

    @Test fun `a capture gap mid-call (mute) keeps the skip, and the call stays skipped after it`() {
        val events = skippedThenWatch(chatgptCaptureClosed, chatgptCall, chatgptCaptureClosed)
        assertEquals("skip com.openai.chatgpt", events[2])
        assertEquals(listOf("read WATCH", "read WATCH", "read WATCH"), events.drop(3))
    }

    @Test fun `another app's call still reverses the skip`() {
        val events = skippedThenWatch(whatsappCall)
        assertEquals("reverse CONFIRMED", events.last())
    }

    @Test fun `another app's call-voice player still reverses the skip`() {
        val events = skippedThenWatch(whatsappPlayerOnly)
        assertEquals("reverse PLAYBACK_ONLY", events.last())
    }

    @Test fun `a blind read still reverses (fail open, as upstream)`() {
        assertEquals("reverse PLAYBACK_ONLY", skippedThenWatch(capUnread).last())
        assertEquals("reverse UNKNOWN", skippedThenWatch("garbage").last())
    }
}
