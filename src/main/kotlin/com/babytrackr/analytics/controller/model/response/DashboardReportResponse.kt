package com.babytrackr.analytics.controller.model.response

import com.babytrackr.analytics.controller.model.DiaperData
import com.babytrackr.analytics.controller.model.FeedData
import com.babytrackr.analytics.controller.model.SleepData
import java.time.Instant
import java.time.LocalDate

class DashboardReportResponse(
    val date: LocalDate,
    val feed: FeedData,
    val sleep: SleepData,
    val diaper: DiaperData,
    val recentActivity: List<RecentActivitySummary>,
    val lastFeedingData: LastFeedingData? = null,
    val lastSleepData: SleepSessionData? = null,
    val lastDiaperData: LastDiaperData? = null,
    val longestSleep: SleepSessionData? = null,
    val allTimeSleepRecord: SleepSessionData? = null,
)

data class RecentActivitySummary(
    val eventType: String,
    val timestamp: Instant,
    val summary: String
)
