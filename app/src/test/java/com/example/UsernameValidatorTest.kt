package com.example

import com.example.sudoku.online.UsernameValidator
import com.example.sudoku.online.ValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsernameValidatorTest {

    @Test
    fun normalizeStripsAtPrefixWhitespaceAndLowercases() {
        assertEquals("zen_master_99", UsernameValidator.normalize("  @Zen_Master_99  "))
        assertEquals("alice", UsernameValidator.normalize("ALICE"))
        assertEquals("", UsernameValidator.normalize("  @  "))
    }

    @Test
    fun acceptsValidNormalizedUsernames() {
        assertTrue(UsernameValidator.validateUsername("zen_player") is ValidationResult.Valid)
        assertTrue(UsernameValidator.validateUsername("@Player_123") is ValidationResult.Valid)
        assertTrue(UsernameValidator.validateUsername("abc") is ValidationResult.Valid)
        assertTrue(UsernameValidator.validateUsername("a1234567890123456789") is ValidationResult.Valid)
    }

    @Test
    fun rejectsInvalidOrReservedUsernames() {
        assertTrue(UsernameValidator.validateUsername("ab") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateUsername("a12345678901234567890") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateUsername("_leading") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateUsername("bad-char") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateUsername("bad space") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateUsername("admin") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateUsername("SUPPORT") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateUsername("", allowEmpty = false) is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateUsername("", allowEmpty = true) is ValidationResult.Valid)
    }

    @Test
    fun validatesAccountAndDisplayNames() {
        assertTrue(UsernameValidator.validateAccountName("Priya Sharma") is ValidationResult.Valid)
        assertTrue(UsernameValidator.validateAccountName("   ") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateDisplayName("Zen Solver") is ValidationResult.Valid)
        assertTrue(UsernameValidator.validateDisplayName("") is ValidationResult.Invalid)
        assertTrue(UsernameValidator.validateDisplayName("a".repeat(51)) is ValidationResult.Invalid)
    }

    @Test
    fun deterministicInvitePairIdIsSymmetric() {
        val pairAB = UsernameValidator.invitePairId("uid_alpha", "uid_beta")
        val pairBA = UsernameValidator.invitePairId("uid_beta", "uid_alpha")
        assertEquals("uid_alpha__uid_beta", pairAB)
        assertEquals(pairAB, pairBA)
    }
}
