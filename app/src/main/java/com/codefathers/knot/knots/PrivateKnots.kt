package com.codefathers.knot.knots

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Private knots: a Wi-Fi password, an ID number, or anything the user marks private. They stay
 * in the encrypted database like every knot, and opening one asks for the fingerprint or screen
 * lock. Once unlocked, private knots stay open for two minutes, then lock again.
 */
object PrivateKnots {
    private const val OPEN_FOR_MS = 2 * 60_000L
    @Volatile private var unlockedAt = 0L

    /** Card types or reference kinds that are private without anyone having to say so. */
    private val PRIVATE_REFS = setOf("WifiPassword", "Ifsc", "BankAccount", "Pan", "Aadhaar")

    fun shouldBePrivate(k: Knot): Boolean = k.refList.any { it.first in PRIVATE_REFS }

    /** What to save: private when the user said so or the card holds a secret. */
    fun mark(k: Knot): Knot = if (k.sensitive || !shouldBePrivate(k)) k else k.copy(sensitive = true)

    fun isLocked(k: Knot, now: Long = System.currentTimeMillis()): Boolean =
        k.sensitive && now - unlockedAt > OPEN_FOR_MS

    fun anyLocked(list: List<Knot>, now: Long = System.currentTimeMillis()) = list.any { isLocked(it, now) }

    /** A screen lock or fingerprint is set up; without one there is nothing to unlock with, so nothing locks. */
    fun canLock(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    /** Ask for the fingerprint or screen lock; [done] gets true when unlocked. */
    fun unlock(context: Context, done: (Boolean) -> Unit) {
        // no screen lock at all: nothing to unlock with, so nothing is locked
        if (!canLock(context)) { unlockedAt = System.currentTimeMillis(); done(true); return }
        // a lock exists but there's no screen to ask on: stay locked, never open by default
        val activity = context.findActivity() ?: run { done(false); return }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlockedAt = System.currentTimeMillis(); done(true)
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = done(false)
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Open a private knot")
                .setSubtitle("It stays on this phone, encrypted")
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
                .build(),
        )
    }

    fun lockNow() { unlockedAt = 0L }

    private tailrec fun Context.findActivity(): FragmentActivity? = when (this) {
        is FragmentActivity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
