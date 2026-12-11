package com.example.calendar.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.calendar.CalendarPeriod
import com.example.calendar.data.AccountSlots
import com.example.calendar.data.AccountSlotsPreferences
import com.example.calendar.data.AccountSlotsState
import com.example.calendar.data.AppTaskMarker
import com.example.calendar.data.AssistantFreeBusy
import com.example.calendar.data.AssistantIntent
import com.example.calendar.data.AssistantQueryParse
import com.example.calendar.data.AssistantReports
import com.example.calendar.data.AssistantRouter
import com.example.calendar.data.AssistantRsvpAnswer
import com.example.calendar.data.AssistantSeriesScope
import com.example.calendar.data.AssistantTaskFilter
import com.example.calendar.data.EventCancelled
import com.example.calendar.data.EventRsvpAnswer
import com.example.calendar.data.CalendarBootstrapPreferences
import com.example.calendar.data.CalendarDayEventsQuery
import com.example.calendar.data.CalendarEvent
import com.example.calendar.data.CalendarEventWriter
import com.example.calendar.data.CalendarProviderWarmup
import com.example.calendar.data.CalendarRepository
import com.example.calendar.data.CalendarTask
import com.example.calendar.data.CalendarTaskRepository
import com.example.calendar.data.ContactBirthdaysRepository
import com.example.calendar.data.CancelledEventsPreferences
import com.example.calendar.data.EventFormDraft
import com.example.calendar.data.ProductionCalendarPreferences
import com.example.calendar.data.ProductionCalendarRepository
import com.example.calendar.data.ProductionDay
import com.example.calendar.data.VisibleCalendarsPreferences
import com.example.calendar.data.WeekSummaryDay
import com.example.calendar.data.WritableCalendar
import com.example.calendar.data.filterIdsForEventLists
import com.example.calendar.data.isHiddenExchangeTask
import com.example.calendar.data.mergeContactBirthdayDots
import com.example.calendar.data.withMergedContactBirthdays
import com.example.calendar.widget.CalendarWidgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

enum class CalendarMode {
    Year,
    MonthDay,
}

class CalendarViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CalendarRepository(
        application.contentResolver,
        application.applicationContext,
    )

    private val visibleCalendarsPreferences = VisibleCalendarsPreferences(application)
    private val accountSlotsPreferences = AccountSlotsPreferences(application)
    private val productionCalendarRepository = ProductionCalendarRepository(application)
    private val productionCalendarPreferences = ProductionCalendarPreferences(application)
    private val cancelledEventsPreferences = CancelledEventsPreferences(application)
    private val bootstrapPreferences = CalendarBootstrapPreferences(application)
    private val eventWriter = CalendarEventWriter(application.contentResolver)
    private val taskRepository = CalendarTaskRepository(application.contentResolver, eventWriter)
    private val contactBirthdays = ContactBirthdaysRepository(
        application.contentResolver,
        application.applicationContext,
    )

    private val _mode = MutableStateFlow(CalendarMode.MonthDay)
    val mode: StateFlow<CalendarMode> = _mode.asStateFlow()

    private val _today = MutableStateFlow(LocalDate.now())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    /** Число месяца, которое листание месяцев старается сохранить. 31 января → 28 февраля → 31 марта. */
    private var dayOfMonthAnchor: Int = _selectedDate.value.dayOfMonth

    private val _visibleMonth = MutableStateFlow(YearMonth.from(LocalDate.now()))
    val visibleMonth: StateFlow<YearMonth> = _visibleMonth.asStateFlow()

    private val _visibleYear = MutableStateFlow(LocalDate.now().year)
    val visibleYear: StateFlow<Int> = _visibleYear.asStateFlow()

    private val _dayEvents = MutableStateFlow<List<CalendarEvent>>(emptyList())
    val dayEvents: StateFlow<List<CalendarEvent>> = _dayEvents.asStateFlow()

    private val _isLoadingEvents = MutableStateFlow(false)
    val isLoadingEvents: StateFlow<Boolean> = _isLoadingEvents.asStateFlow()

    private val _monthDotColorsByDay = MutableStateFlow<Map<LocalDate, List<Int>>>(emptyMap())
    val monthDotColorsByDay: StateFlow<Map<LocalDate, List<Int>>> = _monthDotColorsByDay.asStateFlow()

    private val _visibleCalendarsFilter = MutableStateFlow(visibleCalendarsPreferences.readFilter())
    val visibleCalendarsFilter: StateFlow<Set<Long>?> = _visibleCalendarsFilter.asStateFlow()

    private val _accountSlots = MutableStateFlow(accountSlotsPreferences.read())
    val accountSlots: StateFlow<AccountSlotsState> = _accountSlots.asStateFlow()

    private val _isRefreshingCalendars = MutableStateFlow(false)
    val isRefreshingCalendars: StateFlow<Boolean> = _isRefreshingCalendars.asStateFlow()

    private val _eventSearchQuery = MutableStateFlow("")
    val eventSearchQuery: StateFlow<String> = _eventSearchQuery.asStateFlow()

    private val _eventSearchResults = MutableStateFlow<List<CalendarEvent>>(emptyList())
    val eventSearchResults: StateFlow<List<CalendarEvent>> = _eventSearchResults.asStateFlow()

    private val _eventSearchLoading = MutableStateFlow(false)
    val eventSearchLoading: StateFlow<Boolean> = _eventSearchLoading.asStateFlow()

    private var eventSearchJob: Job? = null

    private val _deviceCalendars = MutableStateFlow<List<WritableCalendar>>(emptyList())
    val deviceCalendars: StateFlow<List<WritableCalendar>> = _deviceCalendars.asStateFlow()

    private val _deviceCalendarsLoading = MutableStateFlow(false)
    val deviceCalendarsLoading: StateFlow<Boolean> = _deviceCalendarsLoading.asStateFlow()

    private val _deviceCalendarsLoadFailed = MutableStateFlow(false)
    val deviceCalendarsLoadFailed: StateFlow<Boolean> = _deviceCalendarsLoadFailed.asStateFlow()

    private val _tasks = MutableStateFlow<List<CalendarTask>>(emptyList())
    val tasks: StateFlow<List<CalendarTask>> = _tasks.asStateFlow()

    private val _tasksLoading = MutableStateFlow(false)
    val tasksLoading: StateFlow<Boolean> = _tasksLoading.asStateFlow()

    private val _isRefreshingTasks = MutableStateFlow(false)
    val isRefreshingTasks: StateFlow<Boolean> = _isRefreshingTasks.asStateFlow()

    private val _assistantMessages = MutableStateFlow<List<AssistantChatItem>>(emptyList())
    val assistantMessages: StateFlow<List<AssistantChatItem>> = _assistantMessages.asStateFlow()

    private val _assistantBusy = MutableStateFlow(false)
    val assistantBusy: StateFlow<Boolean> = _assistantBusy.asStateFlow()

    private var assistantMessageSeq = 0L
    private val confirmingAssistantEventIds = mutableSetOf<Long>()
    private val confirmingAssistantMutateIds = mutableSetOf<Long>()
    private var pendingAmbiguousTime: AssistantIntent.AmbiguousTime? = null
    private var lastAssistantEventRef: CalendarEvent? = null
    private var lastUndoableDelete: CalendarEvent? = null

    private val _assistantNavigateDay = MutableSharedFlow<LocalDate>(extraBufferCapacity = 1)
    val assistantNavigateDay: SharedFlow<LocalDate> = _assistantNavigateDay.asSharedFlow()

    private val _assistantNavigateSection = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val assistantNavigateSection: SharedFlow<String> = _assistantNavigateSection.asSharedFlow()

    private val _assistantOpenUrl = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val assistantOpenUrl: SharedFlow<String> = _assistantOpenUrl.asSharedFlow()

    private var eventsLoadGeneration = 0
    private var pinnedEventsForDay: List<CalendarEvent> = emptyList()
    private var pendingSavedEvents: List<CalendarEvent> = emptyList()
    private val dayZone: ZoneId = ZoneId.systemDefault()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var calendarObserver: ContentObserver? = null
    private var dateChangeReceiver: BroadcastReceiver? = null
    private var calendarReloadScheduled = false
    private var observerReloadDeferredUntil = 0L
    private val deviceCalendarsQueryMutex = Mutex()

    private val _productionCalendarEnabled = MutableStateFlow(productionCalendarPreferences.readEnabled())
    val productionCalendarEnabled: StateFlow<Boolean> = _productionCalendarEnabled.asStateFlow()

    private val _showCancelledEvents = MutableStateFlow(cancelledEventsPreferences.readShowCancelled())
    val showCancelledEvents: StateFlow<Boolean> = _showCancelledEvents.asStateFlow()

    private val _productionDays = MutableStateFlow<Map<LocalDate, ProductionDay>>(emptyMap())
    val productionDays: StateFlow<Map<LocalDate, ProductionDay>> = _productionDays.asStateFlow()

    init {
        repository.showCancelledEvents = _showCancelledEvents.value
        reloadProductionCalendar()
    }

    fun setProductionCalendarEnabled(enabled: Boolean) {
        productionCalendarPreferences.writeEnabled(enabled)
        _productionCalendarEnabled.value = enabled
        reloadProductionCalendar()
    }

    fun setShowCancelledEvents(show: Boolean) {
        cancelledEventsPreferences.writeShowCancelled(show)
        _showCancelledEvents.value = show
        repository.showCancelledEvents = show
        loadEventsForSelectedDay()
        if (_eventSearchQuery.value.isNotBlank()) {
            updateEventSearch(_eventSearchQuery.value)
        }
    }

    private fun reloadProductionCalendar() {
        viewModelScope.launch {
            if (!_productionCalendarEnabled.value) {
                _productionDays.value = emptyMap()
                return@launch
            }
            val nowYear = LocalDate.now().year
            val years = setOf(
                nowYear - 1,
                nowYear,
                nowYear + 1,
                _visibleYear.value,
                _visibleMonth.value.year,
            )
            _productionDays.value = withContext(Dispatchers.IO) {
                productionCalendarRepository.daysForYears(years)
            }
        }
    }

    private fun ensureProductionYearsLoaded() {
        if (!_productionCalendarEnabled.value) return
        val needed = setOf(_visibleYear.value, _visibleMonth.value.year, LocalDate.now().year)
        val have = _productionDays.value.keys.mapTo(HashSet()) { it.year }
        if (!needed.all { it in have }) {
            reloadProductionCalendar()
        }
    }

    private fun eventOverlapsDay(event: CalendarEvent, date: LocalDate): Boolean {
        val dayStart = date.atStartOfDay(dayZone).toInstant().toEpochMilli()
        val dayEnd = date.plusDays(1).atStartOfDay(dayZone).toInstant().toEpochMilli()
        return event.beginMillis < dayEnd && event.endMillis > dayStart
    }

    private fun dayFallbackEvents(date: LocalDate): List<CalendarEvent> {
        val merged = (pinnedEventsForDay + pendingSavedEvents)
            .filter { eventOverlapsDay(it, date) }
        return merged.distinctBy { "${it.eventId}-${it.beginMillis}" }
    }

    private fun rememberPendingSavedEvent(anchor: CalendarEvent) {
        pendingSavedEvents = (pendingSavedEvents + anchor).distinctBy { it.eventId }
        observerReloadDeferredUntil = SystemClock.elapsedRealtime() + 12_000L
    }

    private fun reconcilePendingSavedEvents(query: CalendarDayEventsQuery, date: LocalDate) {
        if (pendingSavedEvents.isEmpty()) return
        pendingSavedEvents = pendingSavedEvents.filter { pending ->
            val confirmedOnDay = query.events.any { event ->
                event.eventId == pending.eventId &&
                    event.eventId in query.providerEventIds &&
                    eventOverlapsDay(event, date)
            }
            !confirmedOnDay
        }
    }

    private fun pendingEventsForDay(date: LocalDate): List<CalendarEvent> {
        return pendingSavedEvents.filter { eventOverlapsDay(it, date) }
    }

    private fun loadPassesAcceptance(query: CalendarDayEventsQuery, date: LocalDate): Boolean {
        // Синтезированные occurrences уже показаны пользователю; догонять провайдер
        // (sync + warmup + retry-лестница) не нужно — свежие данные придёт через ContentObserver.
        val pending = pendingEventsForDay(date)
        if (pending.isEmpty()) return true
        return pending.all { pendingEvent ->
            query.events.any { event ->
                event.eventId == pendingEvent.eventId && eventOverlapsDay(event, date)
            }
        }
    }

    private suspend fun loadDeviceCalendarsFromProvider(): List<WritableCalendar> =
        deviceCalendarsQueryMutex.withLock {
            withContext(Dispatchers.IO) {
                withTimeout(DEVICE_CALENDARS_QUERY_TIMEOUT_MS) {
                    eventWriter.queryVisibleCalendars()
                }
            }
        }

    private fun dualWriteVisibleFilter(slots: AccountSlotsState, calendars: List<WritableCalendar>) {
        val allIds = calendars.map { it.id }.toSet()
        val selected = AccountSlots.eventFilterIds(slots, calendars) ?: allIds
        visibleCalendarsPreferences.writeFilter(selected, allIds)
        _visibleCalendarsFilter.value = visibleCalendarsPreferences.readFilter()
    }

    private fun applyLoadedCalendars(calendars: List<WritableCalendar>) {
        if (calendars.isNotEmpty()) {
            _deviceCalendars.value = calendars
        }
        val source = calendars.ifEmpty { _deviceCalendars.value }
        if (source.isEmpty()) return
        val slots = accountSlotsPreferences.readOrSeed(source)
        _accountSlots.value = slots
        dualWriteVisibleFilter(slots, source)
    }

    private fun activeTaskCalendars(calendars: List<WritableCalendar>): List<WritableCalendar> =
        AccountSlots.taskCalendarsForActive(_accountSlots.value, calendars)

    private suspend fun resolveVisibleFilter(): Set<Long>? = withContext(Dispatchers.IO) {
        val calendars = runCatching { loadDeviceCalendarsFromProvider() }.getOrElse { emptyList() }
        applyLoadedCalendars(calendars)
        _visibleCalendarsFilter.value
    }

    fun refreshDeviceCalendars() {
        viewModelScope.launch {
            if (_deviceCalendarsLoading.value) return@launch
            _deviceCalendarsLoading.value = true
            _deviceCalendarsLoadFailed.value = false
            try {
                val calendars = loadDeviceCalendarsFromProvider()
                applyLoadedCalendars(calendars)
            } catch (e: Exception) {
                Log.e(TAG, "refreshDeviceCalendars failed", e)
                _deviceCalendarsLoadFailed.value = true
            } finally {
                _deviceCalendarsLoading.value = false
            }
        }
    }

    private fun eventListFilter(raw: Set<Long>?): Set<Long>? =
        filterIdsForEventLists(raw, _deviceCalendars.value)

    private suspend fun loadDayAndMonthDots(
        date: LocalDate,
        month: YearMonth,
        filter: Set<Long>?,
    ): Pair<CalendarDayEventsQuery, Map<LocalDate, List<Int>>> =
        withContext(Dispatchers.IO) {
            val eventFilter = eventListFilter(filter)
            val app = getApplication<Application>()
            var query = repository.queryEventsForDay(
                date,
                visibleCalendarIds = eventFilter,
                fallbackEvents = dayFallbackEvents(date),
            )
            val dayLooksEmpty = query.events.isEmpty() && eventFilter?.isEmpty() != true
            if (query.needsInstancesRecovery) {
                Log.i(TAG, "instances recovery for $date synthesized=${query.synthesizedRecurringEventIds}")
                // Асинхронный запрос sync: провайдер развернёт Instances, ContentObserver принесёт апдейт.
                CalendarProviderWarmup.requestCalendarSync(app)
            }
            if (dayLooksEmpty) {
                // Теплый кэш Instances только при подозрении на ложно-пустой день:
                // 36-месячный скан не должен блокировать показ синтезированных occurrences.
                CalendarProviderWarmup.warmInstancesCache(
                    app.contentResolver,
                    date,
                    dayZone,
                )
                query = repository.queryEventsForDay(
                    date,
                    visibleCalendarIds = eventFilter,
                    fallbackEvents = dayFallbackEvents(date),
                )
            }
            val hideTaskCalendars = AccountSlots.exchangeTaskWriteCalendarIds(
                _accountSlots.value,
                _deviceCalendars.value,
            )
            val appTaskIds = AppTaskMarker.markedEventIds(
                app.contentResolver,
                query.events.map { it.eventId },
            )
            val monthDots = repository.queryCalendarDotColorsForMonthGrid(
                month,
                visibleCalendarIds = eventFilter,
                skipAllDayFreeOnCalendarIds = emptySet(),
            )
            val contactDay = contactBirthdays.queryBirthdaysForDay(date, dayZone)
            val contactDotDates = contactBirthdays.queryBirthdayDatesForMonthGrid(month)
            val visibleEvents = query.events.filterNot { event ->
                val hidden = event.isHiddenExchangeTask(hideTaskCalendars, appTaskIds)
                if (hidden) {
                    Log.d(TAG, "drop eventId=${event.eventId} reason=exchange-task")
                }
                hidden
            }
            val mergedQuery = query.copy(events = visibleEvents).withMergedContactBirthdays(contactDay)
            val mergedDots = mergeContactBirthdayDots(monthDots, contactDotDates)
            mergedQuery to mergedDots
        }

    private fun applyLoadedDay(
        query: CalendarDayEventsQuery,
        dots: Map<LocalDate, List<Int>>,
        date: LocalDate,
    ) {
        reconcilePendingSavedEvents(query, date)
        _dayEvents.value = query.events
        _monthDotColorsByDay.value = dots
    }

    fun setMode(newMode: CalendarMode) {
        _mode.value = newMode
        if (newMode == CalendarMode.MonthDay) {
            _visibleMonth.value = YearMonth.from(_selectedDate.value)
            loadEventsForSelectedDay()
        } else if (newMode == CalendarMode.Year) {
            _visibleYear.value = _selectedDate.value.year
            ensureProductionYearsLoaded()
        }
    }

    fun selectDate(date: LocalDate) {
        if (_selectedDate.value != date) {
            pinnedEventsForDay = emptyList()
        }
        dayOfMonthAnchor = date.dayOfMonth
        _selectedDate.value = date
        _visibleMonth.value = YearMonth.from(date)
        _visibleYear.value = date.year
        loadEventsForSelectedDay()
        ensureProductionYearsLoaded()
    }

    fun shiftSelectedByDays(dayDelta: Long) {
        if (dayDelta == 0L) return
        selectDate(CalendarPeriod.shiftDays(_selectedDate.value, dayDelta))
    }

    fun updateEventSearch(query: String) {
        _eventSearchQuery.value = query
        eventSearchJob?.cancel()
        val needle = query.trim()
        if (needle.isEmpty()) {
            _eventSearchResults.value = emptyList()
            _eventSearchLoading.value = false
            return
        }
        _eventSearchLoading.value = true
        eventSearchJob = viewModelScope.launch {
            try {
                delay(EVENT_SEARCH_DEBOUNCE_MS)
                val filter = eventListFilter(_visibleCalendarsFilter.value)
                val today = LocalDate.now()
                val found = withContext(Dispatchers.IO) {
                    val hideTaskCalendars = AccountSlots.exchangeTaskWriteCalendarIds(
                        _accountSlots.value,
                        _deviceCalendars.value,
                    )
                    val raw = repository.searchPastEvents(
                        query = needle,
                        visibleCalendarIds = filter,
                        zone = dayZone,
                        today = today,
                    )
                    val appTaskIds = AppTaskMarker.markedEventIds(
                        getApplication<Application>().contentResolver,
                        raw.map { it.eventId },
                    )
                    val events = raw.filterNot { it.isHiddenExchangeTask(hideTaskCalendars, appTaskIds) }
                    val birthdays = contactBirthdays.searchPastBirthdays(needle, today, dayZone)
                    (events + birthdays)
                        .distinctBy { "${it.eventId}-${it.beginMillis}" }
                        .sortedWith(compareByDescending<CalendarEvent> { it.beginMillis }.thenBy { it.title })
                        .take(EVENT_SEARCH_RESULT_LIMIT)
                }
                if (isActive) {
                    _eventSearchResults.value = found
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "event search failed", e)
                if (isActive) {
                    _eventSearchResults.value = emptyList()
                }
            } finally {
                if (isActive) {
                    _eventSearchLoading.value = false
                }
            }
        }
    }

    fun clearEventSearch() {
        eventSearchJob?.cancel()
        _eventSearchQuery.value = ""
        _eventSearchResults.value = emptyList()
        _eventSearchLoading.value = false
    }

    fun currentToday(): LocalDate = LocalDate.now(dayZone)

    fun goToToday() {
        val now = currentToday()
        _today.value = now
        openMonthAt(now)
    }

    /** Обновляет «сегодня». Если курсор стоял на старом сегодня — переносит его на новую дату. */
    fun refreshToday() {
        val now = currentToday()
        val previous = _today.value
        if (now == previous) return
        val selectedWasToday = _selectedDate.value == previous
        _today.value = now
        if (selectedWasToday) {
            openMonthAt(now)
        }
        loadTasks()
    }

    fun openMonthAt(date: LocalDate) {
        if (_selectedDate.value != date) {
            pinnedEventsForDay = emptyList()
        }
        dayOfMonthAnchor = date.dayOfMonth
        _selectedDate.value = date
        _visibleMonth.value = YearMonth.from(date)
        _visibleYear.value = date.year
        _mode.value = CalendarMode.MonthDay
        loadEventsForSelectedDay()
        ensureProductionYearsLoaded()
    }

    fun shiftSelectedByWeeks(weekDelta: Long) {
        val newDate = CalendarPeriod.shiftWeeks(_selectedDate.value, weekDelta)
        pinnedEventsForDay = emptyList()
        dayOfMonthAnchor = newDate.dayOfMonth
        _selectedDate.value = newDate
        _visibleMonth.value = YearMonth.from(newDate)
        _visibleYear.value = newDate.year
        loadEventsForSelectedDay()
    }

    fun goToPreviousMonth() {
        val prev = _visibleMonth.value.minusMonths(1)
        _visibleMonth.value = prev
        clampSelectedDateToMonth(prev)
        loadEventsForSelectedDay()
    }

    fun goToNextMonth() {
        val next = _visibleMonth.value.plusMonths(1)
        _visibleMonth.value = next
        clampSelectedDateToMonth(next)
        loadEventsForSelectedDay()
    }

    fun goToPreviousYear() {
        shiftVisibleYear(-1)
    }

    fun goToNextYear() {
        shiftVisibleYear(1)
    }

    private fun shiftVisibleYear(delta: Int) {
        val y = _visibleYear.value + delta
        _visibleYear.value = y
        val d = _selectedDate.value
        val month = YearMonth.of(y, d.monthValue)
        val moved = CalendarPeriod.dateInMonth(month, dayOfMonthAnchor)
        pinnedEventsForDay = emptyList()
        _selectedDate.value = moved
        _visibleMonth.value = YearMonth.from(moved)
        loadEventsForSelectedDay()
        reloadProductionCalendar()
    }

    private fun clampSelectedDateToMonth(month: YearMonth) {
        val nextDate = CalendarPeriod.dateInMonth(month, dayOfMonthAnchor)
        if (_selectedDate.value != nextDate) {
            pinnedEventsForDay = emptyList()
        }
        _selectedDate.value = nextDate
        _visibleYear.value = _selectedDate.value.year
    }

    fun loadEventsForSelectedDay() {
        val generation = ++eventsLoadGeneration
        viewModelScope.launch {
            reloadSelectedDay(generation, showLoading = true)
        }
    }

    /** Потянуть список вниз: requestSync системных учёток выбранных календарей и повторное чтение. */
    fun refreshSelectedCalendars() {
        if (_isRefreshingCalendars.value) return
        val generation = ++eventsLoadGeneration
        viewModelScope.launch {
            _isRefreshingCalendars.value = true
            try {
                val calendarIds = _visibleCalendarsFilter.value
                val accounts = withContext(Dispatchers.IO) {
                    runCatching {
                        CalendarProviderWarmup.requestSyncForCalendarIds(
                            getApplication(),
                            calendarIds,
                        )
                    }.getOrDefault(emptyList())
                }
                // Короткое ожидание: индикатор не должен висеть дольше пары секунд,
                // свежие данные придут через ContentObserver и так.
                CalendarProviderWarmup.awaitCalendarSync(accounts, timeoutMs = 4_000L)
                if (generation != eventsLoadGeneration) return@launch
                reloadSelectedDay(generation, showLoading = false)
            } catch (_: Exception) {
                if (generation == eventsLoadGeneration) {
                    runCatching {
                        reloadSelectedDay(generation, showLoading = false)
                    }
                }
            } finally {
                // Безусловно: генерацию сбрасывает сам sync через ContentObserver
                // (loadEventsForSelectedDay), и guarded-reset оставлял индикатор крутиться вечно.
                _isRefreshingCalendars.value = false
            }
        }
    }

    private suspend fun reloadSelectedDay(
        generation: Int,
        showLoading: Boolean,
    ) {
        if (showLoading) _isLoadingEvents.value = true
        try {
            val date = _selectedDate.value
            val month = _visibleMonth.value
            var filter = resolveVisibleFilter()
            val waitsMs = longArrayOf(0L, 800L, 2_000L)
            for (waitMs in waitsMs) {
                if (waitMs > 0) delay(waitMs)
                if (generation != eventsLoadGeneration) return
                val (query, dots) = loadDayAndMonthDots(
                    date = date,
                    month = month,
                    filter = filter,
                )
                if (generation != eventsLoadGeneration) return
                applyLoadedDay(query, dots, date)
                filter = resolveVisibleFilter()
                if (loadPassesAcceptance(query, date)) break
            }
        } finally {
            if (showLoading && generation == eventsLoadGeneration) {
                _isLoadingEvents.value = false
            }
        }
    }

    /**
     * Первый запуск: прогрев [CalendarContract.Instances], запрос синхронизации и повторные чтения.
     */
    fun bootstrapCalendarIfNeeded() {
        viewModelScope.launch {
            val needsInitialWarm = withContext(Dispatchers.IO) {
                val calendars = runCatching { loadDeviceCalendarsFromProvider() }.getOrElse { emptyList() }
                if (calendars.isNotEmpty()) {
                    applyLoadedCalendars(calendars)
                }
                if (!bootstrapPreferences.isInitialLoadComplete()) {
                    val app = getApplication<Application>()
                    CalendarProviderWarmup.requestCalendarSync(app)
                    CalendarProviderWarmup.warmInstancesCache(
                        app.contentResolver,
                        _selectedDate.value,
                        dayZone,
                    )
                    bootstrapPreferences.markInitialLoadComplete()
                    true
                } else {
                    false
                }
            }
            startWatchingCalendarChanges()
            startWatchingDateChanges()
            if (needsInitialWarm) {
                reloadEventsWithRetries(pinned = null, initialBootstrap = true)
            } else {
                loadEventsForSelectedDay()
            }
        }
    }

    fun reloadEventsAfterCalendarWrite(pinned: CalendarEvent? = null) {
        pinned?.let {
            rememberPendingSavedEvent(it)
            pinnedEventsForDay = listOf(it)
        }
        reloadEventsWithRetries(pinned = pinned, initialBootstrap = false)
        CalendarWidgets.refreshAll(getApplication())
    }

    private fun reloadEventsWithRetries(pinned: CalendarEvent?, initialBootstrap: Boolean) {
        if (pinned != null) {
            pinnedEventsForDay = listOf(pinned)
        }
        val generation = ++eventsLoadGeneration
        viewModelScope.launch {
            _isLoadingEvents.value = true
            try {
                val waitsMs = when {
                    initialBootstrap -> longArrayOf(0L, 600L, 1_200L, 2_500L, 5_000L, 8_000L)
                    pinned != null -> longArrayOf(0L, 400L, 800L, 1_500L, 3_000L, 5_000L, 8_000L, 12_000L)
                    else -> longArrayOf(0L, 400L, 800L, 1_500L)
                }
                for (waitMs in waitsMs) {
                    if (waitMs > 0) delay(waitMs)
                    if (generation != eventsLoadGeneration) return@launch
                    val date = _selectedDate.value
                    val month = _visibleMonth.value
                    val filter = resolveVisibleFilter()
                    val (query, dots) = loadDayAndMonthDots(
                        date = date,
                        month = month,
                        filter = filter,
                    )
                    if (generation != eventsLoadGeneration) return@launch
                    applyLoadedDay(query, dots, date)
                    if (loadPassesAcceptance(query, date)) break
                }
            } finally {
                if (generation == eventsLoadGeneration) {
                    _isLoadingEvents.value = false
                }
            }
        }
    }

    fun applyVisibleCalendarsFilter(selectedIds: Set<Long>, allIdsOnDevice: Set<Long>) {
        visibleCalendarsPreferences.writeFilter(selectedIds, allIdsOnDevice)
        _visibleCalendarsFilter.value = visibleCalendarsPreferences.readFilter()
        loadEventsForSelectedDay()
        CalendarWidgets.refreshAll(getApplication())
    }

    fun applyAccountSlots(state: AccountSlotsState) {
        val calendars = _deviceCalendars.value
        val normalized = AccountSlots.normalize(state, calendars)
        accountSlotsPreferences.write(normalized)
        _accountSlots.value = normalized
        dualWriteVisibleFilter(normalized, calendars)
        loadEventsForSelectedDay()
        viewModelScope.launch { reloadTasks(showLoading = false) }
        CalendarWidgets.refreshAll(getApplication())
    }

    fun loadTasks() {
        viewModelScope.launch {
            reloadTasks(showLoading = true)
        }
    }

    fun reloadTasksAfterCalendarWrite() {
        viewModelScope.launch {
            val taskIds = activeTaskCalendars(_deviceCalendars.value).map { it.id }.toSet()
            val accounts = withContext(Dispatchers.IO) {
                runCatching {
                    CalendarProviderWarmup.requestSyncForCalendarIds(
                        getApplication(),
                        taskIds.ifEmpty { null },
                    )
                }.getOrDefault(emptyList())
            }
            CalendarProviderWarmup.awaitCalendarSync(accounts)
            reloadTasks(showLoading = false)
        }
    }

    fun refreshTasks() {
        if (_isRefreshingTasks.value) return
        viewModelScope.launch {
            _isRefreshingTasks.value = true
            try {
                val taskIds = activeTaskCalendars(_deviceCalendars.value).map { it.id }.toSet()
                val accounts = withContext(Dispatchers.IO) {
                    runCatching {
                        CalendarProviderWarmup.requestSyncForCalendarIds(
                            getApplication(),
                            taskIds.ifEmpty { null },
                        )
                    }.getOrDefault(emptyList())
                }
                CalendarProviderWarmup.awaitCalendarSync(accounts)
                reloadTasks(showLoading = false)
            } catch (_: Exception) {
                runCatching { reloadTasks(showLoading = false) }
            } finally {
                _isRefreshingTasks.value = false
            }
        }
    }

    private suspend fun reloadTasks(showLoading: Boolean) {
        if (showLoading) _tasksLoading.value = true
        try {
            val calendars = runCatching { loadDeviceCalendarsFromProvider() }.getOrElse { _deviceCalendars.value }
            applyLoadedCalendars(calendars)
            val source = calendars.ifEmpty { _deviceCalendars.value }
            val loaded = withContext(Dispatchers.IO) {
                taskRepository.queryTasks(activeTaskCalendars(source))
            }
            _tasks.value = loaded
        } catch (e: Exception) {
            Log.e(TAG, "reloadTasks failed", e)
        } finally {
            if (showLoading) _tasksLoading.value = false
        }
    }

    fun setTaskDone(task: CalendarTask, done: Boolean) {
        viewModelScope.launch {
            val updated = _tasks.value.map { current ->
                if (current.eventId == task.eventId) current.copy(done = done) else current
            }
            _tasks.value = updated
            val ok = withContext(Dispatchers.IO) { taskRepository.setTaskDone(task.eventId, done) }
            if (!ok) {
                _tasks.value = _tasks.value.map { current ->
                    if (current.eventId == task.eventId) current.copy(done = task.done) else current
                }
            } else {
                reloadTasks(showLoading = false)
            }
        }
    }

    fun deleteTask(task: CalendarTask) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { taskRepository.deleteTask(task.eventId) }
            if (ok) {
                _tasks.value = _tasks.value.filterNot { it.eventId == task.eventId }
                reloadTasks(showLoading = false)
            }
        }
    }

    fun submitAssistant(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _assistantBusy.value) return
        viewModelScope.launch {
            appendAssistant(AssistantChatItem.User(nextAssistantId(), trimmed))
            _assistantBusy.value = true
            try {
                val pendingAmb = pendingAmbiguousTime
                if (pendingAmb != null && resolveAmbiguousReply(trimmed, pendingAmb)) {
                    // handled
                } else {
                    val pendingDraft = _assistantMessages.value
                        .filterIsInstance<AssistantChatItem.EventConfirm>()
                        .lastOrNull { !it.confirmed }
                    if (pendingDraft != null && AssistantRouter.isDraftDialogue(trimmed)) {
                        handleDraftDialogue(pendingDraft, trimmed)
                    } else if (AssistantRouter.isAnaphoraMutate(trimmed) && lastAssistantEventRef != null) {
                        val ref = lastAssistantEventRef!!
                        when (AssistantRouter.anaphoraAction(trimmed)) {
                            "cancel" -> handleMutateLookup(
                                action = AssistantMutateAction.Cancel,
                                titleQuery = ref.title,
                                dayHint = Instant.ofEpochMilli(ref.beginMillis)
                                    .atZone(dayZone).toLocalDate(),
                            )
                            else -> {
                                val relative = AssistantQueryParse.extractRelativeShift(trimmed)
                                val time = AssistantQueryParse.extractTime(trimmed)
                                val day = Instant.ofEpochMilli(ref.beginMillis)
                                    .atZone(dayZone).toLocalDate()
                                handleMutateLookup(
                                    action = AssistantMutateAction.Reschedule,
                                    titleQuery = ref.title,
                                    dayHint = day,
                                    newStart = time.time?.let { day.atTime(it) },
                                    relativeMinutes = relative?.minutes,
                                )
                            }
                        }
                    } else {
                        val calendarId = _accountSlots.value.active().defaultEventCalendarId
                        val intent = AssistantRouter.route(
                            text = trimmed,
                            now = LocalDateTime.now(dayZone),
                            calendarId = calendarId,
                        )
                        handleAssistantIntent(intent)
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "assistant failed", e)
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        "Не удалось выполнить запрос. Попробуйте ещё раз.",
                    ),
                )
            } finally {
                _assistantBusy.value = false
            }
        }
    }

    private suspend fun resolveAmbiguousReply(
        text: String,
        pending: AssistantIntent.AmbiguousTime,
    ): Boolean {
        val lower = text.trim().lowercase(Locale.forLanguageTag("ru"))
        val evening = lower == "вечера" || lower == "вечером" || lower.contains("вечер")
        val morning = lower == "утра" || lower == "утром" || lower.contains("утр")
        if (!evening && !morning) return false
        pendingAmbiguousTime = null
        val hour = if (evening) pending.hour12 + 12 else pending.hour12
        val start = pending.draft.start.toLocalDate().atTime(hour, pending.draft.start.minute)
        val duration = Duration.between(pending.draft.start, pending.draft.end)
        val draft = pending.draft.copy(start = start, end = start.plus(duration))
        handleAssistantIntent(
            AssistantIntent.CreateEvent(
                draft,
                com.example.calendar.data.ParsedQuickEvent(
                    title = draft.title,
                    start = draft.start,
                    end = draft.end,
                    recognizedDate = true,
                    recognizedTime = true,
                ),
            ),
        )
        return true
    }

    private suspend fun handleDraftDialogue(
        pending: AssistantChatItem.EventConfirm,
        text: String,
    ) {
        when {
            AssistantRouter.isDraftCancel(text) -> {
                _assistantMessages.value = _assistantMessages.value.map { current ->
                    if (current is AssistantChatItem.EventConfirm && current.id == pending.id) {
                        current.copy(confirmed = true) // lock card; treat as abandoned
                    } else {
                        current
                    }
                }
                appendAssistant(
                    AssistantChatItem.Text(nextAssistantId(), "Ок, встречу не добавляю."),
                )
            }
            AssistantRouter.isDraftConfirm(text) -> {
                confirmAssistantEvent(pending)
            }
            else -> {
                val time = AssistantRouter.parseDraftEditTime(text)
                if (time == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Напишите новое время («нет, в 13:30»), «ок» или «отмена».",
                        ),
                    )
                    return
                }
                val duration = Duration.between(pending.draft.start, pending.draft.end)
                val newStart = pending.draft.start.toLocalDate().atTime(time)
                val newEnd = newStart.plus(duration)
                val dayEvents = loadDayEvents(newStart.toLocalDate())
                val conflicts = AssistantFreeBusy.conflictingEvents(
                    newStart, newEnd, dayEvents, dayZone,
                )
                _assistantMessages.value = _assistantMessages.value.map { current ->
                    if (current is AssistantChatItem.EventConfirm && current.id == pending.id) {
                        current.copy(
                            draft = pending.draft.copy(start = newStart, end = newEnd),
                            conflictTitles = conflicts.map { it.title.ifBlank { "Без названия" } },
                        )
                    } else {
                        current
                    }
                }
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        "Обновил время на ${time}. Нажмите «Добавить» или напишите «ок».",
                    ),
                )
            }
        }
    }

    fun confirmAssistantMutate(item: AssistantChatItem.MutateConfirm): Boolean {
        val latest = _assistantMessages.value
            .filterIsInstance<AssistantChatItem.MutateConfirm>()
            .firstOrNull { it.id == item.id }
            ?: return false
        if (latest.confirmed || item.id in confirmingAssistantMutateIds) return true
        confirmingAssistantMutateIds += item.id
        _assistantMessages.value = _assistantMessages.value.map { current ->
            if (current is AssistantChatItem.MutateConfirm && current.id == item.id) {
                current.copy(confirmed = true)
            } else {
                current
            }
        }
        viewModelScope.launch {
            try {
                val scope = latest.seriesScope ?: AssistantSeriesScope.ThisOnly
                val ok = when (latest.action) {
                    AssistantMutateAction.Cancel -> withContext(Dispatchers.IO) {
                        val calendarId = latest.event.calendarId
                            ?: _accountSlots.value.active().defaultEventCalendarId
                        when {
                            latest.event.isRecurring &&
                                scope == AssistantSeriesScope.ThisOnly &&
                                calendarId != null -> {
                                eventWriter.deleteRecurringInstance(
                                    originalEventId = latest.event.eventId,
                                    calendarId = calendarId,
                                    instanceBeginMillis = latest.event.beginMillis,
                                    instanceEndMillis = latest.event.endMillis,
                                    allDay = latest.event.allDay,
                                    zone = dayZone,
                                    titleForRow = latest.event.title,
                                )
                            }
                            else -> eventWriter.deleteEntireEvent(latest.event.eventId)
                        }
                    }
                    AssistantMutateAction.Reschedule -> {
                        val newStart = latest.newStart
                        val newEnd = latest.newEnd
                        if (newStart == null || newEnd == null) {
                            false
                        } else {
                            withContext(Dispatchers.IO) {
                                val calendarId = latest.event.calendarId
                                    ?: _accountSlots.value.active().defaultEventCalendarId
                                    ?: return@withContext false
                                // ThisAndFuture / All → update master; ThisOnly on recurring still updates master for now
                                // (full exception-write is Series scope All/This for cancel; reschedule All updates series).
                                eventWriter.updateEvent(
                                    eventId = latest.event.eventId,
                                    calendarId = calendarId,
                                    title = latest.event.title,
                                    location = latest.event.location.ifBlank { null },
                                    description = latest.event.notes.ifBlank { null },
                                    url = null,
                                    allDay = latest.event.allDay,
                                    start = newStart,
                                    end = newEnd,
                                    zone = dayZone,
                                    attendees = latest.event.attendees,
                                ) >= 0
                            }
                        }
                    }
                }
                if (ok) {
                    lastAssistantEventRef = latest.event
                    if (latest.action == AssistantMutateAction.Cancel) {
                        lastUndoableDelete = latest.event
                    }
                    val day = when (latest.action) {
                        AssistantMutateAction.Reschedule ->
                            latest.newStart?.toLocalDate()
                                ?: Instant.ofEpochMilli(latest.event.beginMillis)
                                    .atZone(dayZone).toLocalDate()
                        AssistantMutateAction.Cancel ->
                            Instant.ofEpochMilli(latest.event.beginMillis)
                                .atZone(dayZone).toLocalDate()
                    }
                    selectDate(day)
                    loadEventsForSelectedDay()
                    CalendarWidgets.refreshAll(getApplication())
                } else {
                    _assistantMessages.value = _assistantMessages.value.map { current ->
                        if (current is AssistantChatItem.MutateConfirm && current.id == item.id) {
                            current.copy(confirmed = false)
                        } else {
                            current
                        }
                    }
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            if (latest.action == AssistantMutateAction.Cancel) {
                                "Не удалось удалить встречу."
                            } else {
                                "Не удалось перенести встречу."
                            },
                        ),
                    )
                }
            } finally {
                confirmingAssistantMutateIds -= item.id
            }
        }
        return true
    }

    fun pickAssistantEvent(item: AssistantChatItem.EventPick, event: CalendarEvent) {
        viewModelScope.launch {
            when (item.action) {
                AssistantMutateAction.Cancel -> {
                    if (event.isRecurring && item.seriesScope == null) {
                        appendAssistant(
                            AssistantChatItem.SeriesScopePick(
                                id = nextAssistantId(),
                                action = AssistantMutateAction.Cancel,
                                event = event,
                            ),
                        )
                    } else {
                        appendAssistant(
                            AssistantChatItem.MutateConfirm(
                                id = nextAssistantId(),
                                action = AssistantMutateAction.Cancel,
                                event = event,
                                seriesScope = item.seriesScope ?: AssistantSeriesScope.ThisOnly,
                            ),
                        )
                    }
                }
                AssistantMutateAction.Reschedule -> {
                    if (event.isRecurring && item.seriesScope == null) {
                        appendAssistant(
                            AssistantChatItem.SeriesScopePick(
                                id = nextAssistantId(),
                                action = AssistantMutateAction.Reschedule,
                                event = event,
                                newStart = item.newStart,
                                relativeMinutes = item.relativeMinutes,
                                newDay = item.newDay,
                            ),
                        )
                    } else {
                        val resolved = resolveRescheduleTimes(
                            event = event,
                            newStart = item.newStart,
                            relativeMinutes = item.relativeMinutes,
                            newDay = item.newDay,
                        )
                        if (resolved == null) {
                            appendAssistant(
                                AssistantChatItem.Text(
                                    nextAssistantId(),
                                    "Не удалось вычислить новое время.",
                                ),
                            )
                        } else {
                            appendAssistant(
                                AssistantChatItem.MutateConfirm(
                                    id = nextAssistantId(),
                                    action = AssistantMutateAction.Reschedule,
                                    event = event,
                                    newStart = resolved.first,
                                    newEnd = resolved.second,
                                    seriesScope = item.seriesScope ?: AssistantSeriesScope.ThisOnly,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun confirmAssistantEvent(item: AssistantChatItem.EventConfirm): Boolean {
        val latest = _assistantMessages.value
            .filterIsInstance<AssistantChatItem.EventConfirm>()
            .firstOrNull { it.id == item.id }
            ?: return false
        if (latest.confirmed || item.id in confirmingAssistantEventIds) return true
        val calendarId = latest.draft.calendarId
            ?: _accountSlots.value.active().defaultEventCalendarId
        if (calendarId == null) {
            appendAssistant(
                AssistantChatItem.Text(
                    nextAssistantId(),
                    "Нет календаря для записи. Выберите календарь событий в профиле.",
                ),
            )
            return false
        }
        confirmingAssistantEventIds += item.id
        // Lock double-tap before the insert finishes.
        _assistantMessages.value = _assistantMessages.value.map { current ->
            if (current is AssistantChatItem.EventConfirm && current.id == item.id) {
                current.copy(confirmed = true)
            } else {
                current
            }
        }
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    eventWriter.insertEvent(
                        calendarId = calendarId,
                        title = latest.draft.title,
                        location = latest.draft.location.ifBlank { null },
                        description = latest.draft.notes.ifBlank { null },
                        url = latest.draft.url.ifBlank { null },
                        allDay = latest.draft.allDay,
                        start = latest.draft.start,
                        end = latest.draft.end,
                        zone = dayZone,
                        recurrenceRule = latest.draft.recurrenceRule,
                        attendees = latest.draft.attendees.filter { it.email.isNotBlank() },
                        reminderMinutesBefore = latest.draft.reminderMinutesBefore,
                    )
                }
                if (uri != null) {
                    selectDate(latest.draft.start.toLocalDate())
                    loadEventsForSelectedDay()
                    CalendarWidgets.refreshAll(getApplication())
                } else {
                    _assistantMessages.value = _assistantMessages.value.map { current ->
                        if (current is AssistantChatItem.EventConfirm && current.id == item.id) {
                            current.copy(confirmed = false)
                        } else {
                            current
                        }
                    }
                    appendAssistant(
                        AssistantChatItem.Text(nextAssistantId(), "Не удалось добавить встречу."),
                    )
                }
            } finally {
                confirmingAssistantEventIds -= item.id
            }
        }
        return true
    }

    private suspend fun handleAssistantIntent(intent: AssistantIntent) {
        when (intent) {
            is AssistantIntent.Help -> {
                appendAssistant(AssistantChatItem.Text(nextAssistantId(), intent.message))
            }
            is AssistantIntent.Clarify, is AssistantIntent.Refuse -> {
                val message = when (intent) {
                    is AssistantIntent.Clarify -> intent.message
                    is AssistantIntent.Refuse -> intent.message
                    else -> ""
                }
                appendAssistant(AssistantChatItem.Text(nextAssistantId(), message))
            }
            is AssistantIntent.CreateEvent -> {
                var draft = intent.draft
                if (draft.notes.startsWith("cal:")) {
                    val hint = draft.notes.removePrefix("cal:")
                    val match = _deviceCalendars.value.firstOrNull {
                        it.displayName.contains(hint, ignoreCase = true)
                    }
                    if (match != null) {
                        draft = draft.copy(calendarId = match.id, notes = "")
                    } else {
                        draft = draft.copy(notes = "")
                    }
                }
                val dayEvents = loadDayEvents(draft.start.toLocalDate())
                val conflicts = AssistantFreeBusy.conflictingEvents(
                    draft.start,
                    draft.end,
                    dayEvents,
                    dayZone,
                )
                appendAssistant(
                    AssistantChatItem.EventConfirm(
                        id = nextAssistantId(),
                        draft = draft,
                        conflictTitles = conflicts.map { it.title.ifBlank { "Без названия" } },
                    ),
                )
            }
            is AssistantIntent.SummarizeMonth -> {
                val start = intent.month.atDay(1)
                val end = intent.month.atEndOfMonth()
                val events = mutableListOf<CalendarEvent>()
                var day = start
                while (!day.isAfter(end)) {
                    events += loadDayEvents(day)
                    day = day.plusDays(1)
                }
                // Reuse week card shape: weekStart=month start, days=all days with events.
                val report = AssistantReports.weekSummary(events, start, dayZone).copy(
                    weekEnd = end,
                    days = (0 until intent.month.lengthOfMonth()).map { offset ->
                        val d = start.plusDays(offset.toLong())
                        WeekSummaryDay(
                            d,
                            events.filter {
                                Instant.ofEpochMilli(it.beginMillis).atZone(dayZone).toLocalDate() == d
                            }.map {
                                com.example.calendar.data.WeekSummaryEvent(
                                    it,
                                    EventCancelled.isCancelledTitle(it.title),
                                )
                            },
                        )
                    },
                )
                appendAssistant(AssistantChatItem.WeekSummary(nextAssistantId(), report))
            }
            is AssistantIntent.SwitchProfile -> {
                val slots = _accountSlots.value
                val needle = intent.query.lowercase(Locale.forLanguageTag("ru"))
                val hit = slots.slots.withIndex().firstOrNull { (idx, slot) ->
                    if (!slot.isConfigured && !slot.isReserved) return@firstOrNull false
                    val name = slot.accountName.orEmpty().lowercase(Locale.forLanguageTag("ru"))
                    name.contains(needle) ||
                        _deviceCalendars.value.any { cal ->
                            slot.eventCalendarIds.contains(cal.id) &&
                                cal.displayName.lowercase(Locale.forLanguageTag("ru")).contains(needle)
                        }
                }
                if (hit == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Не нашёл профиль «${intent.query}».",
                        ),
                    )
                } else {
                    val updated = slots.copy(activeIndex = hit.index)
                    _accountSlots.value = updated
                    accountSlotsPreferences.write(updated)
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Переключил профиль на «${hit.value.accountName ?: intent.query}».",
                        ),
                    )
                }
            }
            is AssistantIntent.CheckFree -> {
                val events = loadDayEvents(intent.date)
                val duration = intent.durationMinutes ?: 60
                val report = AssistantFreeBusy.findSlots(
                    date = intent.date,
                    events = events,
                    zone = dayZone,
                    durationMinutes = duration,
                    afterTime = intent.afterTime,
                )
                val summary = when {
                    intent.durationMinutes == null && report.busy.isEmpty() ->
                        "Свободен весь день ${formatAssistantDay(intent.date)}."
                    intent.durationMinutes == null -> {
                        val busyText = report.busy.joinToString("; ") { event ->
                            val start = Instant.ofEpochMilli(event.beginMillis)
                                .atZone(dayZone).toLocalTime()
                            val end = Instant.ofEpochMilli(event.endMillis)
                                .atZone(dayZone).toLocalTime()
                            "${event.title.ifBlank { "Встреча" }} ${start}–${end}"
                        }
                        "Занятость на ${formatAssistantDay(intent.date)}: $busyText"
                    }
                    report.slots.isEmpty() ->
                        "Нет окна на ${intent.durationMinutes} мин ${formatAssistantDay(intent.date)}."
                    else -> {
                        val slots = report.slots.take(5).joinToString(", ") {
                            AssistantFreeBusy.formatSlot(it)
                        }
                        "Свободные окна (${intent.durationMinutes} мин) ${formatAssistantDay(intent.date)}: $slots"
                    }
                }
                appendAssistant(
                    AssistantChatItem.FreeBusy(nextAssistantId(), report, summary),
                )
            }
            is AssistantIntent.RescheduleEvent -> {
                handleMutateLookup(
                    action = AssistantMutateAction.Reschedule,
                    titleQuery = intent.titleQuery,
                    dayHint = intent.dayHint,
                    newStart = intent.newStart,
                    relativeMinutes = intent.relativeMinutes,
                    newDay = intent.newDay,
                    seriesScope = intent.seriesScope,
                )
            }
            is AssistantIntent.CancelEvent -> {
                handleMutateLookup(
                    action = AssistantMutateAction.Cancel,
                    titleQuery = intent.titleQuery,
                    dayHint = intent.dayHint,
                    seriesScope = intent.seriesScope,
                )
            }
            is AssistantIntent.AmbiguousTime -> {
                pendingAmbiguousTime = intent
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        "В ${intent.hour12} — утра или вечера? Напишите «утра» или «вечера».",
                    ),
                )
            }
            is AssistantIntent.RsvpEvent -> {
                val matches = findEventsForMutate(intent.titleQuery, intent.dayHint)
                when {
                    matches.isEmpty() -> appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Не нашёл встречу для ответа на приглашение.",
                        ),
                    )
                    matches.size > 1 -> appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Нашлось несколько встреч. Уточните название или день и повторите «прими/отклони».",
                        ),
                    )
                    else -> {
                        val event = matches.first()
                        val answer = when (intent.answer) {
                            AssistantRsvpAnswer.Accept -> EventRsvpAnswer.ACCEPTED
                            AssistantRsvpAnswer.Decline -> EventRsvpAnswer.DECLINED
                            AssistantRsvpAnswer.Tentative -> EventRsvpAnswer.TENTATIVE
                        }
                        appendAssistant(
                            AssistantChatItem.RsvpConfirm(
                                id = nextAssistantId(),
                                event = event,
                                answer = answer,
                            ),
                        )
                    }
                }
            }
            is AssistantIntent.NavigateDay -> {
                openMonthAt(intent.date)
                _assistantNavigateDay.tryEmit(intent.date)
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        "Открываю ${formatAssistantDay(intent.date)}.",
                    ),
                )
            }
            is AssistantIntent.SummarizeDay -> {
                val events = loadDayEvents(intent.date)
                val report = AssistantReports.weekSummary(events, intent.date, dayZone).let { full ->
                    full.copy(
                        weekEnd = intent.date,
                        days = full.days.filter { it.date == intent.date }.ifEmpty {
                            listOf(WeekSummaryDay(intent.date, emptyList()))
                        },
                    )
                }
                appendAssistant(AssistantChatItem.WeekSummary(nextAssistantId(), report))
            }
            is AssistantIntent.SummarizeWeek -> {
                val weekStart = currentWeekStart().plusWeeks(intent.weekOffset.toLong())
                val events = loadWeekEvents(weekStart)
                appendAssistant(
                    AssistantChatItem.WeekSummary(
                        nextAssistantId(),
                        AssistantReports.weekSummary(events, weekStart, dayZone),
                    ),
                )
            }
            is AssistantIntent.TimesheetWeek -> {
                val weekStart = currentWeekStart().plusWeeks(intent.weekOffset.toLong())
                val events = loadWeekEvents(weekStart)
                appendAssistant(
                    AssistantChatItem.Timesheet(
                        nextAssistantId(),
                        AssistantReports.timesheet(events, weekStart, dayZone),
                    ),
                )
            }
            is AssistantIntent.TimesheetWeekFiltered -> {
                val weekStart = currentWeekStart().plusWeeks(intent.weekOffset.toLong())
                var events = loadWeekEvents(weekStart)
                for (sub in intent.excludeTitleSubstrings) {
                    events = events.filterNot { it.title.contains(sub, ignoreCase = true) }
                }
                if (!intent.calendarNameHint.isNullOrBlank()) {
                    val hint = intent.calendarNameHint
                    events = events.filter {
                        it.calendarName?.contains(hint, ignoreCase = true) == true
                    }
                }
                appendAssistant(
                    AssistantChatItem.Timesheet(
                        nextAssistantId(),
                        AssistantReports.timesheet(events, weekStart, dayZone),
                    ),
                )
            }
            is AssistantIntent.SuggestSlots -> {
                val events = loadDayEvents(intent.date)
                val report = AssistantFreeBusy.findSlots(
                    date = intent.date,
                    events = events,
                    zone = dayZone,
                    durationMinutes = intent.durationMinutes,
                )
                val top = report.slots.take(intent.count)
                val text = if (top.isEmpty()) {
                    "Нет свободных окон на ${formatAssistantDay(intent.date)}."
                } else {
                    "Варианты (${intent.durationMinutes} мин) ${formatAssistantDay(intent.date)}: " +
                        top.joinToString("; ") { AssistantFreeBusy.formatSlot(it) }
                }
                appendAssistant(AssistantChatItem.FreeBusy(nextAssistantId(), report, text))
            }
            is AssistantIntent.UndoLast -> {
                val snapshot = lastUndoableDelete
                if (snapshot == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Нечего возвращать — нет последнего удаления из чата.",
                        ),
                    )
                } else {
                    val calendarId = snapshot.calendarId
                        ?: _accountSlots.value.active().defaultEventCalendarId
                    if (calendarId == null) {
                        appendAssistant(
                            AssistantChatItem.Text(nextAssistantId(), "Нет календаря для восстановления."),
                        )
                    } else {
                        val start = Instant.ofEpochMilli(snapshot.beginMillis)
                            .atZone(dayZone).toLocalDateTime()
                        val end = Instant.ofEpochMilli(snapshot.endMillis)
                            .atZone(dayZone).toLocalDateTime()
                        val uri = withContext(Dispatchers.IO) {
                            eventWriter.insertEvent(
                                calendarId = calendarId,
                                title = snapshot.title,
                                location = snapshot.location.ifBlank { null },
                                description = snapshot.notes.ifBlank { null },
                                url = null,
                                allDay = snapshot.allDay,
                                start = start,
                                end = end,
                                zone = dayZone,
                                attendees = snapshot.attendees,
                            )
                        }
                        lastUndoableDelete = null
                        appendAssistant(
                            AssistantChatItem.Text(
                                nextAssistantId(),
                                if (uri != null) "Вернул «${snapshot.title}»." else "Не удалось вернуть.",
                            ),
                        )
                        if (uri != null) {
                            selectDate(start.toLocalDate())
                            loadEventsForSelectedDay()
                        }
                    }
                }
            }
            is AssistantIntent.DeleteTask -> {
                reloadTasks(showLoading = false)
                val matches = _tasks.value.filter {
                    !it.done && it.title.contains(intent.query, ignoreCase = true)
                }
                when {
                    matches.isEmpty() -> appendAssistant(
                        AssistantChatItem.Text(nextAssistantId(), "Не нашёл задачу «${intent.query}»."),
                    )
                    matches.size > 1 -> appendAssistant(
                        AssistantChatItem.TaskPick(nextAssistantId(), matches),
                    )
                    else -> {
                        val task = matches.first()
                        val ok = withContext(Dispatchers.IO) { taskRepository.deleteTask(task.eventId) }
                        appendAssistant(
                            AssistantChatItem.Text(
                                nextAssistantId(),
                                if (ok) "Удалил задачу «${task.title}»." else "Не удалось удалить задачу.",
                            ),
                        )
                        if (ok) reloadTasks(showLoading = false)
                    }
                }
            }
            is AssistantIntent.EditTask -> {
                reloadTasks(showLoading = false)
                val matches = _tasks.value.filter {
                    !it.done && it.title.contains(intent.query, ignoreCase = true)
                }
                when {
                    matches.isEmpty() -> appendAssistant(
                        AssistantChatItem.Text(nextAssistantId(), "Не нашёл задачу «${intent.query}»."),
                    )
                    matches.size > 1 -> appendAssistant(
                        AssistantChatItem.TaskPick(nextAssistantId(), matches),
                    )
                    else -> {
                        val task = matches.first()
                        val ok = withContext(Dispatchers.IO) {
                            taskRepository.updateTask(
                                eventId = task.eventId,
                                calendarId = task.calendarId,
                                title = intent.newTitle ?: task.title,
                                date = intent.newDate ?: task.date,
                                notes = task.notes,
                                reminderMinutesBefore = task.reminderMinutesBefore,
                                done = false,
                            )
                        }
                        appendAssistant(
                            AssistantChatItem.Text(
                                nextAssistantId(),
                                if (ok) "Обновил задачу." else "Не удалось обновить задачу.",
                            ),
                        )
                        if (ok) reloadTasks(showLoading = false)
                    }
                }
            }
            is AssistantIntent.EditEvent -> {
                val matches = findEventsForMutate(intent.titleQuery, intent.dayHint)
                when {
                    matches.isEmpty() -> appendAssistant(
                        AssistantChatItem.Text(nextAssistantId(), "Не нашёл встречу «${intent.titleQuery}»."),
                    )
                    matches.size > 1 -> appendAssistant(
                        AssistantChatItem.EventPick(
                            nextAssistantId(),
                            AssistantMutateAction.Reschedule,
                            matches,
                        ),
                    )
                    else -> {
                        val event = matches.first()
                        lastAssistantEventRef = event
                        val start = Instant.ofEpochMilli(event.beginMillis)
                            .atZone(dayZone).toLocalDateTime()
                        val end = Instant.ofEpochMilli(event.endMillis)
                            .atZone(dayZone).toLocalDateTime()
                        val newEnd = intent.newDurationMinutes?.let { start.plusMinutes(it.toLong()) } ?: end
                        val calendarId = event.calendarId
                            ?: _accountSlots.value.active().defaultEventCalendarId
                        if (calendarId == null) {
                            appendAssistant(
                                AssistantChatItem.Text(nextAssistantId(), "Нет календаря для правки."),
                            )
                        } else {
                            val ok = withContext(Dispatchers.IO) {
                                eventWriter.updateEvent(
                                    eventId = event.eventId,
                                    calendarId = calendarId,
                                    title = intent.newTitle ?: event.title,
                                    location = event.location.ifBlank { null },
                                    description = event.notes.ifBlank { null },
                                    url = intent.addUrl ?: null,
                                    allDay = event.allDay,
                                    start = start,
                                    end = newEnd,
                                    zone = dayZone,
                                    attendees = event.attendees,
                                ) >= 0
                            }
                            appendAssistant(
                                AssistantChatItem.Text(
                                    nextAssistantId(),
                                    if (ok) "Обновил «${intent.newTitle ?: event.title}»." else "Не удалось обновить.",
                                ),
                            )
                            if (ok) loadEventsForSelectedDay()
                        }
                    }
                }
            }
            is AssistantIntent.WhenIs -> {
                val found = findUpcomingByTitle(intent.query)
                if (found == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Не нашёл «${intent.query}» в ближайшие дни.",
                        ),
                    )
                } else {
                    appendAssistant(
                        AssistantChatItem.SearchResults(
                            nextAssistantId(),
                            intent.query,
                            listOf(found),
                        ),
                    )
                }
            }
            AssistantIntent.NextEvent -> {
                val next = findNextUpcoming()
                if (next == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Ближайших встреч не видно.",
                        ),
                    )
                } else {
                    appendAssistant(
                        AssistantChatItem.SearchResults(
                            nextAssistantId(),
                            "дальше",
                            listOf(next),
                        ),
                    )
                }
            }
            is AssistantIntent.Search -> {
                val found = withContext(Dispatchers.IO) {
                    val filter = eventListFilter(_visibleCalendarsFilter.value)
                    val hideTaskCalendars = AccountSlots.exchangeTaskWriteCalendarIds(
                        _accountSlots.value,
                        _deviceCalendars.value,
                    )
                    val raw = repository.searchEventsAround(
                        query = intent.query,
                        visibleCalendarIds = filter,
                        zone = dayZone,
                        today = LocalDate.now(dayZone),
                    )
                    val appTaskIds = AppTaskMarker.markedEventIds(
                        getApplication<Application>().contentResolver,
                        raw.map { it.eventId },
                    )
                    val base = raw.filterNot { it.isHiddenExchangeTask(hideTaskCalendars, appTaskIds) }
                    val periodFiltered = if (intent.periodStart != null && intent.periodEnd != null) {
                        base.filter { event ->
                            val d = Instant.ofEpochMilli(event.beginMillis).atZone(dayZone).toLocalDate()
                            !d.isBefore(intent.periodStart) && !d.isAfter(intent.periodEnd)
                        }
                    } else {
                        base
                    }
                    periodFiltered.take(30)
                }
                appendAssistant(
                    AssistantChatItem.SearchResults(nextAssistantId(), intent.query, found),
                )
            }
            is AssistantIntent.ListTasks -> {
                reloadTasks(showLoading = false)
                val today = LocalDate.now(dayZone)
                val open = _tasks.value.filterNot { it.done }
                val filtered = when (intent.filter) {
                    AssistantTaskFilter.All -> open
                    AssistantTaskFilter.Today -> open.filter {
                        it.date == today || it.date.isBefore(today)
                    }
                    AssistantTaskFilter.Tomorrow -> open.filter {
                        it.date == today.plusDays(1)
                    }
                    AssistantTaskFilter.Overdue -> open.filter { it.date.isBefore(today) }
                }
                appendAssistant(
                    AssistantChatItem.TaskResults(
                        nextAssistantId(),
                        filtered,
                        today,
                        filter = intent.filter,
                    ),
                )
            }
            is AssistantIntent.CreateTask -> {
                val calendarId = AccountSlots.preferredWriteTaskCalendarId(
                    _accountSlots.value,
                    _deviceCalendars.value,
                )
                if (calendarId == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Календарь задач не найден. Создайте Tasks/Задачи в Outlook и дождитесь синхронизации — без этого писать некуда.",
                            followUps = listOf("Открой настройки", "Открой задачи"),
                        ),
                    )
                    return
                }
                val eventId = withContext(Dispatchers.IO) {
                    taskRepository.insertTask(
                        calendarId = calendarId,
                        title = intent.title,
                        date = intent.date,
                        notes = "",
                        reminderMinutesBefore = emptyList(),
                    )
                }
                if (eventId != null) {
                    reloadTasks(showLoading = false)
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Задача «${intent.title}» добавлена на ${intent.date}.",
                        ),
                    )
                } else {
                    appendAssistant(
                        AssistantChatItem.Text(nextAssistantId(), "Не удалось создать задачу."),
                    )
                }
            }
            is AssistantIntent.CompleteTask -> {
                reloadTasks(showLoading = false)
                val matches = _tasks.value.filter {
                    !it.done && it.title.contains(intent.query, ignoreCase = true)
                }
                when {
                    matches.isEmpty() -> {
                        appendAssistant(
                            AssistantChatItem.Text(
                                nextAssistantId(),
                                "Не нашёл открытую задачу «${intent.query}».",
                            ),
                        )
                    }
                    matches.size > 1 -> {
                        appendAssistant(
                            AssistantChatItem.TaskPick(
                                id = nextAssistantId(),
                                candidates = matches,
                            ),
                        )
                    }
                    else -> completeAssistantTask(matches.first())
                }
            }
            is AssistantIntent.CreateTasks -> {
                val calendarId = AccountSlots.preferredWriteTaskCalendarId(
                    _accountSlots.value,
                    _deviceCalendars.value,
                )
                if (calendarId == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Календарь задач не найден. Создайте Tasks/Задачи в Outlook и дождитесь синхронизации — без этого писать некуда.",
                        ),
                    )
                    return
                }
                var okCount = 0
                for (title in intent.titles) {
                    val eventId = withContext(Dispatchers.IO) {
                        taskRepository.insertTask(
                            calendarId = calendarId,
                            title = title,
                            date = intent.date,
                            notes = "",
                            reminderMinutesBefore = emptyList(),
                        )
                    }
                    if (eventId != null) okCount++
                }
                reloadTasks(showLoading = false)
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        "Добавил задач: $okCount из ${intent.titles.size} на ${intent.date}.",
                        followUps = listOf("Открой задачи", "Задачи на сегодня"),
                    ),
                )
            }
            is AssistantIntent.ReopenTask -> {
                reloadTasks(showLoading = false)
                val matches = _tasks.value.filter {
                    it.done && it.title.contains(intent.query, ignoreCase = true)
                }
                when {
                    matches.isEmpty() -> appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Не нашёл закрытую задачу «${intent.query}».",
                        ),
                    )
                    matches.size > 1 -> appendAssistant(
                        AssistantChatItem.TaskPick(nextAssistantId(), matches),
                    )
                    else -> {
                        val task = matches.first()
                        val ok = withContext(Dispatchers.IO) {
                            taskRepository.setTaskDone(task.eventId, false)
                        }
                        if (ok) reloadTasks(showLoading = false)
                        appendAssistant(
                            AssistantChatItem.Text(
                                nextAssistantId(),
                                if (ok) "Открыл снова «${task.title}»." else "Не удалось открыть задачу.",
                            ),
                        )
                    }
                }
            }
            is AssistantIntent.NavigateTab -> {
                _assistantNavigateSection.tryEmit(intent.tab)
                val label = when (intent.tab) {
                    "tasks" -> "задачи"
                    "settings" -> "настройки"
                    "profiles" -> "профили"
                    else -> intent.tab
                }
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        "Открываю $label.",
                        followUps = listOf("Задачи на сегодня", "Сводка недели"),
                    ),
                )
            }
            is AssistantIntent.JoinCall -> {
                val event = if (intent.titleQuery.isBlank()) {
                    lastAssistantEventRef ?: findNextUpcoming()
                } else {
                    findUpcomingByTitle(intent.titleQuery)
                }
                if (event == null) {
                    appendAssistant(
                        AssistantChatItem.Text(nextAssistantId(), "Не нашёл встречу со ссылкой."),
                    )
                } else {
                    val url = EventConferenceLinks.joinUrl(event.location, event.notes).orEmpty()
                    if (url.isBlank()) {
                        appendAssistant(
                            AssistantChatItem.Text(
                                nextAssistantId(),
                                "У «${event.title}» нет ссылки на звонок.",
                            ),
                        )
                    } else {
                        _assistantOpenUrl.tryEmit(url)
                        appendAssistant(
                            AssistantChatItem.Text(
                                nextAssistantId(),
                                "Открываю ссылку для «${event.title}».",
                            ),
                        )
                    }
                }
            }
            is AssistantIntent.CopyEvent -> {
                val day = intent.dayHint ?: LocalDate.now(dayZone).minusDays(1)
                val events = loadDayEvents(day)
                val match = if (intent.titleQuery.isBlank()) {
                    events.maxByOrNull { it.endMillis - it.beginMillis }
                } else {
                    events.firstOrNull {
                        it.title.contains(intent.titleQuery, ignoreCase = true)
                    }
                }
                if (match == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Не нашёл событие для копирования на ${formatAssistantDay(day)}.",
                        ),
                    )
                } else {
                    val start = Instant.ofEpochMilli(match.beginMillis).atZone(dayZone).toLocalDateTime()
                    val end = Instant.ofEpochMilli(match.endMillis).atZone(dayZone).toLocalDateTime()
                    val today = LocalDate.now(dayZone)
                    val duration = java.time.Duration.between(start, end)
                    val draft = EventFormDraft(
                        title = match.title,
                        location = match.location,
                        notes = match.notes,
                        url = "",
                        allDay = match.allDay,
                        start = if (match.allDay) today.atStartOfDay() else today.atTime(start.toLocalTime()),
                        end = if (match.allDay) {
                            today.plusDays(1).atStartOfDay()
                        } else {
                            today.atTime(start.toLocalTime()).plus(duration)
                        },
                        calendarId = match.calendarId
                            ?: _accountSlots.value.active().defaultEventCalendarId,
                        attendees = match.attendees,
                    )
                    appendAssistant(
                        AssistantChatItem.EventConfirm(
                            nextAssistantId(),
                            draft,
                            conflictTitles = emptyList(),
                        ),
                    )
                }
            }
            is AssistantIntent.ExportTimesheet -> {
                val weekStart = currentWeekStart().plusWeeks(intent.weekOffset.toLong())
                val events = loadWeekEvents(weekStart)
                val report = AssistantReports.timesheet(events, weekStart, dayZone)
                val csv = buildString {
                    appendLine("title,minutes")
                    for (row in report.byTitle) {
                        appendLine("${row.title.replace(',', ' ')},${row.minutes}")
                    }
                    appendLine()
                    appendLine("date,minutes")
                    for (day in report.byDay) {
                        appendLine("${day.date},${day.minutes}")
                    }
                }
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        "Таймшит (CSV, скопируйте):\n$csv",
                        followUps = listOf("Таймшит за прошлую неделю", "Сводка недели"),
                    ),
                )
                appendAssistant(AssistantChatItem.Timesheet(nextAssistantId(), report))
            }
            AssistantIntent.ClearChat -> {
                _assistantMessages.value = emptyList()
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        "Чат очищен.",
                        followUps = listOf("Сводка недели", "Задачи на сегодня", "Что дальше?"),
                    ),
                )
            }
        }
    }

    fun pickAssistantTask(item: AssistantChatItem.TaskPick, task: CalendarTask) {
        viewModelScope.launch {
            completeAssistantTask(task)
        }
    }

    private suspend fun completeAssistantTask(task: CalendarTask) {
        val ok = withContext(Dispatchers.IO) {
            taskRepository.setTaskDone(task.eventId, true)
        }
        if (ok) {
            reloadTasks(showLoading = false)
            appendAssistant(
                AssistantChatItem.Text(
                    nextAssistantId(),
                    "Готово: «${task.title}» отмечена выполненной.",
                ),
            )
        } else {
            appendAssistant(
                AssistantChatItem.Text(nextAssistantId(), "Не удалось отметить задачу."),
            )
        }
    }

    private suspend fun findUpcomingByTitle(query: String): CalendarEvent? {
        val needle = query.lowercase(Locale.forLanguageTag("ru"))
        val nowMillis = System.currentTimeMillis()
        val today = LocalDate.now(dayZone)
        for (offset in 0..21) {
            val day = today.plusDays(offset.toLong())
            val hit = loadDayEvents(day)
                .filter {
                    !EventCancelled.isCancelledTitle(it.title) &&
                        it.title.lowercase(Locale.forLanguageTag("ru")).contains(needle) &&
                        it.endMillis >= nowMillis
                }
                .minByOrNull { it.beginMillis }
            if (hit != null) return hit
        }
        return null
    }

    private suspend fun findNextUpcoming(): CalendarEvent? {
        val nowMillis = System.currentTimeMillis()
        val today = LocalDate.now(dayZone)
        for (offset in 0..14) {
            val day = today.plusDays(offset.toLong())
            val hit = loadDayEvents(day)
                .filter {
                    !it.allDay &&
                        !EventCancelled.isCancelledTitle(it.title) &&
                        it.beginMillis >= nowMillis
                }
                .minByOrNull { it.beginMillis }
            if (hit != null) return hit
        }
        return null
    }

    private suspend fun handleMutateLookup(
        action: AssistantMutateAction,
        titleQuery: String,
        dayHint: LocalDate?,
        newStart: LocalDateTime? = null,
        relativeMinutes: Long? = null,
        newDay: LocalDate? = null,
        seriesScope: AssistantSeriesScope? = null,
    ) {
        val matches = findEventsForMutate(titleQuery, dayHint)
        when {
            matches.isEmpty() -> {
                appendAssistant(
                    AssistantChatItem.Text(
                        nextAssistantId(),
                        if (titleQuery.isBlank()) {
                            "Не нашёл встречу на этот день."
                        } else {
                            "Не нашёл встречу «$titleQuery»."
                        },
                    ),
                )
            }
            matches.size > 1 -> {
                appendAssistant(
                    AssistantChatItem.EventPick(
                        id = nextAssistantId(),
                        action = action,
                        candidates = matches,
                        newStart = newStart,
                        relativeMinutes = relativeMinutes,
                        newDay = newDay,
                        seriesScope = seriesScope,
                    ),
                )
            }
            matches.first().isRecurring && seriesScope == null -> {
                appendAssistant(
                    AssistantChatItem.SeriesScopePick(
                        id = nextAssistantId(),
                        action = action,
                        event = matches.first(),
                        newStart = newStart,
                        relativeMinutes = relativeMinutes,
                        newDay = newDay,
                    ),
                )
            }
            action == AssistantMutateAction.Cancel -> {
                appendAssistant(
                    AssistantChatItem.MutateConfirm(
                        id = nextAssistantId(),
                        action = AssistantMutateAction.Cancel,
                        event = matches.first(),
                        seriesScope = seriesScope ?: AssistantSeriesScope.ThisOnly,
                    ),
                )
            }
            else -> {
                val event = matches.first()
                val resolved = resolveRescheduleTimes(event, newStart, relativeMinutes, newDay)
                if (resolved == null) {
                    appendAssistant(
                        AssistantChatItem.Text(
                            nextAssistantId(),
                            "Укажите новое время: «перенеси … на 13:30» или «на час позже».",
                        ),
                    )
                } else {
                    appendAssistant(
                        AssistantChatItem.MutateConfirm(
                            id = nextAssistantId(),
                            action = AssistantMutateAction.Reschedule,
                            event = event,
                            newStart = resolved.first,
                            newEnd = resolved.second,
                            seriesScope = seriesScope ?: AssistantSeriesScope.ThisOnly,
                        ),
                    )
                }
            }
        }
    }

    fun pickAssistantSeriesScope(
        item: AssistantChatItem.SeriesScopePick,
        scope: AssistantSeriesScope,
    ) {
        viewModelScope.launch {
            when (item.action) {
                AssistantMutateAction.Cancel -> {
                    appendAssistant(
                        AssistantChatItem.MutateConfirm(
                            id = nextAssistantId(),
                            action = AssistantMutateAction.Cancel,
                            event = item.event,
                            seriesScope = scope,
                        ),
                    )
                }
                AssistantMutateAction.Reschedule -> {
                    val resolved = resolveRescheduleTimes(
                        item.event, item.newStart, item.relativeMinutes, item.newDay,
                    )
                    if (resolved == null) {
                        appendAssistant(
                            AssistantChatItem.Text(
                                nextAssistantId(),
                                "Укажите новое время для переноса.",
                            ),
                        )
                    } else {
                        appendAssistant(
                            AssistantChatItem.MutateConfirm(
                                id = nextAssistantId(),
                                action = AssistantMutateAction.Reschedule,
                                event = item.event,
                                newStart = resolved.first,
                                newEnd = resolved.second,
                                seriesScope = scope,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun confirmAssistantRsvp(item: AssistantChatItem.RsvpConfirm): Boolean {
        val latest = _assistantMessages.value
            .filterIsInstance<AssistantChatItem.RsvpConfirm>()
            .firstOrNull { it.id == item.id }
            ?: return false
        if (latest.confirmed) return true
        _assistantMessages.value = _assistantMessages.value.map { current ->
            if (current is AssistantChatItem.RsvpConfirm && current.id == item.id) {
                current.copy(confirmed = true)
            } else {
                current
            }
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                eventWriter.updateSelfAttendeeStatus(latest.event.eventId, latest.answer)
            }
            if (!ok) {
                _assistantMessages.value = _assistantMessages.value.map { current ->
                    if (current is AssistantChatItem.RsvpConfirm && current.id == item.id) {
                        current.copy(confirmed = false)
                    } else {
                        current
                    }
                }
                appendAssistant(
                    AssistantChatItem.Text(nextAssistantId(), "Не удалось сохранить ответ RSVP."),
                )
            } else {
                loadEventsForSelectedDay()
            }
        }
        return true
    }

    private suspend fun findEventsForMutate(
        titleQuery: String,
        dayHint: LocalDate?,
    ): List<CalendarEvent> {
        val days = if (dayHint != null) {
            listOf(dayHint)
        } else {
            val today = LocalDate.now(dayZone)
            (-1..14).map { today.plusDays(it.toLong()) }
        }
        val needle = titleQuery.trim().lowercase(Locale.forLanguageTag("ru"))
        val found = mutableListOf<CalendarEvent>()
        for (day in days) {
            for (event in loadDayEvents(day)) {
                if (EventCancelled.isCancelledTitle(event.title)) continue
                if (needle.isBlank()) {
                    found += event
                    continue
                }
                if (event.title.lowercase(Locale.forLanguageTag("ru")).contains(needle)) {
                    found += event
                }
            }
        }
        return found.distinctBy { it.eventId to it.beginMillis }
            .sortedBy { it.beginMillis }
            .take(12)
    }

    private fun resolveRescheduleTimes(
        event: CalendarEvent,
        newStart: LocalDateTime?,
        relativeMinutes: Long?,
        newDay: LocalDate?,
    ): Pair<LocalDateTime, LocalDateTime>? {
        val oldStart = Instant.ofEpochMilli(event.beginMillis).atZone(dayZone).toLocalDateTime()
        val oldEnd = Instant.ofEpochMilli(event.endMillis).atZone(dayZone).toLocalDateTime()
        val duration = Duration.between(oldStart, oldEnd)
        return when {
            relativeMinutes != null -> {
                val start = oldStart.plusMinutes(relativeMinutes)
                start to start.plus(duration)
            }
            newStart != null -> newStart to newStart.plus(duration)
            newDay != null -> {
                val start = newDay.atTime(oldStart.toLocalTime())
                start to start.plus(duration)
            }
            else -> null
        }
    }

    private fun formatAssistantDay(date: LocalDate): String {
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))
        return date.format(fmt)
    }

    private suspend fun loadDayEvents(day: LocalDate): List<CalendarEvent> =
        withContext(Dispatchers.IO) {
            val filter = eventListFilter(_visibleCalendarsFilter.value)
            val hideTaskCalendars = AccountSlots.exchangeTaskWriteCalendarIds(
                _accountSlots.value,
                _deviceCalendars.value,
            )
            val raw = repository.queryEventsForDay(
                date = day,
                zone = dayZone,
                visibleCalendarIds = filter,
            ).events
            val appTaskIds = AppTaskMarker.markedEventIds(
                getApplication<Application>().contentResolver,
                raw.map { it.eventId },
            )
            raw.filterNot { it.isHiddenExchangeTask(hideTaskCalendars, appTaskIds) }
        }

    private suspend fun loadWeekEvents(weekStart: LocalDate): List<CalendarEvent> {
        val all = mutableListOf<CalendarEvent>()
        for (offset in 0..6) {
            all += loadDayEvents(weekStart.plusDays(offset.toLong()))
        }
        return all
    }

    private fun currentWeekStart(): LocalDate {
        val today = LocalDate.now(dayZone)
        val weekFields = WeekFields.of(Locale.forLanguageTag("ru"))
        return today.with(weekFields.dayOfWeek(), 1)
    }

    private fun nextAssistantId(): Long {
        assistantMessageSeq += 1
        return assistantMessageSeq
    }

    private fun appendAssistant(item: AssistantChatItem) {
        _assistantMessages.value = _assistantMessages.value + item
    }

    fun readVisibleCalendarsFilter(): Set<Long>? = _visibleCalendarsFilter.value

    fun startWatchingDateChanges() {
        if (dateChangeReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                refreshToday()
            }
        }
        dateChangeReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        getApplication<Application>().registerReceiver(
            receiver,
            filter,
            Context.RECEIVER_NOT_EXPORTED,
        )
        refreshToday()
    }

    fun startWatchingCalendarChanges() {
        if (calendarObserver != null) return
        val observer = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                scheduleReloadFromProvider()
            }
        }
        calendarObserver = observer
        val resolver = getApplication<Application>().contentResolver
        resolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, observer)
        resolver.registerContentObserver(CalendarContract.Instances.CONTENT_URI, true, observer)
    }

    private fun scheduleReloadFromProvider() {
        val now = SystemClock.elapsedRealtime()
        if (now < observerReloadDeferredUntil) {
            if (calendarReloadScheduled) return
            calendarReloadScheduled = true
            mainHandler.postDelayed({
                calendarReloadScheduled = false
                scheduleReloadFromProvider()
            }, observerReloadDeferredUntil - now)
            return
        }
        if (calendarReloadScheduled) return
        calendarReloadScheduled = true
        mainHandler.postDelayed({
            calendarReloadScheduled = false
            loadEventsForSelectedDay()
            loadTasks()
        }, 450)
    }

    override fun onCleared() {
        calendarObserver?.let { observer ->
            getApplication<Application>().contentResolver.unregisterContentObserver(observer)
        }
        calendarObserver = null
        dateChangeReceiver?.let { receiver ->
            runCatching { getApplication<Application>().unregisterReceiver(receiver) }
        }
        dateChangeReceiver = null
        super.onCleared()
    }

    companion object {
        private const val TAG = "CalendarViewModel"
        private const val DEVICE_CALENDARS_QUERY_TIMEOUT_MS = 10_000L
        private const val EVENT_SEARCH_DEBOUNCE_MS = 250L
        private const val EVENT_SEARCH_RESULT_LIMIT = 150
    }
}
