package com.google.notes.presentation.vault

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import com.google.notes.data.vault.VaultBundle
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.notes.data.vault.VaultInvalidPinException
import com.google.notes.data.vault.VaultManager
import com.google.notes.domain.repository.NodesRepository
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class PinStep {
    LOADING,
    CREATE,
    CONFIRM,
    UNLOCK
}

private const val MIN_PIN = 4
private const val MAX_PIN = 8

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultPinSheet(
    onDismiss: () -> Unit,
    onUnlocked: (VaultBundle) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val manager = remember(context) { VaultManager(context.applicationContext) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val shake = remember { Animatable(0f) }

    var step by remember { mutableStateOf(PinStep.LOADING) }
    var pin by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var errorTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                onDismiss()
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(manager) {
        val configured = withContext(Dispatchers.IO) { manager.isConfigured() }
        step = if (configured) PinStep.UNLOCK else PinStep.CREATE
    }

    LaunchedEffect(errorTick) {
        if (errorTick == 0) return@LaunchedEffect

        shake.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = 380
                0f at 0
                -18f at 60
                16f at 120
                -12f at 180
                8f at 240
                0f at 380
            }
        )
    }

    fun fail(message: String) {
        error = message
        pin = ""
        errorTick++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun submit() {
        if (busy || step == PinStep.LOADING) return

        if (pin.length < MIN_PIN) {
            fail("Минимум $MIN_PIN цифры")
            return
        }

        when (step) {
            PinStep.CREATE -> {
                firstPin = pin
                pin = ""
                error = null
                step = PinStep.CONFIRM
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }

            PinStep.CONFIRM -> {
                if (pin != firstPin) {
                    firstPin = ""
                    step = PinStep.CREATE
                    fail("PIN-коды не совпадают")
                    return
                }

                busy = true
                error = null

                scope.launch {
                    try {
                        val repository = withContext(Dispatchers.IO) { manager.setup(pin) }
                        onUnlocked(repository)
                    } catch (e: Exception) {
                        busy = false
                        firstPin = ""
                        step = PinStep.CREATE
                        fail("Не удалось создать хранилище")
                    }
                }
            }

            PinStep.UNLOCK -> {
                busy = true
                error = null

                scope.launch {
                    try {
                        val repository = withContext(Dispatchers.IO) { manager.unlock(pin) }
                        onUnlocked(repository)
                    } catch (e: VaultInvalidPinException) {
                        busy = false
                        fail("Неверный PIN")
                    } catch (e: Exception) {
                        busy = false
                        fail("Не удалось открыть хранилище")
                    }
                }
            }

            PinStep.LOADING -> Unit
        }
    }

    fun onDigit(digit: String) {
        if (busy || step == PinStep.LOADING) return
        if (pin.length >= MAX_PIN) return

        pin += digit
        error = null
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun onBackspace() {
        if (busy || pin.isEmpty()) return

        pin = pin.dropLast(1)
        error = null
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun onClearAll() {
        if (busy || pin.isEmpty()) return

        pin = ""
        error = null
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = scheme.surface,
        scrimColor = scheme.scrim.copy(alpha = 0.45f),
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(scheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    tint = scheme.onPrimaryContainer
                )
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = when (step) {
                    PinStep.LOADING -> "Секретное хранилище"
                    PinStep.CREATE -> "Создайте PIN"
                    PinStep.CONFIRM -> "Повторите PIN"
                    PinStep.UNLOCK -> "Введите PIN"
                },
                style = MaterialTheme.typography.titleLarge
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = when (step) {
                    PinStep.LOADING -> "Проверяем хранилище…"
                    PinStep.CREATE -> "$MIN_PIN–$MAX_PIN цифр. PIN шифрует данные и нигде не сохраняется."
                    PinStep.CONFIRM -> "Введите тот же PIN ещё раз"
                    PinStep.UNLOCK -> "Данные зашифрованы вашим PIN"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(20.dp))

            PinDots(
                length = pin.length,
                modifier = Modifier.offset { IntOffset(shake.value.roundToInt(), 0) }
            )

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier.height(20.dp),
                contentAlignment = Alignment.Center
            ) {
                if (error != null) {
                    Text(
                        text = error ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Keypad(
                enabled = !busy && step != PinStep.LOADING,
                busy = busy,
                canSubmit = pin.length >= MIN_PIN,
                onDigit = ::onDigit,
                onBackspace = ::onBackspace,
                onClearAll = ::onClearAll,
                onSubmit = ::submit
            )

            Spacer(Modifier.height(6.dp))

            TextButton(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Отмена")
            }
        }
    }
}

@Composable
private fun PinDots(
    length: Int,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val slots = length.coerceIn(MIN_PIN, MAX_PIN)

    Row(
        modifier = modifier.semantics {
            contentDescription = "Введено $length цифр"
        },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(slots) { index ->
            val filled = index < length

            val color by animateColorAsState(
                targetValue = if (filled) scheme.primary else scheme.outlineVariant,
                animationSpec = tween(160),
                label = "pinDotColor"
            )
            val scale by animateFloatAsState(
                targetValue = if (filled) 1f else 0.6f,
                animationSpec = spring(dampingRatio = 0.55f, stiffness = 520f),
                label = "pinDotScale"
            )

            Box(
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Keypad(
    enabled: Boolean,
    busy: Boolean,
    canSubmit: Boolean,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearAll: () -> Unit,
    onSubmit: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9")
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                row.forEach { digit ->
                    DigitKey(
                        digit = digit,
                        enabled = enabled,
                        onClick = { onDigit(digit) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(62.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(scheme.surfaceVariant)
                    .combinedClickable(
                        enabled = enabled,
                        onClick = onBackspace,
                        onLongClick = onClearAll
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Backspace,
                    contentDescription = "Стереть символ, удержание — очистить всё",
                    tint = scheme.onSurfaceVariant
                )
            }

            DigitKey(
                digit = "0",
                enabled = enabled,
                onClick = { onDigit("0") },
                modifier = Modifier.weight(1f)
            )

            Surface(
                onClick = onSubmit,
                enabled = enabled && canSubmit,
                modifier = Modifier
                    .weight(1f)
                    .height(62.dp),
                shape = RoundedCornerShape(22.dp),
                color = if (enabled && canSubmit) scheme.primary else scheme.surfaceVariant,
                contentColor = if (enabled && canSubmit) scheme.onPrimary else scheme.onSurfaceVariant
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = scheme.onSurfaceVariant
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Подтвердить"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DigitKey(
    digit: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(62.dp),
        shape = RoundedCornerShape(22.dp),
        color = scheme.surfaceVariant,
        contentColor = scheme.onSurface
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit,
                style = MaterialTheme.typography.headlineSmall
            )
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this

    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }

    return null
}