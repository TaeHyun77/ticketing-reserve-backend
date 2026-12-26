package com.example.reserve.refresh

import com.example.reserve.jwt.JwtUtil
import com.example.reserve.reserveException.ErrorCode
import com.example.reserve.reserveException.ReserveException
import io.jsonwebtoken.JwtException
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service

@Service
class ReissueService(
    private val jwtUtil: JwtUtil,
    private val refreshRepository: RefreshRepository
) {

    // refresh 토큰은 교체하지 않고 access 토큰만 새로 발급한다
    // 프론트는 만료된 요청마다 재발급을 따로 호출하므로, 교체하면 동시에 호출한 것 중 하나만 성공하고 나머지는 로그아웃된다
    fun reToken(request: HttpServletRequest, response: HttpServletResponse): ResponseEntity<Any> {
        val refreshToken = extractRefreshToken(request)

        try {
            if (jwtUtil.isExpired(refreshToken)) {
                throw ReserveException(HttpStatus.UNAUTHORIZED, ErrorCode.EXPIRED_TOKEN)
            }
        } catch (e: JwtException) {
            throw ReserveException(HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_TOKEN, cause = e)
        }

        val category = jwtUtil.getCategory(refreshToken)
        if (category != "refresh") {
            throw ReserveException(HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_TOKEN)
        }

        val isExist = refreshRepository.existsByRefresh(refreshToken)
        if (!isExist) {
            throw ReserveException(HttpStatus.UNAUTHORIZED, ErrorCode.NOT_EXIST_REFRESH_TOKEN)
        }

        val username = jwtUtil.getUsername(refreshToken)
        val role = jwtUtil.getRole(refreshToken)
        val name = jwtUtil.getName(refreshToken)
        val email = jwtUtil.getEmail(refreshToken)

        val newAccess = jwtUtil.createAccessToken(username, name, email, role.name)

        response.setHeader("access", newAccess)

        return ResponseEntity.ok()
            .build()
    }

    private fun extractRefreshToken(request: HttpServletRequest): String =
        request.cookies
            ?.firstOrNull { it.name == "refresh" }
            ?.value
            ?: throw ReserveException(HttpStatus.UNAUTHORIZED, ErrorCode.NOT_EXIST_REFRESH_TOKEN)
}