package com.example.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calendar.AppLocale
import com.example.calendar.R
import com.example.calendar.RussianDateFormat
import com.example.calendar.data.AssistantReports
import com.example.calendar.data.AssistantSeriesScope
import com.example.calendar.data.AssistantTaskFilter
import com.example.calendar.data.CalendarEvent
import com.example.calendar.data.CalendarTask
import com.example.calendar.data.EventFormDraft
import com.example.calendar.data.EventRsvpAnswer
import com.example.calendar.data.TimesheetReport
import com.example.calendar.data.WeekSummaryDay
import com.example.calendar.data.WeekSummaryEvent
import com.example.calendar.data.WeekSummaryReport
import java.time.format.TextStyle
import java.util.Locale
import com.example.calendar.ui.theme.MacColors
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class AssistantMutateAction { Reschedule, Cancel }

sealed class AssistantChatItem {
    data class User(val id: Long, val text: String) : AssistantChatItem()
    data class Text(
        val id: Long,
        val text: String,
        val followUps: List<String> = emptyList(),
    ) : AssistantChatItem()
    data class EventConfirm(
        val id: Long,
        val draft: EventFormDraft,
        val confirmed: Boolean = false,
        val conflictTitles: List<String> = emptyList(),
    ) : AssistantChatItem()
    data class WeekSummary(val id: Long, val report: WeekSummaryReport) : AssistantChatItem()
    data class Timesheet(val id: Long, val report: TimesheetReport) : AssistantChatItem()
    data class SearchResults(val id: Long, val query: String, val events: List<CalendarEvent>) : AssistantChatItem()
    data class TaskResults(
        val id: Long,
        val tasks: List<CalendarTask>,
        val today: LocalDate,
        val filter: AssistantTaskFilter = AssistantTaskFilter.All,
    ) : AssistantChatItem()
    data class TaskPick(
        val id: Long,
        val candidates: List<CalendarTask>,
    ) : AssistantChatItem()
    data class FreeBusy(
        val id: Long,
        val report: com.example.calendar.data.FreeBusyReport,
        val summary: String,
    ) : AssistantChatItem()
    data class MutateConfirm(
        val id: Long,
        val action: AssistantMutateAction,
        val event: CalendarEvent,
        val newStart: LocalDateTime? = null,
        val newEnd: LocalDateTime? = null,
        val confirmed: Boolean = false,
        val seriesScope: AssistantSeriesScope? = null,
    ) : AssistantChatItem()
    data class EventPick(
        val id: Long,
        val action: AssistantMutateAction,
        val candidates: List<CalendarEvent>,
        val newStart: LocalDateTime? = null,
        val newEnd: LocalDateTime? = null,
        val relativeMinutes: Long? = null,
        val newDay: LocalDate? = null,
        val seriesScope: AssistantSeriesScope? = null,
    ) : AssistantChatItem()
    data class SeriesScopePick(
        val id: Long,
        val action: AssistantMutateAction,
        val event: CalendarEvent,
        val newStart: LocalDateTime? = null,
        val relativeMinutes: Long? = null,
        val newDay: LocalDate? = null,
    ) : AssistantChatItem()
    data class RsvpConfirm(
        val id: Long,
        val event: CalendarEvent,
        val answer: EventRsvpAnswer,
        val confirmed: Boolean = false,
    ) : AssistantChatItem()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(
    messages: List<AssistantChatItem>,
    busy: Boolean,
    onSend: (String) -> Unit,
    onConfirmEvent: (AssistantChatItem.EventConfirm) -> Unit,
    onConfirmMutate: (AssistantChatItem.MutateConfirm) -> Unit,
    onPickEvent: (AssistantChatItem.EventPick, CalendarEvent) -> Unit,
    onPickTask: (AssistantChatItem.TaskPick, CalendarTask) -> Unit,
    onPickSeriesScope: (AssistantChatItem.SeriesScopePick, AssistantSeriesScope) -> Unit,
    onConfirmRsvp: (AssistantChatItem.RsvpConfirm) -> Unit,
    onOpenEvent: (CalendarEvent) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val chips = listOf(
        stringResource(R.string.assistant_chip_week),
        stringResource(R.string.assistant_chip_lunch),
        stringResource(R.string.assistant_chip_timesheet),
        stringResource(R.string.assistant_chip_tasks),
    )

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.assistant_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MacColors.primaryLabel,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 4.dp, end = 4.dp),
        )
        Text(
            text = stringResource(R.string.assistant_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MacColors.secondaryLabel,
            modifier = Modifier.padding(bottom = 8.dp, start = 4.dp, end = 4.dp),
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.assistant_empty_hint),
                        color = MacColors.secondaryLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                    )
                }
            }
            items(messages, key = { it.idKey() }) { item ->
                when (item) {
                    is AssistantChatItem.User -> Bubble(user = true, text = item.text)
                    is AssistantChatItem.Text -> {
                        Bubble(user = false, text = item.text)
                        if (item.followUps.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                item.followUps.forEach { chip ->
                                    Text(
                                        text = chip,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(MacColors.contentBackground)
                                            .clickable(enabled = !busy) { onSend(chip) }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MacColors.primaryLabel,
                                    )
                                }
                            }
                        }
                    }
                    is AssistantChatItem.EventConfirm -> EventConfirmCard(
                        draft = item.draft,
                        confirmed = item.confirmed,
                        conflictTitles = item.conflictTitles,
                        onConfirm = { onConfirmEvent(item) },
                    )
                    is AssistantChatItem.WeekSummary -> WeekSummaryCard(
                        report = item.report,
                        onOpenDay = onOpenDay,
                        onOpenEvent = onOpenEvent,
                    )
                    is AssistantChatItem.Timesheet -> TimesheetCard(report = item.report)
                    is AssistantChatItem.SearchResults -> SearchResultsCard(
                        query = item.query,
                        events = item.events,
                        onOpenEvent = onOpenEvent,
                    )
                    is AssistantChatItem.TaskResults -> TaskResultsCard(
                        tasks = item.tasks,
                        today = item.today,
                        filter = item.filter,
                    )
                    is AssistantChatItem.TaskPick -> TaskPickCard(
                        item = item,
                        onPick = { task -> onPickTask(item, task) },
                    )
                    is AssistantChatItem.FreeBusy -> FreeBusyCard(
                        summary = item.summary,
                        report = item.report,
                        onOpenDay = onOpenDay,
                    )
                    is AssistantChatItem.MutateConfirm -> MutateConfirmCard(
                        item = item,
                        onConfirm = { onConfirmMutate(item) },
                    )
                    is AssistantChatItem.EventPick -> EventPickCard(
                        item = item,
                        onPick = { event -> onPickEvent(item, event) },
                    )
                    is AssistantChatItem.SeriesScopePick -> SeriesScopePickCard(
                        item = item,
                        onPick = { scope -> onPickSeriesScope(item, scope) },
                    )
                    is AssistantChatItem.RsvpConfirm -> RsvpConfirmCard(
                        item = item,
                        onConfirm = { onConfirmRsvp(item) },
                    )
                }
            }
            if (busy) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(
                            color = MacColors.todayRed,
                            strokeWidth = 2.dp,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            chips.forEach { chip ->
                Text(
                    text = chip,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MacColors.contentBackground)
                        .clickable(enabled = !busy) {
                            onSend(chip)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MacColors.primaryLabel,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.assistant_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        val text = input.trim()
                        if (text.isNotEmpty() && !busy) {
                            onSend(text)
                            input = ""
                            keyboard?.hide()
                        }
                    },
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MacColors.todayRed,
                    unfocusedBorderColor = MacColors.secondaryLabel.copy(alpha = 0.35f),
                    focusedTextColor = MacColors.primaryLabel,
                    unfocusedTextColor = MacColors.primaryLabel,
                    cursorColor = MacColors.todayRed,
                ),
                shape = RoundedCornerShape(18.dp),
            )
            IconButton(
                onClick = {
                    val text = input.trim()
                    if (text.isNotEmpty() && !busy) {
                        onSend(text)
                        input = ""
                        keyboard?.hide()
                    }
                },
                enabled = input.isNotBlank() && !busy,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = stringResource(R.string.assistant_send),
                    tint = if (input.isNotBlank() && !busy) MacColors.todayRed else MacColors.secondaryLabel,
                )
            }
        }
    }
}

private fun AssistantChatItem.idKey(): Long = when (this) {
    is AssistantChatItem.User -> id
    is AssistantChatItem.Text -> id
    is AssistantChatItem.EventConfirm -> id
    is AssistantChatItem.WeekSummary -> id
    is AssistantChatItem.Timesheet -> id
    is AssistantChatItem.SearchResults -> id
    is AssistantChatItem.TaskResults -> id
    is AssistantChatItem.TaskPick -> id
    is AssistantChatItem.FreeBusy -> id
    is AssistantChatItem.MutateConfirm -> id
    is AssistantChatItem.EventPick -> id
    is AssistantChatItem.SeriesScopePick -> id
    is AssistantChatItem.RsvpConfirm -> id
}

@Composable
private fun Bubble(user: Boolean, text: String) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Text(
            text = text,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (user) MacColors.todayRed else MacColors.contentBackground)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            color = if (user) androidx.compose.ui.graphics.Color.White else MacColors.primaryLabel,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 21.sp),
        )
    }
}

@Composable
private fun EventConfirmCard(
    draft: EventFormDraft,
    confirmed: Boolean,
    conflictTitles: List<String>,
    onConfirm: () -> Unit,
) {
    val zoneFmt = DateTimeFormatter.ofPattern("d MMMM, HH:mm", AppLocale.display)
    val minutes = Duration.between(draft.start, draft.end).toMinutes().coerceAtLeast(0)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(R.string.assistant_recognized),
            style = MaterialTheme.typography.labelMedium,
            color = MacColors.secondaryLabel,
        )
        Text(
            text = draft.title,
            modifier = Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
        )
        Text(
            text = "${draft.start.format(zoneFmt)} · $minutes мин",
            modifier = Modifier.padding(top = 4.dp),
            color = MacColors.secondaryLabel,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (draft.attendees.isNotEmpty()) {
            val names = draft.attendees.joinToString(", ") { invitee ->
                invitee.name?.takeIf { it.isNotBlank() } ?: invitee.email
            }
            Text(
                text = "с $names",
                modifier = Modifier.padding(top = 4.dp),
                color = MacColors.secondaryLabel,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (draft.location.isNotBlank()) {
            Text(
                text = draft.location,
                modifier = Modifier.padding(top = 4.dp),
                color = MacColors.secondaryLabel,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (draft.url.isNotBlank()) {
            Text(
                text = draft.url,
                modifier = Modifier.padding(top = 2.dp),
                color = MacColors.secondaryLabel,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (draft.reminderMinutesBefore.isNotEmpty()) {
            Text(
                text = "напоминание за ${draft.reminderMinutesBefore.joinToString("/")} мин",
                modifier = Modifier.padding(top = 2.dp),
                color = MacColors.secondaryLabel,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!draft.recurrenceRule.isNullOrBlank()) {
            Text(
                text = "повтор: ${draft.recurrenceRule}",
                modifier = Modifier.padding(top = 2.dp),
                color = MacColors.secondaryLabel,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (conflictTitles.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.assistant_conflict_warn,
                    conflictTitles.joinToString(", "),
                ),
                modifier = Modifier.padding(top = 8.dp),
                color = MacColors.todayRed,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!confirmed) {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MacColors.todayRed),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    if (conflictTitles.isNotEmpty()) {
                        stringResource(R.string.assistant_add_anyway)
                    } else {
                        stringResource(R.string.assistant_add_event)
                    },
                )
            }
        } else {
            Text(
                text = stringResource(R.string.assistant_event_added),
                modifier = Modifier.padding(top = 10.dp),
                color = MacColors.todayRed,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun FreeBusyCard(
    summary: String,
    report: com.example.calendar.data.FreeBusyReport,
    onOpenDay: (LocalDate) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = summary,
            color = MacColors.primaryLabel,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 21.sp),
        )
        TextButton(
            onClick = { onOpenDay(report.date) },
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Text(stringResource(R.string.assistant_open_day))
        }
    }
}

@Composable
private fun MutateConfirmCard(
    item: AssistantChatItem.MutateConfirm,
    onConfirm: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val zoneFmt = DateTimeFormatter.ofPattern("d MMMM, HH:mm", AppLocale.display)
    val before = Instant.ofEpochMilli(item.event.beginMillis).atZone(zone).toLocalDateTime()
    val after = item.newStart
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = if (item.action == AssistantMutateAction.Cancel) {
                stringResource(R.string.assistant_cancel_confirm_title)
            } else {
                stringResource(R.string.assistant_reschedule_confirm_title)
            },
            style = MaterialTheme.typography.labelMedium,
            color = MacColors.secondaryLabel,
        )
        Text(
            text = item.event.title.ifBlank { stringResource(R.string.assistant_untitled_event) },
            modifier = Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
        )
        Text(
            text = before.format(zoneFmt),
            modifier = Modifier.padding(top = 4.dp),
            color = MacColors.secondaryLabel,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (item.action == AssistantMutateAction.Reschedule && after != null) {
            Text(
                text = "→ ${after.format(zoneFmt)}",
                modifier = Modifier.padding(top = 2.dp),
                color = MacColors.primaryLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        if (!item.confirmed) {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MacColors.todayRed),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    if (item.action == AssistantMutateAction.Cancel) {
                        stringResource(R.string.assistant_cancel_confirm_button)
                    } else {
                        stringResource(R.string.assistant_reschedule_confirm_button)
                    },
                )
            }
        } else {
            Text(
                text = if (item.action == AssistantMutateAction.Cancel) {
                    stringResource(R.string.assistant_cancel_done)
                } else {
                    stringResource(R.string.assistant_reschedule_done)
                },
                modifier = Modifier.padding(top = 10.dp),
                color = MacColors.todayRed,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun EventPickCard(
    item: AssistantChatItem.EventPick,
    onPick: (CalendarEvent) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val zoneFmt = DateTimeFormatter.ofPattern("d MMM, HH:mm", AppLocale.display)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(R.string.assistant_pick_event),
            style = MaterialTheme.typography.labelMedium,
            color = MacColors.secondaryLabel,
        )
        item.candidates.forEach { event ->
            val whenText = Instant.ofEpochMilli(event.beginMillis)
                .atZone(zone)
                .toLocalDateTime()
                .format(zoneFmt)
            TextButton(
                onClick = { onPick(event) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${event.title.ifBlank { "Без названия" }} · $whenText",
                    color = MacColors.primaryLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val WeekSummaryVisibleLimit = 3

@Composable
private fun WeekSummaryCard(
    report: WeekSummaryReport,
    onOpenDay: (LocalDate) -> Unit,
    onOpenEvent: (CalendarEvent) -> Unit,
) {
    val expandedDays = remember(report.weekStart, report.totalEvents) {
        mutableStateMapOf<LocalDate, Boolean>()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(
                R.string.assistant_week_title,
                RussianDateFormat.weekSpanHeader(report.weekStart),
            ),
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
        )
        Text(
            text = stringResource(
                R.string.assistant_week_stats,
                report.totalEvents,
                report.recurring,
                report.oneOff,
                report.cancelled,
            ),
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            color = MacColors.secondaryLabel,
            style = MaterialTheme.typography.bodyMedium,
        )
        report.days.forEach { day ->
            WeekSummaryDayBlock(
                day = day,
                expanded = expandedDays[day.date] == true,
                onToggleExpanded = {
                    expandedDays[day.date] = expandedDays[day.date] != true
                },
                onOpenDay = onOpenDay,
                onOpenEvent = onOpenEvent,
            )
        }
    }
}

@Composable
private fun WeekSummaryDayBlock(
    day: WeekSummaryDay,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onOpenEvent: (CalendarEvent) -> Unit,
) {
    val label = weekSummaryDayLabel(day.date)
    val header = if (day.events.isEmpty()) {
        stringResource(R.string.assistant_week_day_empty, label)
    } else {
        stringResource(R.string.assistant_week_day_count, label, day.events.size)
    }
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = header,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onOpenDay(day.date) }
                .padding(horizontal = 4.dp, vertical = 10.dp),
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (day.events.isNotEmpty()) {
            val visible = if (expanded || day.events.size <= WeekSummaryVisibleLimit) {
                day.events
            } else {
                day.events.take(WeekSummaryVisibleLimit)
            }
            visible.forEach { row ->
                WeekSummaryEventRow(
                    row = row,
                    onOpenEvent = onOpenEvent,
                )
            }
            if (day.events.size > WeekSummaryVisibleLimit) {
                val hidden = day.events.size - WeekSummaryVisibleLimit
                TextButton(onClick = onToggleExpanded) {
                    Text(
                        text = if (expanded) {
                            stringResource(R.string.assistant_week_show_less)
                        } else {
                            stringResource(R.string.assistant_week_show_more, hidden)
                        },
                        color = MacColors.todayRed,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekSummaryEventRow(
    row: WeekSummaryEvent,
    onOpenEvent: (CalendarEvent) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    val timeText = when {
        row.event.allDay -> stringResource(R.string.all_day)
        else -> Instant.ofEpochMilli(row.event.beginMillis).atZone(zone).format(timeFmt)
    }
    val title = row.event.title.ifBlank { stringResource(R.string.event_no_title) }
    val titleColor = if (row.isCancelled) MacColors.secondaryLabel else MacColors.primaryLabel
    val rowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .clip(RoundedCornerShape(8.dp))
        .then(
            if (row.isCancelled) {
                Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
            } else {
                Modifier
                    .clickable { onOpenEvent(row.event) }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            },
        )
    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = timeText,
            modifier = Modifier.width(72.dp),
            color = MacColors.secondaryLabel,
            style = MaterialTheme.typography.bodyMedium,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.isCancelled) {
                Text(
                    text = stringResource(R.string.assistant_week_cancelled_badge),
                    color = MacColors.secondaryLabel,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun weekSummaryDayLabel(date: LocalDate, locale: Locale = AppLocale.display): String {
    val weekday = date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
    return "$weekday, ${RussianDateFormat.dayAndMonthGenitive(date)}"
}

@Composable
private fun TimesheetCard(report: TimesheetReport) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(
                R.string.assistant_timesheet_title,
                RussianDateFormat.weekSpanHeader(report.weekStart),
            ),
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
        )
        Text(
            text = stringResource(
                R.string.assistant_timesheet_total,
                AssistantReports.formatHours(report.totalMinutes),
            ),
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            color = MacColors.secondaryLabel,
        )
        report.byDay.forEach { day ->
            Text(
                text = "${RussianDateFormat.dayAndMonthGenitive(day.date)} — ${AssistantReports.formatHours(day.minutes)}",
                color = MacColors.primaryLabel,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
        if (report.byTitle.isNotEmpty()) {
            Text(
                text = stringResource(R.string.assistant_timesheet_by_title),
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                color = MacColors.secondaryLabel,
                style = MaterialTheme.typography.labelMedium,
            )
            report.byTitle.forEach { row ->
                Text(
                    text = "${row.title} — ${AssistantReports.formatHours(row.minutes)}",
                    color = MacColors.primaryLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchResultsCard(
    query: String,
    events: List<CalendarEvent>,
    onOpenEvent: (CalendarEvent) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val timeFmt = DateTimeFormatter.ofPattern("d MMM HH:mm")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(R.string.assistant_search_title, query),
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
        )
        if (events.isEmpty()) {
            Text(
                text = stringResource(R.string.assistant_search_empty),
                modifier = Modifier.padding(top = 8.dp),
                color = MacColors.secondaryLabel,
            )
        } else {
            events.forEach { event ->
                val whenText = if (event.allDay) {
                    Instant.ofEpochMilli(event.beginMillis).atZone(zone).toLocalDate()
                        .let { RussianDateFormat.dayAndMonthGenitive(it) }
                } else {
                    Instant.ofEpochMilli(event.beginMillis).atZone(zone).format(timeFmt)
                }
                TextButton(
                    onClick = { onOpenEvent(event) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(event.title.ifBlank { stringResource(R.string.event_no_title) }, color = MacColors.primaryLabel)
                        Text(whenText, color = MacColors.secondaryLabel, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskResultsCard(
    tasks: List<CalendarTask>,
    today: LocalDate,
    filter: AssistantTaskFilter = AssistantTaskFilter.All,
) {
    val title = when (filter) {
        AssistantTaskFilter.Today -> stringResource(R.string.assistant_tasks_today_title)
        AssistantTaskFilter.Tomorrow -> stringResource(R.string.assistant_tasks_tomorrow_title)
        AssistantTaskFilter.Overdue -> stringResource(R.string.assistant_tasks_overdue_title)
        AssistantTaskFilter.All -> stringResource(R.string.assistant_tasks_title)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = title,
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
        )
        val open = tasks.filterNot { it.done }.sortedBy { it.date }
        if (open.isEmpty()) {
            Text(
                text = stringResource(R.string.tasks_empty),
                modifier = Modifier.padding(top = 8.dp),
                color = MacColors.secondaryLabel,
            )
        } else {
            open.take(20).forEach { task ->
                val due = task.date
                val dueLabel = when {
                    due.isBefore(today) -> " · ${stringResource(R.string.tasks_section_overdue)}"
                    due == today -> " · ${stringResource(R.string.tasks_section_today)}"
                    else -> " · ${RussianDateFormat.dayAndMonthGenitive(due)}"
                }
                Text(
                    text = "• ${task.title}$dueLabel",
                    modifier = Modifier.padding(top = 6.dp),
                    color = MacColors.primaryLabel,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun SeriesScopePickCard(
    item: AssistantChatItem.SeriesScopePick,
    onPick: (AssistantSeriesScope) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(R.string.assistant_series_scope_title),
            style = MaterialTheme.typography.labelMedium,
            color = MacColors.secondaryLabel,
        )
        Text(
            text = item.event.title.ifBlank { stringResource(R.string.assistant_untitled_event) },
            modifier = Modifier.padding(top = 6.dp),
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
        )
        listOf(
            AssistantSeriesScope.ThisOnly to stringResource(R.string.assistant_series_this),
            AssistantSeriesScope.ThisAndFuture to stringResource(R.string.assistant_series_future),
            AssistantSeriesScope.All to stringResource(R.string.assistant_series_all),
        ).forEach { (scope, label) ->
            TextButton(onClick = { onPick(scope) }, modifier = Modifier.fillMaxWidth()) {
                Text(label, color = MacColors.primaryLabel)
            }
        }
    }
}

@Composable
private fun RsvpConfirmCard(
    item: AssistantChatItem.RsvpConfirm,
    onConfirm: () -> Unit,
) {
    val label = when (item.answer) {
        EventRsvpAnswer.ACCEPTED -> stringResource(R.string.assistant_rsvp_accept)
        EventRsvpAnswer.DECLINED -> stringResource(R.string.assistant_rsvp_decline)
        EventRsvpAnswer.TENTATIVE -> stringResource(R.string.assistant_rsvp_tentative)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(R.string.assistant_rsvp_confirm_title),
            style = MaterialTheme.typography.labelMedium,
            color = MacColors.secondaryLabel,
        )
        Text(
            text = item.event.title.ifBlank { stringResource(R.string.assistant_untitled_event) },
            modifier = Modifier.padding(top = 6.dp),
            fontWeight = FontWeight.SemiBold,
            color = MacColors.primaryLabel,
        )
        if (!item.confirmed) {
            Button(
                onClick = onConfirm,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MacColors.todayRed),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(label)
            }
        } else {
            Text(
                text = stringResource(R.string.assistant_rsvp_done),
                modifier = Modifier.padding(top = 10.dp),
                color = MacColors.todayRed,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun TaskPickCard(
    item: AssistantChatItem.TaskPick,
    onPick: (CalendarTask) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MacColors.contentBackground)
            .padding(14.dp),
    ) {
        Text(
            text = stringResource(R.string.assistant_pick_task),
            style = MaterialTheme.typography.labelMedium,
            color = MacColors.secondaryLabel,
        )
        item.candidates.forEach { task ->
            TextButton(
                onClick = { onPick(task) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${task.title} · ${RussianDateFormat.dayAndMonthGenitive(task.date)}",
                    color = MacColors.primaryLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
