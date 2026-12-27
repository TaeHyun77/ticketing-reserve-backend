package com.example.reserve.performance

import com.example.reserve.performance.dto.PerformanceOpenTimeResponse
import com.example.reserve.performance.dto.PerformanceRequest
import com.example.reserve.performance.dto.PerformanceResponse
import com.example.reserve.performance.repository.PerformanceRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class PerformanceService(
    private val performanceRepository: PerformanceRepository,
) {

    // 공연 생성
    @Transactional
    fun createPerformance(performanceRequest: PerformanceRequest) {
        performanceRepository.save(performanceRequest.toEntity())
    }

    // 공연별 예매 오픈 시각 반환
    fun getOpenTimes(): List<PerformanceOpenTimeResponse> {
        return performanceRepository.findAll().map(PerformanceOpenTimeResponse::from)
    }
}