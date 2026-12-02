package com.example.sudoku.online

sealed interface ValidationResult {
    data object Valid : ValidationResult
    data class Invalid(val reason: String) : ValidationResult
}

object UsernameValidator {
    const val MIN_USERNAME_LENGTH = 3
    const val MAX_USERNAME_LENGTH = 20
    const val MAX_DISPLAY_NAME_LENGTH = 50
    const val MAX_ACCOUNT_NAME_LENGTH = 80

    private val USERNAME_REGEX = Regex("^[a-z0-9][a-z0-9_]{2,19}$")

    private val RESERVED_USERNAMES = setOf(
        "admin",
        "administrator",
        "support",
        "system",
        "official",
        "moderator",
        "staff",
        "root",
        "zen",
        "zensudoku",
        "sudoku",
        "null",
        "undefined",
        "anonymous",
        "guest"
    )

    /**
     * Normalizes user-entered handle text by trimming whitespace, stripping any leading '@',
     * and converting to lowercase.
     */
    fun normalize(raw: String): String {
        return raw.trim().removePrefix("@").trim().lowercase()
    }

    /**
     * Validates a normalized or raw username against backend Firestore security rules.
     */
    fun validateUsername(raw: String, allowEmpty: Boolean = false): ValidationResult {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) {
            return if (allowEmpty) {
                ValidationResult.Valid
            } else {
                ValidationResult.Invalid("Enter a username (3–20 characters).")
            }
        }
        if (normalized.length < MIN_USERNAME_LENGTH) {
            return ValidationResult.Invalid("Username must be at least $MIN_USERNAME_LENGTH characters.")
        }
        if (normalized.length > MAX_USERNAME_LENGTH) {
            return ValidationResult.Invalid("Username must be at most $MAX_USERNAME_LENGTH characters.")
        }
        if (!normalized.first().let { it in 'a'..'z' || it in '0'..'9' }) {
            return ValidationResult.Invalid("Username must start with a letter or number.")
        }
        if (!USERNAME_REGEX.matches(normalized)) {
            return ValidationResult.Invalid("Use only lowercase letters, numbers, and underscores.")
        }
        if (normalized in RESERVED_USERNAMES) {
            return ValidationResult.Invalid("That username is reserved. Please choose another.")
        }
        return ValidationResult.Valid
    }

    fun validateDisplayName(raw: String): ValidationResult {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult.Invalid("Public Display Name cannot be empty.")
            trimmed.length > MAX_DISPLAY_NAME_LENGTH ->
                ValidationResult.Invalid("Display Name must be $MAX_DISPLAY_NAME_LENGTH characters or fewer.")
            else -> ValidationResult.Valid
        }
    }

    fun validateAccountName(raw: String): ValidationResult {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult.Invalid("Account Name cannot be empty.")
            trimmed.length > MAX_ACCOUNT_NAME_LENGTH ->
                ValidationResult.Invalid("Account Name must be $MAX_ACCOUNT_NAME_LENGTH characters or fewer.")
            else -> ValidationResult.Valid
        }
    }

    /**
     * Deterministic pair document ID matching `expectedPairId(uidA, uidB)` in `firestore.rules`.
     */
    fun invitePairId(uidA: String, uidB: String): String {
        return if (uidA < uidB) "${uidA}__${uidB}" else "${uidB}__${uidA}"
    }
}
