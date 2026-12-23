package io.github.thethreedays.singboxclient.ui

import android.os.Build
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

private const val AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL

/**
 * 应用锁是界面门闩，不是 Keystore 的 userAuthenticationRequired。
 * 隧道和后台刷新在没人盯着屏幕时也要解密配置，所以密钥不能绑一次生物识别。
 * 这里挡住的是打开应用，以及再次查看订阅和日志。
 */
@Composable
fun AppLock(
    enabled: Boolean,
    onDuress: (String) -> Boolean = { false },
    content: @Composable () -> Unit,
) {
    var unlocked by rememberSaveable(enabled) { mutableStateOf(!enabled) }
    if (!unlocked) {
        LockPanel(onUnlocked = { unlocked = true }, onDuress = onDuress)
    } else {
        content()
    }
}

@Composable
fun SecretGate(
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    var unlocked by rememberSaveable(enabled) { mutableStateOf(!enabled) }
    ProtectWindow(enabled)
    if (!unlocked) {
        LockPanel(onUnlocked = { unlocked = true }, title = phrase("再次确认后才能查看"))
    } else {
        content()
    }
}

private var secureHolds = 0

@Composable
fun ProtectWindow(secret: Boolean) {
    val activity = LocalContext.current as? FragmentActivity ?: return
    DisposableEffect(secret) {
        val window = activity.window
        if (secret) {
            // 分享页会再要一次 FLAG_SECURE。计数归零前不能清掉，否则设置里的防截屏会被分享页关掉。
            secureHolds += 1
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(false)
        }
        onDispose {
            if (!secret) return@onDispose
            secureHolds = (secureHolds - 1).coerceAtLeast(0)
            if (secureHolds == 0) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(true)
            }
        }
    }
}

@Composable
private fun LockPanel(onUnlocked: () -> Unit, title: String = "", onDuress: (String) -> Boolean = { false }) {
    val shownTitle = title.ifBlank { phrase("航道已锁定") }
    val activity = LocalContext.current as FragmentActivity
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(shownTitle, style = MaterialTheme.typography.headlineSmall)
        SupportText(phrase("使用生物识别或设备密码。不接受较弱的指纹等级。"))
        PrimaryButton(phrase("解锁")) { promptUnlock(activity, onUnlocked) }
        var duress by rememberSaveable { mutableStateOf(false) }
        var pin by rememberSaveable { mutableStateOf("") }
        if (duress) {
            InputField(
                pin,
                { pin = it.filter(Char::isDigit).take(12) },
                label = phrase("胁迫密码"),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            PrimaryButton(phrase("确认")) { if (!onDuress(pin)) pin = "" }
        } else {
            TextButton(onClick = { duress = true }) { Text(phrase("胁迫密码")) }
        }
    }
    LaunchedEffect(Unit) {
        promptUnlock(activity, onUnlocked)
    }
}

internal fun promptUnlock(activity: FragmentActivity, onUnlocked: () -> Unit) {
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onUnlocked()
            }
        },
    )
    // DEVICE_CREDENTIAL 不能再设取消按钮，系统会自己给一个。
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(UiText.display(resolveLang(tileLanguage(activity)), "航道"))
        .setSubtitle(UiText.display(resolveLang(tileLanguage(activity)), "确认是你本人"))
        .setAllowedAuthenticators(AUTHENTICATORS)
        .build()
    prompt.authenticate(info)
}
