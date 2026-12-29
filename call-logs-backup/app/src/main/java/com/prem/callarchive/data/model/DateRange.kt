package com.prem.callarchive.data.model

import java.util.concurrent.TimeUnit

data class DateRange(val fromMs: Long, val toMs: Long) {
    companion object {
        val ALL = DateRange(0L, Long.MAX_VALUE)

        fun last(days: Int, nowMs: Long = System.currentTimeMillis()): DateRange =
            DateRange(fromMs = (nowMs - TimeUnit.DAYS.toMillis(days.toLong())).coerceAtLeast(0L), toMs = nowMs)
    }
}
