package com.example.reserve.queue

import com.example.reserve.config.Loggable
import com.example.reserve.performanceSchedule.repository.PerformanceScheduleRepository
import com.example.reserve.reserveException.ErrorCode
import com.example.reserve.reserveException.ReserveException
import io.jsonwebtoken.Claims
import io.jsonwebtoken.ExpiredJwtException
import io.jsonwebtoken.JwtException
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import javax.crypto.SecretKey

// 대기열 서버가 발급한 입장 토큰을 검사해, 대기열을 거치지 않은 좌석 조회와 선점을 막는다
@Component
class QueueTokenValidator(
    @Value("\${queue.token.secret}") secret: String,
    private val performanceScheduleRepository: PerformanceScheduleRepository
) : Loggable {

    companion object {
        const val QUEUE_TOKEN_HEADER = "X-Queue-Token"
        private const val QUEUE_TYPE_CLAIM = "queueType"
    }

    // 대기열 서버와 같은 키여야 한다. 32바이트보다 짧으면 예외가 발생해 서버가 시작되지 않는다
    private val secretKey: SecretKey = Keys.hmacShaKeyFor(secret.toByteArray(StandardCharsets.UTF_8))

    // 로그인을 다시 하면 되는 401과 구분되도록, 대기열을 다시 거쳐야 하는 경우는 모두 403으로 거절한다
    fun validate(token: String?, username: String, performanceScheduleId: Long) {
        val claims = parse(token, username)
        val performanceId = performanceScheduleRepository.findPerformanceId(performanceScheduleId)

        // 만료 시각이 없는 토큰은 한 번 받으면 계속 쓸 수 있으므로 함께 거절한다
        if (claims.expiration == null
            || claims.subject != username
            || performanceId == null
            || claims[QUEUE_TYPE_CLAIM] != "performance_$performanceId"
        ) {
            reject(username, "사용자나 공연이 다름, performanceScheduleId=$performanceScheduleId")
        }
    }

    private fun parse(token: String?, username: String): Claims {
        if (token.isNullOrBlank()) {
            reject(username, "토큰 없음")
        }

        return try {
            Jwts.parser().verifyWith(secretKey).build().parseSignedClaims(token).payload
        } catch (e: ExpiredJwtException) {
            log.info { "입장 토큰 만료 username=$username" }
            throw ReserveException(HttpStatus.FORBIDDEN, ErrorCode.EXPIRED_QUEUE_TOKEN, cause = e)
        } catch (e: JwtException) {
            reject(username, e.javaClass.simpleName, e)
        }
    }

    private fun reject(username: String, reason: String, cause: Throwable? = null): Nothing {
        log.warn { "입장 토큰 거절 username=$username, reason=$reason" }
        throw ReserveException(HttpStatus.FORBIDDEN, ErrorCode.INVALID_QUEUE_TOKEN, cause = cause)
    }
}
