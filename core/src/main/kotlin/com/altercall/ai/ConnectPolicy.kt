package com.altercall.ai

import com.altercall.domain.IntentResult
import com.altercall.domain.Sensitivity

/**
 * What the AI does with a caller once it has heard them (1.5.0): ring the user, or keep the call and take a voice note.
 * Pure: what the caller said ([IntentResult]), how risky the number is, and the screening mode go in, a decision comes
 * out. Sales and scam callers never get here; the receptionist rules deal with them.
 */
object ConnectPolicy {

    enum class Decision { CONNECT, VOICE_NOTE }

    /** From here on a number is too risky to ring for, whatever the caller claims (a spoofed "bank", for example). */
    const val HIGH_RISK = 0.70
    /** A caller who won't say why they are calling is only connected below this. It is Balanced's screening threshold. */
    val VAGUE_RISK: Double = SpamRiskEngine.thresholds(Sensitivity.BALANCED).screen

    /** The caller gave a believable reason: a delivery, an appointment, family, friends. */
    fun forGenuineCaller(risk: Double): Decision = if (risk >= HIGH_RISK) Decision.VOICE_NOTE else Decision.CONNECT

    /**
     * The caller was asked twice and still didn't say what they want. Someone the user has saved is connected. For
     * strangers, only Balanced connects them, and only when nothing about the number looks risky.
     */
    fun forVagueCaller(risk: Double, mode: Sensitivity, knownCaller: Boolean): Decision = when {
        knownCaller -> Decision.CONNECT
        mode == Sensitivity.BALANCED && risk < VAGUE_RISK -> Decision.CONNECT
        else -> Decision.VOICE_NOTE
    }
}
