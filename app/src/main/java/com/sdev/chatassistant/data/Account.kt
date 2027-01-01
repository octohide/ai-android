package com.sdev.chatassistant.data

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.GoogleAuthProvider
import com.sdev.chatassistant.BuildConfig
import kotlinx.coroutines.tasks.await

/**
 * Optional Google sign-in. Everyone starts as an anonymous user; signing in links Google to
 * that same account, so the ID, credits and creations stay. If this Google account already
 * has an account here (e.g. from another phone), we switch to it instead.
 */
object Account {
    sealed class Result {
        object Linked : Result()      // this phone's account now has Google attached
        object Switched : Result()    // signed in to the account this Google already had
        object Canceled : Result()
        data class Failed(val message: String) : Result()
    }

    val email: String? get() = FirebaseAuth.getInstance().currentUser?.email?.takeIf { it.isNotBlank() }
    val isGuest: Boolean get() = FirebaseAuth.getInstance().currentUser?.isAnonymous != false

    suspend fun signInWithGoogle(activity: Activity): Result {
        return try {
            val cm = CredentialManager.create(activity)
            // 1) The usual Google account picker (bottom sheet) with every account on the phone.
            // 2) If that finds nothing, the full "Sign in with Google" screen.
            val cred = try {
                val idOption = GetGoogleIdOption.Builder()
                    .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .build()
                cm.getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(idOption).build()).credential
            } catch (e: NoCredentialException) {
                val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
                cm.getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(option).build()).credential
            }
            if (cred !is CustomCredential || cred.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                return Result.Failed("Unexpected sign-in response")
            }
            val firebaseCred = GoogleAuthProvider.getCredential(GoogleIdTokenCredential.createFrom(cred.data).idToken, null)
            val auth = FirebaseAuth.getInstance()
            val user = auth.currentUser
            if (user == null) {
                auth.signInWithCredential(firebaseCred).await(); Result.Switched
            } else try {
                user.linkWithCredential(firebaseCred).await()
                user.reload().await()
                Result.Linked
            } catch (e: FirebaseAuthUserCollisionException) {
                auth.signInWithCredential(firebaseCred).await(); Result.Switched
            }
        } catch (e: GetCredentialCancellationException) {
            // A real "user closed the sheet" has no useful message; a setup problem (wrong SHA-1,
            // wrong client ID) also arrives as a cancellation, with a code in the message.
            val msg = e.errorMessage?.toString().orEmpty()
            if (msg.isBlank() || msg.contains("cancel", ignoreCase = true) && !msg.contains("[")) Result.Canceled
            else Result.Failed("Google sign-in: $msg")
        } catch (e: GetCredentialException) {
            Result.Failed("Google sign-in: ${e.type}: ${e.errorMessage ?: e.message}")
        } catch (e: Exception) {
            Result.Failed(e.message ?: "Sign-in failed")
        }
    }

    /** Back to a fresh guest account on this phone. */
    suspend fun signOut() {
        val auth = FirebaseAuth.getInstance()
        auth.signOut()
        auth.signInAnonymously().await()
    }
}
