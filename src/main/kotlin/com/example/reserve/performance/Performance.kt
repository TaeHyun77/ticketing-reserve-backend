package com.example.reserve.performance

import com.example.reserve.BaseTime
import com.example.reserve.performanceSchedule.PerformanceSchedule
import com.example.reserve.reserveException.ErrorCode
import com.example.reserve.reserveException.ReserveException
import jakarta.persistence.*
import org.springframework.http.HttpStatus
import java.time.LocalDateTime

@Entity
class Performance(

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "performance_id")
    val id: Long? = null,

    val type: String,

    val title: String,

    val duration: Int,

    var price: Long,

    // 예매를 시작하는 시각. 이 값이 생기기 전에 만든 공연은 null이며 제한 없이 예매할 수 있다
    val openAt: LocalDateTime? = null,

    @OneToMany(mappedBy = "performance", cascade = [CascadeType.ALL], orphanRemoval = true)
    val performanceScheduleList: List<PerformanceSchedule> = ArrayList()
): BaseTime() {

    fun validateOpen() {
        if (openAt != null && LocalDateTime.now().isBefore(openAt)) {
            throw ReserveException(HttpStatus.CONFLICT, ErrorCode.RESERVATION_NOT_OPEN)
        }
    }
}
