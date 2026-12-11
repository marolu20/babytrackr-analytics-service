package com.babytrackr.analytics.controller.model.response

import java.time.Instant

data class LastFeedingData(
    val feedingAmountOz: Double,
    val timestamp: Instant,
)