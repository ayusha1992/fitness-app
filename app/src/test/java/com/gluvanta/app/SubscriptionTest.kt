package com.gluvanta.app

import com.gluvanta.app.data.Access
import com.gluvanta.app.data.Plan
import com.gluvanta.app.data.Subscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionTest {
    private val day = 24L * 60 * 60 * 1000
    private val t0 = 1_000_000_000_000L

    @Test fun trialStartsAt15Days() =
        assertEquals(Access.Trial(15), Subscription.access(t0, t0, null, 0))

    @Test fun trialCountsDown() =
        assertEquals(Access.Trial(5), Subscription.access(t0 + 10 * day, t0, null, 0))

    @Test fun trialExpiresAfter15Days() =
        assertEquals(Access.Expired, Subscription.access(t0 + 15 * day, t0, null, 0))

    @Test fun paidPlanOverridesExpiredTrial() {
        val a = Subscription.access(t0 + 40 * day, t0, Plan.MONTHLY, t0 + 50 * day)
        assertTrue(a is Access.Subscribed && a.allowed)
    }

    @Test fun lapsedPlanIsExpired() =
        assertEquals(Access.Expired, Subscription.access(t0 + 60 * day, t0, Plan.WEEKLY, t0 + 50 * day))
}
