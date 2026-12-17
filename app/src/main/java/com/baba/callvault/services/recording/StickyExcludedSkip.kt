/*
 * CallVault: FOSS call recording, self-contained over embedded ADB
 *  Copyright (C) 2026-present The CallVault Authors
 *  This software is licensed under the GNU General Public License v3 or later, with additional terms as permitted under Section 7.
 *  The full license text is available in the LICENSE file at the root of this project.
 *  This software is distributed WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 */

package com.baba.callvault.services.recording

import com.baba.callvault.services.recording.CallAppIdentity.Kind

/**
 * Personal patch "sticky-excluded-skip": once a call was confirmed as an excluded app's call and skipped, a skip-watch
 * read only reverses the skip when it shows evidence of ANOTHER call, not merely when the excluded app's own call stops
 * looking fully CONFIRMED.
 *
 * Seen on HyperOS with ChatGPT voice (2026-12-17): at hang-up ChatGPT released its VOICE_COMMUNICATION capture a moment
 * before its call-voice player, so the watch read PLAYBACK_ONLY (play and mode still ChatGPT's uid) and upstream reversed
 * the skip and started recording. A mute that closes the capture mid-call would look the same.
 *
 * A watch read keeps the skip only when it was really read and nothing in it belongs to a non-excluded app:
 *  - not UNKNOWN (no answer) and the capture source was readable: fail open, as upstream, when blind;
 *  - no capture or player of a non-excluded (or unnamed) app ([CallAppIdentity.Verdict.nonExcludedSeen]);
 *  - not DISAGREE (two apps, or the mode/Telecom pointing elsewhere while the excluded app still captures).
 * Every other read reverses exactly as upstream does. All logic lives here so the upstream files carry only the hook.
 */
internal object StickyExcludedSkip {

    private val KEEPING_KINDS = setOf(Kind.CONFIRMED, Kind.CAPTURE_ONLY, Kind.PLAYBACK_ONLY, Kind.PENDING)

    /** True when this skip-watch [read] must not reverse the skip of [skippedPkg]'s call. */
    fun keeps(read: CallAppIdentity.Verdict, @Suppress("UNUSED_PARAMETER") skippedPkg: String): Boolean =
        read.identity.kind in KEEPING_KINDS && !read.capUnread && !read.nonExcludedSeen
}
