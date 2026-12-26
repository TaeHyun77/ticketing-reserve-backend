package com.example.reserve.jwt

import com.example.reserve.reserveException.ErrorCode
import com.example.reserve.support.IntegrationTestSupport
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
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
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.util.LinkedMultiValueMap
import java.util.Base64

/**
 * 로그인 유지 흐름 검증 ( 만료 → 재발급 → 로그아웃 )
 * 프론트는 401을 받을 때만 재발급을 시도하므로, 상태 코드를 실제 HTTP 응답으로 확인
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
class LoginTokenTest : IntegrationTestSupport() {

    @Autowired private lateinit var restTemplate: TestRestTemplate
    @Autowired private lateinit var jwtUtil: JwtUtil
    @Autowired private lateinit var passwordEncoder: PasswordEncoder
    @Autowired private lateinit var objectMapper: ObjectMapper

    @Test
    @DisplayName("만료된 access 토큰 - 401 응답")
    fun `만료된 access 토큰`() {
        val expired = createToken("access", ttlMs = -1_000)

        assertThat(getMyInfo(expired).statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    @DisplayName("재발급 성공 - 새 access 토큰으로 인증 요청 성공, 유효 시간은 로그인 때와 동일")
    fun `재발급 성공`() {
        val login = login()

        val reissued = reissue(refreshTokenOf(login))

        assertThat(reissued.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(getMyInfo(accessTokenOf(reissued)).statusCode).isEqualTo(HttpStatus.OK)
        assertThat(ttlSecondsOf(accessTokenOf(reissued))).isEqualTo(ttlSecondsOf(accessTokenOf(login)))
    }

    @Test
    @DisplayName("같은 refresh 토큰으로 동시에 재발급 - 모두 성공")
    fun `동시 재발급`() {
        val refreshToken = refreshTokenOf(login())

        val errors = runConcurrently(5) {
            assertThat(reissue(refreshToken).statusCode).isEqualTo(HttpStatus.OK)
        }

        assertThat(errors.filterNotNull()).isEmpty()
    }

    @Test
    @DisplayName("재발급 거절 - refresh 토큰이 없거나 만료되었거나 위조되면 401 응답")
    fun `재발급 거절`() {
        val expired = createToken("refresh", ttlMs = -1_000)

        assertRejected(reissue(null), ErrorCode.NOT_EXIST_REFRESH_TOKEN)
        assertRejected(reissue(expired), ErrorCode.EXPIRED_TOKEN)
        assertRejected(reissue(forgedRefreshToken()), ErrorCode.INVALID_TOKEN)
    }

    @Test
    @DisplayName("로그아웃 - 로그아웃한 refresh 토큰으로는 재발급 불가")
    fun `로그아웃 후 재발급`() {
        val refreshToken = refreshTokenOf(login())

        assertThat(logout(refreshToken).statusCode).isEqualTo(HttpStatus.OK)
        assertRejected(reissue(refreshToken), ErrorCode.NOT_EXIST_REFRESH_TOKEN)
    }

    @Test
    @DisplayName("같은 refresh 토큰으로 동시에 로그아웃 - 모두 성공")
    fun `동시 로그아웃`() {
        val refreshToken = refreshTokenOf(login())

        val errors = runConcurrently(2) {
            assertThat(logout(refreshToken).statusCode).isEqualTo(HttpStatus.OK)
        }

        assertThat(errors.filterNotNull()).isEmpty()
    }

    @Test
    @DisplayName("위조된 refresh 토큰으로 로그아웃 - 400 응답")
    fun `위조된 refresh 토큰 로그아웃`() {
        assertThat(logout(forgedRefreshToken()).statusCode).isEqualTo(HttpStatus.BAD_REQUEST)
    }

    @Test
    @DisplayName("refresh 쿠키 - 스크립트에서 읽을 수 없도록 HttpOnly 적용")
    fun `refresh 쿠키 HttpOnly`() {
        assertThat(refreshCookieOf(login())).contains("HttpOnly")
    }

    // --- 요청 ---
    private fun login(): ResponseEntity<String> {
        saveMember("alice", password = passwordEncoder.encode("pw1234"))
        val form = LinkedMultiValueMap(mapOf("username" to listOf("alice"), "password" to listOf("pw1234")))

        return restTemplate.postForEntity("/reserve/login", form, String::class.java)
    }

    private fun reissue(refreshToken: String?) = postWithRefresh("/reserve/reToken", refreshToken)

    private fun logout(refreshToken: String?) = postWithRefresh("/reserve/logout", refreshToken)

    private fun postWithRefresh(path: String, refreshToken: String?): ResponseEntity<String> {
        val headers = HttpHeaders()
        refreshToken?.let { headers.add(HttpHeaders.COOKIE, "refresh=$it") }

        return restTemplate.exchange(path, HttpMethod.POST, HttpEntity<Void>(headers), String::class.java)
    }

    private fun getMyInfo(accessToken: String): ResponseEntity<String> {
        val headers = HttpHeaders().apply { setBearerAuth(accessToken) }

        return restTemplate.exchange("/reserve/member/info", HttpMethod.GET, HttpEntity<Void>(headers), String::class.java)
    }

    // --- 응답과 토큰 ---
    private fun assertRejected(response: ResponseEntity<String>, errorCode: ErrorCode) {
        assertThat(response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
        assertThat(response.body).contains(errorCode.errorCode)
    }

    private fun accessTokenOf(response: ResponseEntity<String>): String = response.headers.getFirst("access")!!

    private fun refreshCookieOf(response: ResponseEntity<String>): String =
        response.headers[HttpHeaders.SET_COOKIE]!!.first { it.startsWith("refresh=") }

    private fun refreshTokenOf(response: ResponseEntity<String>): String =
        refreshCookieOf(response).removePrefix("refresh=").substringBefore(';')

    private fun createToken(category: String, ttlMs: Long): String =
        jwtUtil.createToken("alice", "테스터-alice", "alice@test.com", "ROLE_MEMBER", category, ttlMs)

    private fun forgedRefreshToken(): String =
        createToken("refresh", ttlMs = 60_000).substringBeforeLast('.') + ".forged"

    // 토큰에 적힌 발급 시각부터 만료 시각까지의 길이
    private fun ttlSecondsOf(token: String): Long {
        val payload = objectMapper.readTree(Base64.getUrlDecoder().decode(token.split('.')[1]))

        return payload["exp"].asLong() - payload["iat"].asLong()
    }
}
