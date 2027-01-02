package com.sdev.chatassistant.data

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.GoogleAuthProvider
import com.sdev.chatassistant.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import kotlin.coroutines.resume

/**
 * Optional Google sign-in. Everyone starts as an anonymous user; signing in links Google to
 * that same account, so the ID, credits and creations stay. If this Google account already
 * has an account here (e.g. from another phone), we switch to it instead.
 *
 * First tries Credential Manager (account picker). If that fails for any reason other than the
 * user closing it, falls back to the classic Google Sign-In screen, which handles account
 * re-authentication itself. If both fail, the message includes both errors and the app's
 * signing-certificate SHA-1, so a setup mismatch is visible at once.
 */
object Account {
    sealed class Result {
        object Linked : Result()
        object Switched : Result()
        object Canceled : Result()
        data class Failed(val message: String) : Result()
    }

    val email: String? get() = FirebaseAuth.getInstance().currentUser?.email?.takeIf { it.isNotBlank() }
    val isGuest: Boolean get() = FirebaseAuth.getInstance().currentUser?.isAnonymous != false

    private class Canceled : Exception()

    suspend fun signInWithGoogle(activity: Activity): Result {
        val idToken: String = try {
            kotlinx.coroutines.withTimeoutOrNull(30_000) { credentialManagerToken(activity) }
                ?: throw IllegalStateException("Credential Manager did not answer in 30 s")
        } catch (e: Canceled) {
            return Result.Canceled
        } catch (first: Exception) {
            val firstMsg = describe(first)
            try {
                legacyToken(activity)
            } catch (e: Canceled) {
                return Result.Canceled
            } catch (second: Exception) {
                return Result.Failed(
                    "Google sign-in failed.\n1) $firstMsg\n2) ${describe(second)}\nApp SHA-1: ${signingSha1(activity)}"
                )
            }
        }
        return try {
            attach(GoogleAuthProvider.getCredential(idToken, null))
        } catch (e: Exception) {
            Result.Failed(e.message ?: "Sign-in failed")
        }
    }

    private suspend fun credentialManagerToken(activity: Activity): String {
        val cm = CredentialManager.create(activity)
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
        } catch (e: GetCredentialCancellationException) {
            // A real "user closed the sheet" has no code; setup/reauth problems come with "[NN]".
            val msg = e.errorMessage?.toString().orEmpty()
            if (msg.isBlank() || (msg.contains("cancel", ignoreCase = true) && !msg.contains("["))) throw Canceled()
            throw e
        }
        if (cred !is CustomCredential || cred.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw IllegalStateException("Unexpected sign-in response")
        }
        return GoogleIdTokenCredential.createFrom(cred.data).idToken
    }

    @Suppress("DEPRECATION")
    private suspend fun legacyToken(activity: Activity): String {
        val ca = activity as? ComponentActivity ?: throw IllegalStateException("No activity for sign-in")
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .requestEmail()
            .build()
        val client = GoogleSignIn.getClient(activity, gso)
        kotlinx.coroutines.withTimeoutOrNull(5_000) { runCatching { client.signOut().await() } } // always show the chooser
        val data = suspendCancellableCoroutine { cont ->
            val key = "google-signin-" + System.nanoTime()
            var launcher: androidx.activity.result.ActivityResultLauncher<android.content.Intent>? = null
            launcher = ca.activityResultRegistry.register(key, ActivityResultContracts.StartActivityForResult()) { r ->
                launcher?.unregister()
                if (cont.isActive) cont.resume(r.data)
            }
            cont.invokeOnCancellation { launcher?.unregister() }
            launcher?.launch(client.signInIntent)
        }
        try {
            val account = GoogleSignIn.getSignedInAccountFromIntent(data).await()
            return account.idToken ?: throw IllegalStateException("No ID token")
        } catch (e: Exception) {
            val api = (e as? ApiException) ?: (e.cause as? ApiException)
            if (api?.statusCode == 12501) throw Canceled() // user closed the chooser
            throw e
        }
    }

    private suspend fun attach(firebaseCred: AuthCredential): Result {
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser
        return if (user == null) {
            auth.signInWithCredential(firebaseCred).await(); Result.Switched
        } else try {
            user.linkWithCredential(firebaseCred).await()
            user.reload().await()
            Result.Linked
        } catch (e: FirebaseAuthUserCollisionException) {
            auth.signInWithCredential(firebaseCred).await(); Result.Switched
        }
    }

    private fun describe(e: Exception): String {
        val api = (e as? ApiException) ?: (e.cause as? ApiException)
        return when {
            api != null -> "GoogleSignIn code ${api.statusCode}" + when (api.statusCode) {
                10 -> " (DEVELOPER_ERROR: package/SHA-1/client ID mismatch)"
                7 -> " (network error)"
                12500 -> " (sign-in failed)"
                else -> ""
            }
            e is GetCredentialException -> "${e.javaClass.simpleName}: ${e.errorMessage ?: e.message}"
            else -> e.message ?: e.javaClass.simpleName
        }
    }

    @Suppress("DEPRECATION")
    private fun signingSha1(activity: Activity): String = try {
        val pm = activity.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(activity.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null) null
            else if (info.hasMultipleSigners()) info.apkContentsSigners
            else info.signingCertificateHistory
        } else {
            pm.getPackageInfo(activity.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        if (sigs.isNullOrEmpty()) return "?"
        sigs.joinToString(" / ") { sig ->
            MessageDigest.getInstance("SHA-1").digest(sig.toByteArray()).joinToString(":") { "%02X".format(it) }
        }
    } catch (e: Exception) { "?" }

    /** Back to a fresh guest account on this phone. */
    suspend fun signOut() {
        val auth = FirebaseAuth.getInstance()
        auth.signOut()
        auth.signInAnonymously().await()
    }
}
