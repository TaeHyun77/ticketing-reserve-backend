package com.example.reserve.performance.dto

import com.example.reserve.performance.Performance
import java.time.LocalDateTime

data class PerformanceRequest(
    val type: String,

    val title: String,

    val duration: Int,

    val price: Long,

    val openAt: LocalDateTime
) {
    fun toEntity(): Performance {
        return Performance(
            type = this.type,
            title = this.title,
            duration = this.duration,
            price = this.price,
            openAt = this.openAt
        )
    }
}