package com.gluvanta.app.data

import kotlin.math.ceil

/** Recurring plans. Prices are placeholders until real products exist in Google Play Console. */
enum class Plan(val label: String, val period: String, val days: Int, val price: String) {
    WEEKLY("Weekly", "week", 7, "₹99"),
    MONTHLY("Monthly", "month", 30, "₹299"),
    ANNUAL("Annual", "year", 365, "₹1,999"),
}

sealed interface Access {
    data class Trial(val daysLeft: Int) : Access
    data class Subscribed(val plan: Plan, val untilMs: Long) : Access
    data object Expired : Access

    val allowed get() = this !is Expired
}

/** Pure entitlement logic: 15-day free trial from first launch, then a paid plan. */
object Subscription {
    const val TRIAL_DAYS = 15
    private const val DAY_MS = 24L * 60 * 60 * 1000

    // Yoga is always free; yoga nidra is a redirect to YouTube.
    const val YOGA_URL = "https://www.youtube.com/results?search_query=yoga+for+beginners+free"
    const val YOGA_NIDRA_URL = "https://www.youtube.com/results?search_query=yoga+nidra"

    fun access(nowMs: Long, trialStartMs: Long, plan: Plan?, paidUntilMs: Long): Access {
        if (plan != null && paidUntilMs > nowMs) return Access.Subscribed(plan, paidUntilMs)
        if (trialStartMs <= 0) return Access.Trial(TRIAL_DAYS)
        val left = ceil((trialStartMs + TRIAL_DAYS * DAY_MS - nowMs).toDouble() / DAY_MS).toInt()
        return if (left > 0) Access.Trial(left.coerceAtMost(TRIAL_DAYS)) else Access.Expired
    }
}
