package com.example.sudoku.online

import com.example.sudoku.engine.Difficulty
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

class UsernameTakenException(message: String) : IllegalStateException(message)

class ProfileRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("You must sign in with Google before editing your profile.")
    }

    /**
     * Atomically updates the owner's private Account Name, public Display Name, and unique Username.
     * Enforces uniqueness via `/usernames/{username}` inside a single Firestore transaction,
     * releases any previously owned username, and syncs public Display Name + Username to leaderboards.
     * Private Account Name and email are NEVER written to public collections.
     */
    suspend fun saveProfile(
        rawAccountName: String,
        rawDisplayName: String,
        rawUsername: String
    ): Result<PlayerProfile> {
        val accountName = rawAccountName.trim()
        val displayName = rawDisplayName.trim()
        val normalizedUsername = UsernameValidator.normalize(rawUsername)

        val accountValidation = UsernameValidator.validateAccountName(accountName)
        if (accountValidation is ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(accountValidation.reason))
        }
        val displayValidation = UsernameValidator.validateDisplayName(displayName)
        if (displayValidation is ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(displayValidation.reason))
        }
        val usernameValidation = UsernameValidator.validateUsername(
            raw = normalizedUsername,
            allowEmpty = true
        )
        if (usernameValidation is ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(usernameValidation.reason))
        }

        var currentPath = "playerProfiles"
        return try {
            val uid = requireUserId()
            val profileRef = db.collection("playerProfiles").document(uid)
            currentPath = profileRef.path

            val savedProfile = db.runTransaction { transaction ->
                val profileSnap = transaction.get(profileRef)
                val existingProfile = if (profileSnap.exists()) {
                    profileSnap.toObject(
                        PlayerProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                } else {
                    null
                }

                val oldUsername = existingProfile?.username?.trim()?.lowercase().orEmpty()
                val newUsernameRef = if (normalizedUsername.isNotEmpty()) {
                    db.collection("usernames").document(normalizedUsername)
                } else {
                    null
                }
                val oldUsernameRef = if (oldUsername.isNotEmpty() && oldUsername != normalizedUsername) {
                    db.collection("usernames").document(oldUsername)
                } else {
                    null
                }

                // Read ALL documents before performing any writes in the transaction.
                val newUsernameSnap = newUsernameRef?.let { transaction.get(it) }
                val oldUsernameSnap = oldUsernameRef?.let { transaction.get(it) }
                val lbRefsAndSnaps = Difficulty.entries.map { diff ->
                    val ref = db.collection("leaderboards")
                        .document(diff.id)
                        .collection("entries")
                        .document(uid)
                    ref to transaction.get(ref)
                }

                if (newUsernameSnap != null && newUsernameSnap.exists()) {
                    val existingOwner = newUsernameSnap.getString("userId").orEmpty()
                    if (existingOwner != uid) {
                        throw UsernameTakenException(
                            "Username @$normalizedUsername is already taken. Try another handle."
                        )
                    }
                }

                // 1. Write / update owner-only profile (private accountName + public displayName & username).
                if (!profileSnap.exists()) {
                    val createPayload = mapOf(
                        "userId" to uid,
                        "accountName" to accountName,
                        "displayName" to displayName,
                        "username" to "",
                        "easyRating" to EloRatingCalculator.INITIAL_RATING.toLong(),
                        "easyWins" to 0L,
                        "easyLosses" to 0L,
                        "mediumRating" to EloRatingCalculator.INITIAL_RATING.toLong(),
                        "mediumWins" to 0L,
                        "mediumLosses" to 0L,
                        "hardRating" to EloRatingCalculator.INITIAL_RATING.toLong(),
                        "hardWins" to 0L,
                        "hardLosses" to 0L,
                        "lastAppliedMatchId" to "",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    transaction.set(profileRef, createPayload)
                } else {
                    transaction.update(
                        profileRef,
                        mapOf(
                            "accountName" to accountName,
                            "displayName" to displayName,
                            "username" to normalizedUsername,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                // 2. Release old username atomically if the user changed or cleared it.
                if (oldUsernameRef != null &&
                    oldUsernameSnap != null &&
                    oldUsernameSnap.exists() &&
                    oldUsernameSnap.getString("userId") == uid
                ) {
                    transaction.delete(oldUsernameRef)
                }

                // 3. Claim or update public username document (ONLY public fields, zero PII).
                if (profileSnap.exists() && newUsernameRef != null) {
                    if (newUsernameSnap != null && newUsernameSnap.exists()) {
                        transaction.update(
                            newUsernameRef,
                            mapOf(
                                "displayName" to displayName,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    } else {
                        transaction.set(
                            newUsernameRef,
                            mapOf(
                                "username" to normalizedUsername,
                                "userId" to uid,
                                "displayName" to displayName,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }

                // 4. Sync public displayName & username to existing ranked leaderboard entries (never accountName/email).
                for ((lbRef, lbSnap) in lbRefsAndSnaps) {
                    if (lbSnap.exists()) {
                        transaction.update(
                            lbRef,
                            mapOf(
                                "displayName" to displayName,
                                "username" to normalizedUsername,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }

                (existingProfile ?: PlayerProfile(id = uid, userId = uid)).copy(
                    accountName = accountName,
                    displayName = displayName,
                    username = if (profileSnap.exists()) normalizedUsername else ""
                )
            }.await()

            // If profile didn't exist yet and user supplied a username, follow up with a single claim transaction.
            if (savedProfile.username != normalizedUsername && normalizedUsername.isNotEmpty()) {
                return saveProfile(accountName, displayName, normalizedUsername)
            }

            Result.success(savedProfile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: UsernameTakenException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }
}
