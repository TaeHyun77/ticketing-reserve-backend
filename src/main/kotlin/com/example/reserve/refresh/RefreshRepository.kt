package com.example.reserve.refresh

import org.springframework.data.jpa.repository.JpaRepository

interface RefreshRepository: JpaRepository<Refresh, Long> {

    fun existsByRefresh(refresh: String): Boolean

    // 같은 회원이 같은 초에 두 번 로그인하면 토큰이 똑같이 만들어져 여러 행이 나올 수 있다
    fun findByRefresh(refresh: String): List<Refresh>
}