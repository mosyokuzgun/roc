package com.roc.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.roc.data.Prefs

/** Parmak izi / yüz / ekran kilidi (PIN, desen) ile uygulama kilidi. */
object AppLock {
    var locked by mutableStateOf(false)
    private var backgroundAt = 0L
    // Doğrulama penceresi (PIN ekranı) açılınca uygulama arka plana geçmiş gibi görünür; bunu yok say.
    private var authing = false
    private var unlockedAt = 0L

    const val AUTH = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    fun available(a: FragmentActivity) =
        BiometricManager.from(a).canAuthenticate(AUTH) == BiometricManager.BIOMETRIC_SUCCESS

    fun onStart(a: FragmentActivity) {
        if (!Prefs.lockEnabled(a) || !available(a)) { locked = false; return }
        if (authing || System.currentTimeMillis() - unlockedAt < 3000) return
        val away = System.currentTimeMillis() - backgroundAt
        if (backgroundAt == 0L || away >= Prefs.lockAfterSec(a) * 1000L) locked = true
    }

    fun onStop() { if (!authing) backgroundAt = System.currentTimeMillis() }

    fun authenticate(a: FragmentActivity, title: String = "Roc", onOk: () -> Unit = { locked = false }) {
        if (authing) return
        authing = true
        val prompt = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                authing = false; unlockedAt = System.currentTimeMillis(); onOk()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { authing = false }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(L("Kilidi açmak için kimliğini doğrula"))
                .setAllowedAuthenticators(AUTH)
                .build()
        )
    }
}

@Composable
fun LockScreen() {
    val a = LocalContext.current as FragmentActivity
    LaunchedEffect(Unit) { AppLock.authenticate(a) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Outlined.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text(L("Roc kilitli"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(24.dp))
            Button(onClick = { AppLock.authenticate(a) }) { Text(L("Kilidi aç")) }
        }
    }
}
