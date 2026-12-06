package com.darkmatter.ilmok

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
