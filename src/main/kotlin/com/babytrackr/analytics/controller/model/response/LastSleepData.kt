package com.babytrackr.analytics.controller.model.response

import java.time.Instant

data class SleepSessionData(
    val sleepDurationMinutes: Int,
    val startTime: Instant,
    val endTime: Instant,
)