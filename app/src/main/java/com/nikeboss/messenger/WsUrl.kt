package com.nikeboss.messenger

fun wsUrl(): String =
    BASE_URL.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/ws"
