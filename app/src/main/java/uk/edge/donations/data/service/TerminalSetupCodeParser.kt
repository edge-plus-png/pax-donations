package uk.edge.donations.data.service

import org.json.JSONObject
import uk.edge.donations.domain.model.TerminalSetupCodePayload
import java.nio.charset.StandardCharsets
import java.util.Base64

object TerminalSetupCodeParser {
    fun parse(rawValue: String): TerminalSetupCodePayload? {
        val value = rawValue.trim()
        if (value.isBlank()) return null

        return parseJsonPayload(value)
            ?: parseBase64JsonPayload(value)
            ?: parseDelimitedPayload(value)
    }

    private fun parseJsonPayload(value: String): TerminalSetupCodePayload? {
        return runCatching {
            if (!value.startsWith("{")) return null
            JSONObject(value).toPayload()
        }.getOrNull()
    }

    private fun parseBase64JsonPayload(value: String): TerminalSetupCodePayload? {
        return runCatching {
            val normalized = value.replace('-', '+').replace('_', '/').let { encoded ->
                when (encoded.length % 4) {
                    2 -> "$encoded=="
                    3 -> "$encoded="
                    else -> encoded
                }
            }
            val decoded = String(Base64.getDecoder().decode(normalized), StandardCharsets.UTF_8)
            JSONObject(decoded).toPayload()
        }.getOrNull()
    }

    private fun parseDelimitedPayload(value: String): TerminalSetupCodePayload? {
        val parts = value.split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.size < 4) return null
        return TerminalSetupCodePayload(
            merchantCode = parts[0],
            terminalId = parts[1],
            baseUrl = parts[2],
            apiKey = parts[3],
            merchantName = parts.getOrNull(4),
        )
    }

    private fun JSONObject.toPayload(): TerminalSetupCodePayload {
        val payload = TerminalSetupCodePayload(
            merchantCode = optString("merchantCode")
                .ifBlank { optString("merchant_id") }
                .ifBlank { optString("merchant") },
            terminalId = optString("terminalId")
                .ifBlank { optString("terminalAssignmentId") }
                .ifBlank { optString("terminal") },
            baseUrl = optString("baseUrl")
                .ifBlank { optString("backOfficeUrl") }
                .ifBlank { optString("url") },
            apiKey = optString("apiKey")
                .ifBlank { optString("terminalApiKey") }
                .ifBlank { optString("key") },
            merchantName = optString("merchantName")
                .ifBlank { optString("merchantLabel") }
                .ifBlank { null },
        )
        return payload.takeIf {
            it.merchantCode.isNotBlank() &&
                it.terminalId.isNotBlank() &&
                it.baseUrl.isNotBlank() &&
                it.apiKey.isNotBlank()
        } ?: throw IllegalArgumentException("Invalid setup code")
    }
}
