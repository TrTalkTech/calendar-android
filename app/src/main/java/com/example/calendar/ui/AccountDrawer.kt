package com.example.calendar.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.calendar.R
import com.example.calendar.data.AccountSlotsState
import com.example.calendar.ui.theme.MacColors
import kotlin.math.abs

/**
 * Открывает боковую панель свайпом справа-налево в любую сторону от любой точки экрана.
 * Ловим события в Initial-фазе (родитель видит их раньше детей) и поглощаем
 * только драг вправо — пейджер месяцев/недель (свайп влево) продолжает работать.
 */
@Composable
fun Modifier.leftEdgeSwipeDrawerGesture(
    enabled: Boolean = true,
    onOpen: () -> Unit,
): Modifier {
    val density = LocalDensity.current
    val thresholdPx = with(density) { 56.dp.toPx() }
    return pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            var totalX = 0f
            var totalY = 0f
            var horizontal: Boolean? = null
            var consumed = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val dx = change.position.x - change.previousPosition.x
                val totalDx = change.position.x - down.position.x
                val totalDy = change.position.y - down.position.y
                totalX = totalDx
                totalY = totalDy
                if (horizontal == null &&
                    (abs(totalDx) > viewConfiguration.touchSlop || abs(totalDy) > viewConfiguration.touchSlop)
                ) {
                    // вправо открывает панель, влево и вертикаль оставляем детям
                    horizontal = totalDx > 0 && abs(totalDx) > abs(totalDy)
                }
                if (horizontal == true) {
                    if (dx != 0f) change.consume()
                    consumed = true
                    if (totalX >= thresholdPx) {
                        onOpen()
                        return@awaitEachGesture
                    }
                }
                if (consumed && totalX < 0) {
                    // палец уведён назад влево — жест отменён, отдаём события детям
                    return@awaitEachGesture
                }
            }
        }
    }
}

/** Настроенные/зарезервированные слоты (без пустого «добавить»). */
internal fun slotsWithIndex(state: AccountSlotsState): List<Pair<Int, com.example.calendar.data.AccountSlot>> =
    state.slots.withIndex()
        .filter { it.value.isConfigured || it.value.isReserved }
        .map { it.index to it.value }

/** Содержимое боковой панели: Профили и Настройки. */
@Composable
fun AccountDrawerOverlay(
    onOpenProfiles: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, animationSpec = tween(durationMillis = 220))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f * progress.value))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onDismiss() },
    ) {
        Surface(
            shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
            color = MacColors.windowBackground,
            shadowElevation = 16.dp,
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.78f)
                .graphicsLayer { translationX = -(1f - progress.value) * size.width }
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {},
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MacColors.secondaryLabel,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                DrawerMenuRow(
                    icon = Icons.Outlined.Person,
                    label = stringResource(R.string.profiles_title),
                    onClick = {
                        onOpenProfiles()
                        onDismiss()
                    },
                )
                DrawerMenuRow(
                    icon = Icons.Outlined.Settings,
                    label = stringResource(R.string.app_settings_title),
                    onClick = {
                        onOpenSettings()
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
private fun DrawerMenuRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MacColors.accentBlue,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MacColors.primaryLabel,
            modifier = Modifier.padding(start = 14.dp),
        )
    }
}
