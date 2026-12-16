package com.example.kmpdemo.assistant

object CloudAccess {
    private var apiKey: String? = null
    fun install(apiKey: String) { this.apiKey = apiKey }
    fun current(): String? = apiKey?.takeIf { it.isNotBlank() }
    fun clear() { apiKey = null }
}
