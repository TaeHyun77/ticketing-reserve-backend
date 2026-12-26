package com.example.reserve.performance.dto

import com.example.reserve.performance.Performance
import java.time.ZoneId

// 대기열 서버가 오픈 전 등록을 막는 데 사용하는 공연별 오픈 시각
data class PerformanceOpenTimeResponse(
    val performanceId: Long,

    // 서버마다 시간대가 달라도 같은 시각이 되도록 epoch 밀리초로 보낸다. 제한이 없는 공연은 null
    val openAtMs: Long?
) {
    companion object {
        fun from(performance: Performance): PerformanceOpenTimeResponse {
            return PerformanceOpenTimeResponse(
                performanceId = performance.id!!,
                openAtMs = performance.openAt?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
            )
        }
    }
}
