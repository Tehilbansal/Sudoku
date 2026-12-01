package com.example

import com.example.sudoku.online.EloRatingCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EloRatingCalculatorTest {

    @Test
    fun equalRatingsProduceSymmetricGainAndLoss() {
        val win = EloRatingCalculator.computeUpdate(myRating = 1200, opponentRating = 1200, won = true)
        val loss = EloRatingCalculator.computeUpdate(myRating = 1200, opponentRating = 1200, won = false)

        assertEquals(1216, win.newRating)
        assertEquals(16, win.delta)
        assertEquals(1184, loss.newRating)
        assertEquals(-16, loss.delta)
    }

    @Test
    fun upsetVictoryEarnsMorePointsThanExpectedVictory() {
        val upsetWin = EloRatingCalculator.computeUpdate(myRating = 1100, opponentRating = 1400, won = true)
        val expectedWin = EloRatingCalculator.computeUpdate(myRating = 1400, opponentRating = 1100, won = true)

        assertTrue("Upset delta (${upsetWin.delta}) should exceed expected delta (${expectedWin.delta})", upsetWin.delta > expectedWin.delta)
        assertTrue("All deltas must stay within Firestore security rule bound <= 40", upsetWin.delta <= 40)
    }

    @Test
    fun ratingClampsAtMinimumFloor() {
        val lossAtFloor = EloRatingCalculator.computeUpdate(
            myRating = EloRatingCalculator.MIN_RATING,
            opponentRating = 1200,
            won = false
        )
        assertEquals(EloRatingCalculator.MIN_RATING, lossAtFloor.newRating)
    }

    @Test
    fun matchmakingRatingWindowExpandsProgressivelyOverTime() {
        val w0 = EloRatingCalculator.matchmakingWindowForElapsedSeconds(0)
        val w12 = EloRatingCalculator.matchmakingWindowForElapsedSeconds(12)
        val w30 = EloRatingCalculator.matchmakingWindowForElapsedSeconds(30)
        val w60 = EloRatingCalculator.matchmakingWindowForElapsedSeconds(60)

        assertEquals(75, w0)
        assertEquals(150, w12)
        assertEquals(300, w30)
        assertEquals(600, w60)
        assertTrue(w0 < w12 && w12 < w30 && w30 < w60)
    }
}
