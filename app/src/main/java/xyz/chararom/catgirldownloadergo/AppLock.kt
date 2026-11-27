// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.chararom.catgirldownloadergo

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object LockPolicy {
    val timeouts = listOf(0L, 30_000L, 300_000L)
    fun shouldLock(enabled: Boolean, unlocked: Boolean, backgroundAt: Long?, now: Long, timeout: Long): Boolean =
        enabled && (!unlocked || backgroundAt != null && (now < backgroundAt || now - backgroundAt >= timeout))
}

open class LockingActivity : FragmentActivity() {
    var lockEnabled by mutableStateOf(false)
        private set
    var unlocked by mutableStateOf(false)
        private set
    var lockTimeout by mutableStateOf(30_000L)
        private set
    var lockAvailable by mutableStateOf(false)
        private set
    var lockMessage by mutableStateOf("")
        private set
    private var backgroundAt: Long? = null
    private var authenticating = false
    private var enableAfterAuth = false
    private lateinit var prompt: BiometricPrompt
    private val lockPrefs by lazy { getSharedPreferences("app_lock", MODE_PRIVATE) }
    private val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        authenticating = false
        if (result.resultCode == RESULT_OK) authenticated() else lockMessage = "Authentication cancelled."
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockEnabled = lockPrefs.getBoolean("enabled", false)
        lockTimeout = lockPrefs.getLong("timeout", 30_000L).takeIf { it in LockPolicy.timeouts } ?: 30_000L
        secureWindow()
        prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                authenticating = false
                authenticated()
            }
            override fun onAuthenticationError(code: Int, message: CharSequence) {
                authenticating = false
                if (Build.VERSION.SDK_INT == 29 && code == BiometricPrompt.ERROR_NEGATIVE_BUTTON) confirmCredential()
                else lockMessage = message.toString()
            }
        })
        checkAvailability()
    }
    private fun secureWindow() {
        if (lockEnabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    private fun checkAvailability() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        lockAvailable = keyguard.isDeviceSecure && (Build.VERSION.SDK_INT == 29 || BiometricManager.from(this).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS)
    }
    private fun authenticated() {
        if (enableAfterAuth) {
            if (!lockPrefs.edit().putBoolean("enabled", true).commit()) {
                lockMessage = "Could not save app lock setting."
                enableAfterAuth = false
                return
            }
            lockEnabled = true
            secureWindow()
        }
        enableAfterAuth = false
        unlocked = true
        backgroundAt = null
        lockMessage = ""
    }
    fun changeLockEnabled(enabled: Boolean) {
        if (enabled) {
            enableAfterAuth = true
            authenticate()
        } else {
            if (!lockPrefs.edit().putBoolean("enabled", false).commit()) { lockMessage = "Could not save app lock setting."; return }
            lockEnabled = false
            secureWindow()
        }
    }
    fun changeLockTimeout(timeout: Long) {
        require(timeout in LockPolicy.timeouts)
        if (lockPrefs.edit().putLong("timeout", timeout).commit()) lockTimeout = timeout
        else lockMessage = "Could not save lock timeout."
    }
    @Suppress("DEPRECATION")
    private fun confirmCredential() {
        val intent = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Unlock Catgirl Downloader", "Confirm your screen lock")
        if (intent == null) { lockMessage = "Set a device PIN, pattern or password first."; return }
        authenticating = true
        try { credential.launch(intent) } catch (_: Exception) { authenticating = false; lockMessage = "Screen lock authentication is unavailable." }
    }
    fun authenticate() {
        if (authenticating) return
        checkAvailability()
        if (!lockAvailable) { lockMessage = "Set a device PIN, pattern or password in Android Settings first."; return }
        lockMessage = ""
        if (Build.VERSION.SDK_INT == 29 && BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) != BiometricManager.BIOMETRIC_SUCCESS) {
            confirmCredential(); return
        }
        val info = BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Catgirl Downloader")
        if (Build.VERSION.SDK_INT >= 30) info.setAllowedAuthenticators(authenticators)
        else info.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).setNegativeButtonText("Use screen lock")
        authenticating = true
        try { prompt.authenticate(info.build()) } catch (_: Exception) { authenticating = false; lockMessage = "Authentication is unavailable. Try again." }
    }
    override fun onStart() {
        super.onStart()
        if (LockPolicy.shouldLock(lockEnabled, unlocked, backgroundAt, SystemClock.elapsedRealtime(), lockTimeout)) unlocked = false
        backgroundAt = null
        checkAvailability()
    }
    override fun onStop() {
        if (lockEnabled && !authenticating) {
            backgroundAt = SystemClock.elapsedRealtime()
            if (lockTimeout == 0L) unlocked = false
        }
        super.onStop()
    }
}
