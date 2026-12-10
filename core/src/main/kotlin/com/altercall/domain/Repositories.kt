package com.altercall.domain

/** Read-side snapshot used on the screening hot path. Implementations must be in-memory. */
interface RuleSnapshot {
    fun isAllowed(e164: String): Boolean
    fun isBlocked(e164: String): Boolean
    /** Returns the longest matching BLOCK prefix, or null. */
    fun blockedPrefix(e164: String): String?
    fun allowedPrefix(e164: String): String?

    companion object {
        fun of(rules: List<ScreeningRule>): RuleSnapshot = InMemoryRuleSnapshot(rules)
    }
}

private class InMemoryRuleSnapshot(rules: List<ScreeningRule>) : RuleSnapshot {
    private val allow = rules.filter { it.type == RuleType.ALLOW }.mapTo(HashSet()) { it.pattern }
    private val block = rules.filter { it.type == RuleType.BLOCK }.mapTo(HashSet()) { it.pattern }
    private val prefixBlock = rules.filter { it.type == RuleType.PREFIX_BLOCK }.map { it.pattern }.sortedByDescending { it.length }
    private val prefixAllow = rules.filter { it.type == RuleType.PREFIX_ALLOW }.map { it.pattern }.sortedByDescending { it.length }

    override fun isAllowed(e164: String) = e164 in allow
    override fun isBlocked(e164: String) = e164 in block
    override fun blockedPrefix(e164: String) = prefixBlock.firstOrNull { e164.startsWith(it) }
    override fun allowedPrefix(e164: String) = prefixAllow.firstOrNull { e164.startsWith(it) }
}

/** Abstraction over the on-device ML model so the engine is testable without LiteRT. */
fun interface SpamModel {
    /** @return spam probability in [0,1], or null if the model is unavailable. */
    fun score(features: FloatArray): Double?
}
