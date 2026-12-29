package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        activity.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context.")
        return
    }
    val clientId = try {
        activity.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found.")
        return
    }
    if (clientId.isBlank()) {
        onAuthError("Google Sign-In Web Client ID is empty in google-services.json.")
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val response = credentialManager.getCredential(activity, request)
            val cred = response.credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleId = GoogleIdTokenCredential.createFrom(cred.data)
                val token = googleId.idToken
                if (token.isBlank()) {
                    onAuthError("Google returned an empty sign-in token. Please try again.")
                    return@launch
                }
                Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                onAuthSuccess()
            } else {
                Log.w("Auth", "Unexpected credential type: ${cred.javaClass.name} / ${cred.type}")
                onAuthError("Unexpected credential type (${cred.type}). Please try another Google account.")
            }
        } catch (e: GetCredentialCancellationException) {
            val raw = e.errorMessage?.toString() ?: e.message.orEmpty()
            Log.w("Auth", "Google Sign-In cancelled or dismissed: $raw", e)
            val lower = raw.lowercase()
            val looksLikeConfigOrReauthFailure = lower.contains("28444") ||
                lower.contains("developer") ||
                lower.contains("reauth") ||
                lower.contains("16") ||
                lower.contains("10") ||
                lower.contains("signature") ||
                lower.contains("sha") ||
                lower.contains("client") ||
                lower.contains("not set up") ||
                lower.contains("invalid") ||
                lower.contains("failed") ||
                lower.contains("mismatch") ||
                lower.contains("error")
            if (looksLikeConfigOrReauthFailure) {
                onAuthError(buildHelpfulAuthError(raw))
            } else {
                onAuthCancelled()
            }
        } catch (e: NoCredentialException) {
            val raw = e.errorMessage?.toString() ?: e.message.orEmpty()
            Log.w("Auth", "No Google credential available: $raw", e)
            onAuthError("No Google account is ready on this device or Play Services rejected the app signature. ${raw.ifBlank { "" }}".trim())
        } catch (e: GoogleIdTokenParsingException) {
            Log.e("Auth", "Failed to parse Google ID token", e)
            onAuthError("Could not read Google Sign-In token. Update Google Play Services and try again.")
        } catch (e: GetCredentialException) {
            val raw = e.errorMessage?.toString() ?: e.message.orEmpty()
            Log.e("Auth", "Credential Manager error: ${e.type} - $raw", e)
            onAuthError(buildHelpfulAuthError(raw.ifBlank { e.type }))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val raw = e.localizedMessage ?: e.message.orEmpty()
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(buildHelpfulAuthError(raw.ifBlank { "Sign in failed. Please try again." }))
        }
    }
}

private fun buildHelpfulAuthError(raw: String): String {
    val lower = raw.lowercase()
    return when {
        lower.contains("28444") || lower.contains("developer") || lower.contains("not set up") || lower.contains("api exception: 10") ->
            "Google Sign-In blocked: this build's SHA-1 signing key is not registered in Firebase Console for com.aistudio.relaytalk.kqvznm. Add your debug.keystore SHA-1 in Firebase or rebuild with the original debug.keystore.\n($raw)"
        lower.contains("reauth") || lower.contains("[16]") ->
            "Google account verification failed ($raw). Usually this means a SHA-1 key mismatch, missing internet, or outdated Google Play Services."
        lower.contains("network") ->
            "Network error during Google Sign-In. Check your internet connection and try again."
        else ->
            "Google Sign-In error: $raw"
    }
}

fun signOutGoogle(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
