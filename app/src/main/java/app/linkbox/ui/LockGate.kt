package app.linkbox.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed

/** Asks the phone whether its owner is here. The app gets a yes or no, never the fingerprint or face. */
interface OwnerCheck {
    /** False when the phone has no PIN, pattern, fingerprint or face set up. */
    fun available(context: Context): Boolean
    fun ask(activity: Activity, title: String, onResult: (Boolean) -> Unit)
}

object OwnerChecks {
    /** Replaced in tests. */
    var current: OwnerCheck = PhoneOwnerCheck
}

private object PhoneOwnerCheck : OwnerCheck {
    override fun available(context: Context) = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    override fun ask(activity: Activity, title: String, onResult: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT >= 30) {
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false)
            }
            BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                .build()
                .authenticate(CancellationSignal(), activity.mainExecutor, callback)
        } else {
            @Suppress("DEPRECATION")
            val intent = activity.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, null)
            if (intent == null || activity !is HomeActivity) onResult(false) else activity.confirmCredential(intent, onResult)
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** `auth("제목") { only runs after a successful check }` */
@Composable
fun rememberAuth(): (String, () -> Unit) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { title, onOk ->
            val activity = context.activity()
            when {
                activity == null -> Unit
                !OwnerChecks.current.available(context) ->
                    toast(context, "먼저 휴대폰 설정에서 화면 잠금(지문·얼굴·PIN)을 켜 주세요")
                else -> runCatching { OwnerChecks.current.ask(activity, title) { ok -> if (ok) onOk() } }
                    .onFailure { toast(context, "잠금 확인 창을 열지 못했어요") }
            }
        }
    }
}

/** Shown instead of the content of a locked collection. Asks once by itself, then on the button. */
@Composable
fun LockGate(title: String, onUnlocked: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val auth = rememberAuth()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var secure by remember { mutableStateOf(OwnerChecks.current.available(context)) }
    LaunchedEffect(Unit) {
        lifecycle.withResumed { }
        if (secure) auth("잠금 모음 열기", onUnlocked)
    }
    Box(Modifier.fillMaxSize().background(cs.background).statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.padding(16.dp)) { RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "뒤로", onBack) }
        Column(
            Modifier.align(Alignment.Center).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(52.dp), tint = cs.primary)
            Spacer(Modifier.height(16.dp))
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                if (secure) "지문·얼굴이나 화면 잠금으로 열 수 있어요"
                else "휴대폰에 화면 잠금이 없어서 열 수 없어요.\n설정에서 지문·얼굴·PIN 중 하나를 켜 주세요.",
                fontSize = 14.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = {
                secure = OwnerChecks.current.available(context)
                if (secure) auth("잠금 모음 열기", onUnlocked)
                else runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
            }) { Text(if (secure) "잠금 풀기" else "설정 열기", fontWeight = FontWeight.Bold) }
        }
    }
}
