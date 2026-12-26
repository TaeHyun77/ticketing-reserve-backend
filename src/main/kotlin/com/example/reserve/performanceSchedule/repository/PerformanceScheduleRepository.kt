package com.example.reserve.performanceSchedule.repository

import com.example.reserve.performanceSchedule.PerformanceSchedule
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface PerformanceScheduleRepository: JpaRepository<PerformanceSchedule, Long>, PerformanceScheduleRepositoryCustom {

    @Query("SELECT ps.performance.id FROM PerformanceSchedule ps WHERE ps.id = :performanceScheduleId")
    fun findPerformanceId(performanceScheduleId: Long): Long?
}