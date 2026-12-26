package com.example.reserve.jwt

import com.example.reserve.member.Role
import io.jsonwebtoken.ExpiredJwtException
import io.jsonwebtoken.Jwts
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.util.Date
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@Component
class JwtUtil(
    @Value("\${spring.jwt.secret}") secretKey: String,
    @Value("\${spring.jwt.access-token-ttl-ms}") private val accessTokenTtlMs: Long,
    private val request: HttpServletRequest,
) {

    private fun getClaim(token: String, key: String): String {
        return Jwts.parser().verifyWith(secretKey).build().parseSignedClaims(token).payload.get(key, String::class.java)
    }

    private val secretKey: SecretKey = SecretKeySpec(
        secretKey.toByteArray(StandardCharsets.UTF_8),
        "HmacSHA256"
    )

    fun getUsername(token: String): String {
        return getClaim(token, "username")
    }

    fun getRole(token: String): Role {
        val roleName = getClaim(token, "role").removePrefix("ROLE_")

        return Role.valueOf(roleName)
    }

    fun getCategory(token: String): String {
        return getClaim(token, "category")
    }

    fun getName(token: String): String {
        return getClaim(token, "name")
    }

    fun getEmail(token: String): String {
        return getClaim(token, "email")
    }

    // jjwt는 만료된 토큰을 읽는 순간 예외를 던지므로 만료 여부로 바꿔 돌려준다
    // 서명이나 형식이 잘못된 토큰은 만료와 구분되도록 JwtException을 그대로 던진다
    fun isExpired(token: String) : Boolean {
        return try {
            Jwts.parser().verifyWith(secretKey).build().parseSignedClaims(token)
            false
        } catch (e: ExpiredJwtException) {
            true
        }
    }

    // 로그인과 재발급의 유효 시간이 달라지지 않도록 access 토큰은 이 메서드로만 발급한다
    fun createAccessToken(username: String, name: String, email: String, role: String): String {
        return createToken(username, name, email, role, "access", accessTokenTtlMs)
    }

    fun createToken(username: String, name: String, email: String, role: String, category: String, expired: Long): String {
        val now = Date()
        val expiredDate = Date(now.time + expired)

        return Jwts.builder()
            .claim("username", username)
            .claim("name", name)
            .claim("email", email)
            .claim("role", role)
            .claim("category", category)
            .expiration(expiredDate) // 토큰 만료 시간
            .issuedAt(now) // 토큰의 발급 시간
            .signWith(secretKey)
            .compact()
    }
}