package com.example.sudoku.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPolicyTest {

    @Test
    fun validateMessageText_rejectsEmptyAndBlank() {
        assertTrue(ChatPolicy.validateMessageText("") is ValidationResult.Invalid)
        assertTrue(ChatPolicy.validateMessageText("    \n\t ") is ValidationResult.Invalid)
    }

    @Test
    fun validateMessageText_acceptsBoundaryLengthAndRejectsOverflow() {
        val exactLimit = "a".repeat(ChatPolicy.MAX_MESSAGE_LENGTH)
        val overLimit = "a".repeat(ChatPolicy.MAX_MESSAGE_LENGTH + 1)

        assertEquals(ValidationResult.Valid, ChatPolicy.validateMessageText("  $exactLimit  "))
        assertTrue(ChatPolicy.validateMessageText(overLimit) is ValidationResult.Invalid)
    }

    @Test
    fun rateLimiter_enforcesMinIntervalAndWindowBurstCap() {
        val limiter = MessageRateLimiter(
            minIntervalMs = 1_200L,
            windowMs = 30_000L,
            maxPerWindow = 3
        )

        var now = 10_000L
        assertEquals(0L, limiter.checkCooldownMs(now))
        limiter.recordAttempt(now)

        // Immediately sending again triggers min interval cooldown
        assertEquals(700L, limiter.checkCooldownMs(now + 500L))

        // After min interval passes, allowed
        now += 1_200L
        assertEquals(0L, limiter.checkCooldownMs(now))
        limiter.recordAttempt(now)

        now += 1_200L
        assertEquals(0L, limiter.checkCooldownMs(now))
        limiter.recordAttempt(now)

        // 4th attempt inside 30s window is blocked until oldest timestamp expires
        now += 1_500L
        val burstCooldown = limiter.checkCooldownMs(now)
        assertTrue("Expected burst cooldown > 0, got $burstCooldown", burstCooldown > 0L)

        // Once 30s passes after the first attempt, sending is allowed again
        assertEquals(0L, limiter.checkCooldownMs(10_000L + 30_000L))
    }
}
