package com.siangloh.ledger.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

object SharedDeepLinkBus {
    private val _pendingRoute = MutableStateFlow<String?>(null)
    val pendingRoute: StateFlow<String?> = _pendingRoute.asStateFlow()

    fun emit(route: String) {
        val normalized = route.trim()
        if (normalized.isEmpty()) return
        _pendingRoute.value = normalized
    }

    fun consume(): String? = _pendingRoute.getAndUpdate { null }
}
