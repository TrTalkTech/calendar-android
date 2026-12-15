@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.calendar.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.calendar.R
import com.example.calendar.data.AccountSlots
import com.example.calendar.data.AccountSlotsState
import com.example.calendar.data.CalendarAccountGroup
import com.example.calendar.data.CalendarAccountKind
import com.example.calendar.data.WritableCalendar
import com.example.calendar.data.eventCalendars
import com.example.calendar.data.taskCalendars
import com.example.calendar.ui.theme.MacColors

@Composable
fun ProfilesSheet(
    hasReadPermission: Boolean,
    onRequestReadPermission: () -> Unit,
    calendars: List<WritableCalendar>,
    calendarsLoading: Boolean,
    calendarsLoadFailed: Boolean,
    onRetryCalendarsLoad: () -> Unit,
    slots: AccountSlotsState,
    onSlotsChange: (AccountSlotsState) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val density = LocalDensity.current
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val maxSheetHeight = with(density) { (windowHeightPx * 0.92f).toDp() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MacColors.contentBackground,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        ProfilesPage(
            hasReadPermission = hasReadPermission,
            onRequestReadPermission = onRequestReadPermission,
            calendars = calendars,
            calendarsLoading = calendarsLoading,
            calendarsLoadFailed = calendarsLoadFailed,
            onRetryCalendarsLoad = onRetryCalendarsLoad,
            slots = slots,
            onSlotsChange = onSlotsChange,
            onDismiss = onDismiss,
            modifier = Modifier.heightIn(max = maxSheetHeight),
        )
    }
}

@Composable
fun ProfilesPage(
    hasReadPermission: Boolean,
    onRequestReadPermission: () -> Unit,
    calendars: List<WritableCalendar>,
    calendarsLoading: Boolean,
    calendarsLoadFailed: Boolean,
    onRetryCalendarsLoad: () -> Unit,
    slots: AccountSlotsState,
    onSlotsChange: (AccountSlotsState) -> Unit,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var editingSlot by remember { mutableStateOf<Int?>(null) }
    val byId = remember(calendars) { calendars.associateBy { it.id } }
    val visible = remember(slots) { slotsWithIndex(slots) }
    val freeIndex = remember(slots) { AccountSlots.firstFreeSlotIndex(slots) }

    fun openSyncSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SYNC_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 88.dp),
        ) {
            Text(
                text = stringResource(R.string.profiles_title),
                style = MaterialTheme.typography.displayLarge,
                color = MacColors.primaryLabel,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Text(
                text = stringResource(R.string.profiles_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MacColors.secondaryLabel,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            )

            when {
                !hasReadPermission -> {
                    Text(
                        text = stringResource(R.string.calendars_permission_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MacColors.secondaryLabel,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                    Button(
                        onClick = onRequestReadPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.calendars_grant_read))
                    }
                }

                calendarsLoading && calendars.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = MacColors.accentBlue)
                    }
                }

                calendarsLoadFailed && calendars.isEmpty() -> {
                    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                        Text(
                            text = stringResource(R.string.calendars_load_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MacColors.secondaryLabel,
                        )
                        Button(
                            onClick = onRetryCalendarsLoad,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        ) {
                            Text(stringResource(R.string.calendars_retry_load))
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MacColors.windowBackground)
                            .padding(vertical = 4.dp),
                    ) {
                        if (visible.isEmpty()) {
                            Text(
                                text = stringResource(R.string.profiles_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MacColors.secondaryLabel,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            )
                        }
                        visible.forEach { (index, slot) ->
                            val eventCal = slot.defaultEventCalendarId?.let { byId[it] }
                                ?: slot.eventCalendarIds.firstOrNull()?.let { byId[it] }
                            val taskCal = slot.taskCalendarId?.let { byId[it] }
                            val title = eventCal?.accountName?.takeIf { it.isNotBlank() }
                                ?: slot.accountName?.takeIf { it.isNotBlank() }
                                ?: eventCal?.displayName?.ifBlank { null }
                                ?: stringResource(R.string.calendars_slot_empty)
                            val subtitle = buildList {
                                eventCal?.let {
                                    add(
                                        stringResource(
                                            R.string.profiles_calendar_line,
                                            it.displayName,
                                        ),
                                    )
                                }
                                taskCal?.let {
                                    add(
                                        stringResource(
                                            R.string.profiles_tasks_line,
                                            it.displayName,
                                        ),
                                    )
                                }
                            }.joinToString(" · ").ifBlank { null }
                            ProfileListRow(
                                title = title,
                                subtitle = subtitle,
                                color = eventCal?.color?.let { Color(it) },
                                selected = slots.activeIndex == index && slot.isConfigured,
                                onActivate = {
                                    if (slot.isConfigured) {
                                        onSlotsChange(AccountSlots.setActive(slots, index))
                                    }
                                },
                                onEdit = { editingSlot = index },
                            )
                            if (index != visible.lastOrNull()?.first) {
                                HorizontalDivider(
                                    color = MacColors.separator,
                                    modifier = Modifier.padding(start = 64.dp),
                                )
                            }
                        }
                    }
                }
            }

            TextButton(
                onClick = ::openSyncSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.calendars_open_sync_settings),
                    color = MacColors.accentBlue,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.calendars_close),
                        color = MacColors.accentBlue,
                    )
                }
            }
        }

        if (hasReadPermission && freeIndex != null) {
            FloatingActionButton(
                onClick = { editingSlot = freeIndex },
                containerColor = MacColors.accentBlue,
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 20.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.profiles_add),
                )
            }
        }
    }

    val editIndex = editingSlot
    if (editIndex != null) {
        ProfileEditorDialog(
            slotIndex = editIndex,
            slots = slots,
            calendars = calendars,
            onSlotsChange = onSlotsChange,
            onDismiss = { editingSlot = null },
        )
    }
}

@Composable
private fun ProfileListRow(
    title: String,
    subtitle: String?,
    color: Color?,
    selected: Boolean,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (selected) MacColors.accentBlue else Color.Transparent)
                .border(
                    1.5.dp,
                    if (selected) MacColors.accentBlue else MacColors.separator,
                    CircleShape,
                )
                .clickable(onClick = onActivate),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(color ?: MacColors.accentBlue),
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MacColors.primaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MacColors.secondaryLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ProfileEditorDialog(
    slotIndex: Int,
    slots: AccountSlotsState,
    calendars: List<WritableCalendar>,
    onSlotsChange: (AccountSlotsState) -> Unit,
    onDismiss: () -> Unit,
) {
    val slot = slots.slot(slotIndex)
    val byId = calendars.associateBy { it.id }
    val eventGroups = remember(calendars) {
        AccountSlots.groupedByAccount(calendars)
            .filter { it.calendars.eventCalendars().isNotEmpty() }
    }
    val taskGroups = remember(calendars) {
        AccountSlots.groupedByAccount(calendars)
            .filter { it.calendars.taskCalendars().isNotEmpty() }
    }
    val claimedEvents = AccountSlots.claimedEventMailboxKeys(slots, calendars, exceptSlot = slotIndex)
    val claimedTasks = AccountSlots.claimedTaskMailboxKeys(slots, calendars, exceptSlot = slotIndex)
    val selectedEventKey = slot.accountKey
        ?: slot.eventCalendarIds.firstOrNull()?.let { id ->
            byId[id]?.let { AccountSlots.accountKeyOf(it.accountType, it.accountName) }
        }
    val selectedTaskKey = slot.taskCalendarId?.let { id ->
        byId[id]?.let { AccountSlots.accountKeyOf(it.accountType, it.accountName) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MacColors.contentBackground,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
            ) {
                Text(
                    text = stringResource(R.string.profiles_editor_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MacColors.primaryLabel,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(R.string.profiles_calendar_mailbox),
                        style = MaterialTheme.typography.bodySmall,
                        color = MacColors.secondaryLabel,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                    eventGroups.forEach { group ->
                        val key = AccountSlots.groupKey(group)
                        val taken = key in claimedEvents && key != selectedEventKey
                        MailboxPickRow(
                            group = group,
                            selected = key == selectedEventKey,
                            enabled = !taken,
                            takenHint = taken,
                            onClick = {
                                if (taken) return@MailboxPickRow
                                val next = if (key == selectedEventKey) {
                                    AccountSlots.clearEventMailbox(slots, slotIndex)
                                } else {
                                    AccountSlots.assignEventMailbox(slots, slotIndex, group)
                                }
                                onSlotsChange(next)
                            },
                        )
                    }
                    if (eventGroups.isEmpty()) {
                        Text(
                            text = stringResource(R.string.calendars_none_available),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MacColors.secondaryLabel,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }

                    HorizontalDivider(
                        color = MacColors.separator,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Text(
                        text = stringResource(R.string.profiles_tasks_mailbox),
                        style = MaterialTheme.typography.bodySmall,
                        color = MacColors.secondaryLabel,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                    taskGroups.forEach { group ->
                        val key = AccountSlots.groupKey(group)
                        val taken = key in claimedTasks && key != selectedTaskKey
                        MailboxPickRow(
                            group = group,
                            selected = key == selectedTaskKey,
                            enabled = !taken,
                            takenHint = taken,
                            onClick = {
                                if (taken) return@MailboxPickRow
                                val next = if (key == selectedTaskKey) {
                                    AccountSlots.setTaskCalendar(slots, slotIndex, null)
                                } else {
                                    AccountSlots.assignTaskMailbox(slots, slotIndex, group)
                                }
                                onSlotsChange(next)
                            },
                        )
                    }
                    if (taskGroups.isEmpty()) {
                        Text(
                            text = stringResource(R.string.calendars_no_tasks),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MacColors.secondaryLabel,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            onSlotsChange(AccountSlots.clearProfileSlot(slots, slotIndex))
                            onDismiss()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.profiles_delete),
                            tint = MacColors.todayRed,
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = stringResource(R.string.dialog_done),
                            color = MacColors.accentBlue,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MailboxPickRow(
    group: CalendarAccountGroup,
    selected: Boolean,
    enabled: Boolean,
    takenHint: Boolean,
    onClick: () -> Unit,
) {
    val label = group.accountName.ifBlank {
        stringResource(R.string.calendars_provider_other)
    }
    val kindLabel = when (group.kind) {
        CalendarAccountKind.Exchange -> stringResource(R.string.calendars_provider_exchange)
        CalendarAccountKind.Google -> stringResource(R.string.calendars_provider_google)
        CalendarAccountKind.CalDav -> stringResource(R.string.calendars_provider_caldav)
        CalendarAccountKind.Local -> stringResource(R.string.calendars_provider_local)
        CalendarAccountKind.Other -> stringResource(R.string.calendars_provider_other)
    }
    val tint = when {
        !enabled -> MacColors.secondaryLabel.copy(alpha = 0.45f)
        selected -> MacColors.primaryLabel
        else -> MacColors.primaryLabel
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .border(
                    1.5.dp,
                    if (selected) MacColors.accentBlue else MacColors.separator,
                    CircleShape,
                )
                .background(
                    if (selected) MacColors.accentBlue else Color.Transparent,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (takenHint) {
                    stringResource(R.string.profiles_mailbox_taken, kindLabel)
                } else {
                    kindLabel
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) MacColors.secondaryLabel else MacColors.secondaryLabel.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
