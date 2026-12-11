package com.babytrackr.analytics.controller.model.response

import com.babytrackr.analytics.domain.enums.DiaperType
import java.time.Instant

data class LastDiaperData(
    val diaperType: DiaperType,
    val timestamp: Instant,
)