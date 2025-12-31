package com.my.tripsenz.domain.model
data class ApiLogEntry(
    val timestamp: Long
)

data class ApiLog(
    val apiName: String,
    val callCount: Int,
    val history: List<ApiCallEntry>
)

data class ApiCallEntry(
    val timestamp: Long
)
