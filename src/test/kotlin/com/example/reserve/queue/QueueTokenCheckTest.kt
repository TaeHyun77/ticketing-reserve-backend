package com.example.reserve.queue

import com.example.reserve.jwt.JwtUtil
import com.example.reserve.queue.QueueTokenValidator.Companion.QUEUE_TOKEN_HEADER
import com.example.reserve.reserveException.ErrorCode
import com.example.reserve.seat.SeatStatus
import com.example.reserve.support.IntegrationTestSupport
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import java.util.Date

/**
 * 입장 토큰 검사 검증 ( 대기열을 거치지 않은 좌석 조회와 선점 차단 )
 * 로그인 필터를 거친 상태 코드까지 봐야 하므로 실제 HTTP 응답으로 확인
 */
// @SpringBootTest를 다시 선언하면 상위 클래스의 properties가 적용되지 않아 함께 적는다
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "management.health.mail.enabled=false",
        "email.outbox.scheduler.enabled=false",
        "queue.token.secret=${IntegrationTestSupport.QUEUE_TOKEN_SECRET}",
    ],
)
class QueueTokenCheckTest : IntegrationTestSupport() {

    @Autowired private lateinit var restTemplate: TestRestTemplate
    @Autowired private lateinit var jwtUtil: JwtUtil

    private var scheduleId = 0L
    private var performanceId = 0L

    @BeforeEach
    fun setUp() {
        saveMember("user1")
        saveMember("user2")
        scheduleId = saveScheduleWithSeats(seatNumbers = listOf("A1", "A2"))
        performanceId = performanceRepository.findAll().single().id!!
    }

    @Test
    @DisplayName("본인이 이 공연에 입장한 토큰 - 좌석 조회와 선점 성공")
    fun `유효한 입장 토큰`() {
        val token = queueToken()

        assertThat(getSeats(token).statusCode).isEqualTo(HttpStatus.OK)
        assertThat(getSeats(token, zone = "A").statusCode).isEqualTo(HttpStatus.OK)
        assertThat(hold(token).statusCode).isEqualTo(HttpStatus.OK)
        assertThat(seatStatusOf(scheduleId, "A1")).isEqualTo(SeatStatus.HELD)
    }

    @Test
    @DisplayName("대기열을 통과하지 않은 토큰 - 403 응답, 좌석은 그대로 비어 있음")
    fun `잘못된 입장 토큰`() {
        val invalidTokens = mapOf(
            "토큰 없음" to null,
            "빈 토큰" to "",
            "예전 형식" to "a".repeat(43),
            "다른 키로 서명" to queueToken(secret = "another-queue-token-secret-at-least-32-bytes"),
            "서명 없음" to Jwts.builder().subject("user1").claim("queueType", "performance_$performanceId")
                .expiration(Date(System.currentTimeMillis() + 60_000)).compact(),
            "만료 시각 없음" to queueToken(ttlMs = null),
            "다른 사용자" to queueToken(username = "user2"),
            "다른 공연" to queueToken(queueType = "performance_${performanceId + 1}"),
            "공연 ID가 없는 이름" to queueToken(queueType = "reserve_$scheduleId"),
        )

        invalidTokens.forEach { (case, token) -> assertAllRejected(case, token, ErrorCode.INVALID_QUEUE_TOKEN) }
        assertAllRejected("만료", queueToken(ttlMs = -1_000), ErrorCode.EXPIRED_QUEUE_TOKEN)

        assertThat(seatStatusOf(scheduleId, "A1")).isEqualTo(SeatStatus.FREE)
    }

    @Test
    @DisplayName("없는 회차 - 이름을 맞춘 토큰으로도 403 응답")
    fun `없는 회차`() {
        val rejected = request(HttpMethod.GET, "/reserve/seat/get/list/${scheduleId + 1}", queueToken(queueType = "performance_null"))

        assertThat(rejected.statusCode).isEqualTo(HttpStatus.FORBIDDEN)
    }

    @Test
    @DisplayName("로그인하지 않음 - 입장 토큰이 있어도 401 응답")
    fun `로그인 없음`() {
        val token = queueToken()

        assertThat(getSeats(token, login = false).statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
        assertThat(getSeats(token, zone = "A", login = false).statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
        assertThat(hold(token, login = false).statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    @DisplayName("선점한 뒤의 요청 - 결제 중 입장 시간이 끝나도 진행할 수 있도록 입장 토큰 없이 성공")
    fun `선점 이후 요청`() {
        hold(queueToken(), "A1", "A2")

        assertThat(request(HttpMethod.POST, "/reserve/release", body = seats("A2")).statusCode).isEqualTo(HttpStatus.NO_CONTENT)
        assertThat(seatStatusOf(scheduleId, "A2")).isEqualTo(SeatStatus.FREE)

        val payment = seats("A1") + mapOf("reservationNumber" to "r-1", "rewardDiscountAmount" to 0)
        assertThat(request(HttpMethod.POST, "/reserve/confirm", body = payment, idempotencyKey = "key-1").statusCode).isEqualTo(HttpStatus.OK)
        assertThat(request(HttpMethod.GET, "/reserve/get/list").body).contains("r-1")

        assertThat(request(HttpMethod.DELETE, "/reserve/delete/r-1").statusCode).isEqualTo(HttpStatus.OK)
        assertThat(seatStatusOf(scheduleId, "A1")).isEqualTo(SeatStatus.FREE)
    }

    private fun assertAllRejected(case: String, token: String?, errorCode: ErrorCode) {
        listOf(getSeats(token), getSeats(token, zone = "A"), hold(token)).forEach {
            assertThat(it.statusCode).describedAs(case).isEqualTo(HttpStatus.FORBIDDEN)
            assertThat(it.body).describedAs(case).contains(errorCode.name)
        }
    }

    // 대기열 서버가 발급하는 것과 같은 형식의 토큰
    private fun queueToken(
        username: String = "user1",
        queueType: String = "performance_$performanceId",
        ttlMs: Long? = 60_000,
        secret: String = QUEUE_TOKEN_SECRET,
    ): String = Jwts.builder()
        .subject(username)
        .claim("queueType", queueType)
        .apply { ttlMs?.let { expiration(Date(System.currentTimeMillis() + it)) } }
        .signWith(Keys.hmacShaKeyFor(secret.toByteArray()))
        .compact()

    private fun seats(vararg seatNumbers: String): Map<String, Any> =
        mapOf("performanceScheduleId" to scheduleId, "seatNumbers" to seatNumbers.toList())

    private fun getSeats(token: String?, zone: String? = null, login: Boolean = true) =
        request(HttpMethod.GET, "/reserve/seat/get/list/$scheduleId" + (zone?.let { "/$it" } ?: ""), token, login = login)

    private fun hold(token: String?, vararg seatNumbers: String = arrayOf("A1"), login: Boolean = true) =
        request(HttpMethod.POST, "/reserve/hold", token, seats(*seatNumbers), login)

    private fun request(
        method: HttpMethod,
        path: String,
        queueToken: String? = null,
        body: Any? = null,
        login: Boolean = true,
        idempotencyKey: String? = null,
    ): ResponseEntity<String> {
        val headers = HttpHeaders().apply {
            if (login) setBearerAuth(jwtUtil.createAccessToken("user1", "테스터", "user1@test.com", "ROLE_MEMBER"))
            queueToken?.let { set(QUEUE_TOKEN_HEADER, it) }
            idempotencyKey?.let { set("idempotency-key", it) }
        }
        return restTemplate.exchange(path, method, HttpEntity(body, headers), String::class.java)
    }
}
