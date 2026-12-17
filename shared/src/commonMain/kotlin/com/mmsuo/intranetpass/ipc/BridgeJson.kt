package com.mmsuo.intranetpass.ipc

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object BridgeJson {
    val format: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encodeRequest(request: BridgeRequest): String = format.encodeToString(request)

    fun decodeRequest(text: String): BridgeRequest = format.decodeFromString(text)

    fun encodeResponse(response: BridgeResponse): String = format.encodeToString(response)

    fun decodeResponse(text: String): BridgeResponse = format.decodeFromString(text)
}
