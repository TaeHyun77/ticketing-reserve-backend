package com.example.reserve.jwt

import com.example.reserve.config.Loggable
import com.example.reserve.refresh.RefreshRepository
import io.jsonwebtoken.JwtException
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletException
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.Cookie
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.filter.GenericFilterBean
import java.io.IOException

class CustomLogoutFilter(
    private val jwtUtil: JwtUtil,
    private val refreshRepository: RefreshRepository
) : GenericFilterBean(), Loggable {

    @Throws(IOException::class, ServletException::class)
    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        doFilter(request as HttpServletRequest, response as HttpServletResponse, chain)
    }

    @Throws(IOException::class, ServletException::class)
    private fun doFilter(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val requestUri = request.requestURI

        if (!requestUri.matches(Regex("^/reserve/logout$"))) {
            filterChain.doFilter(request, response)
            return
        }

        if (request.method != "POST") {
            filterChain.doFilter(request, response)
            return
        }

        val refresh = request.cookies?.firstOrNull { it.name == "refresh" }?.value

        if (refresh == null) {
            response.status = HttpServletResponse.SC_BAD_REQUEST
            return
        }

        try {
            if (jwtUtil.isExpired(refresh)) {
                response.status = HttpServletResponse.SC_BAD_REQUEST
                return
            }
        } catch (e: JwtException) {
            log.warn { "로그아웃 거절 - 서명이나 형식이 잘못된 refresh 토큰: ${e.javaClass.simpleName}" }
            response.status = HttpServletResponse.SC_BAD_REQUEST
            return
        }

        val category = jwtUtil.getCategory(refresh)
        if (category != "refresh") {
            response.status = HttpServletResponse.SC_BAD_REQUEST
            return
        }

        val savedTokens = refreshRepository.findByRefresh(refresh)
        if (savedTokens.isEmpty()) {
            response.status = HttpServletResponse.SC_BAD_REQUEST
            return
        }

        // 로그아웃 처리
        // 엔티티를 하나씩 지우면 동시에 들어온 로그아웃 중 늦은 쪽에서 예외가 나므로 삭제 쿼리 한 번으로 지운다
        refreshRepository.deleteAllInBatch(savedTokens)

        //  refresh 쿠기 무효화
        val cookie = Cookie("refresh", null).apply {
            maxAge = 0
            path = "/"
        }

        response.addCookie(cookie)
        response.status = HttpServletResponse.SC_OK
    }
}