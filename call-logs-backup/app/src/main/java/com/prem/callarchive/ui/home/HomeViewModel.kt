package com.prem.callarchive.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.prem.callarchive.data.db.CallLogDao
import com.prem.callarchive.data.db.CallLogEntity
import com.prem.callarchive.data.device.CallLogReader
import com.prem.callarchive.data.model.CallFilter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

sealed interface HomeItem {
    data class Header(val label: String) : HomeItem
    data class Entry(val call: CallLogEntity) : HomeItem
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val dao: CallLogDao,
    private val reader: CallLogReader
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(CallFilter.ALL)
    val filter: StateFlow<CallFilter> = _filter.asStateFlow()

    val possibleDuplicateIds: StateFlow<Set<Long>> = dao.possibleDuplicateIds()
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    @OptIn(ExperimentalCoroutinesApi::class)
    val items: Flow<PagingData<HomeItem>> = combine(_query, _filter) { q, f -> q to f }
        .flatMapLatest { (q, f) ->
            val trimmed = q.trim()
            Pager(PagingConfig(pageSize = 40, enablePlaceholders = false)) {
                when {
                    trimmed.isEmpty() -> dao.paged(f)
                    isDigitQuery(trimmed) -> dao.searchDigits(trimmed.filter { it.isDigit() }, f)
                    else -> dao.search(toFtsQuery(trimmed), f)
                }
            }.flow
        }
        .map { pagingData ->
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            pagingData
                .map { HomeItem.Entry(it) }
                .insertSeparators { before: HomeItem.Entry?, after: HomeItem.Entry? ->
                    if (after == null) return@insertSeparators null
                    val afterLabel = dateBucket(after.call.timestampMs, today, zone)
                    val beforeLabel = before?.let { dateBucket(it.call.timestampMs, today, zone) }
                    if (beforeLabel != afterLabel) HomeItem.Header(afterLabel) else null
                }
        }
        .cachedIn(viewModelScope)

    fun onQuery(q: String) {
        _query.value = q
    }

    fun onFilter(f: CallFilter) {
        _filter.value = f
    }

    fun refreshFromDevice() {
        viewModelScope.launch {
            runCatching { reader.ingest() }
        }
    }

    companion object {
        private val MONTH_YEAR = DateTimeFormatter.ofPattern("MMMM yyyy")

        private fun isDigitQuery(q: String): Boolean {
            val digits = q.count { it.isDigit() }
            return digits > 0 && q.all { it.isDigit() || it in "+- ()" }
        }

        private fun toFtsQuery(q: String): String =
            q.split(Regex("\\s+"))
                .map { it.replace("\"", "").trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ") { "$it*" }

        private fun dateBucket(timestampMs: Long, today: LocalDate, zone: ZoneId): String {
            val date = Instant.ofEpochMilli(timestampMs).atZone(zone).toLocalDate()
            return when (date) {
                today -> "Today"
                today.minusDays(1) -> "Yesterday"
                else -> date.format(MONTH_YEAR)
            }
        }
    }
}
