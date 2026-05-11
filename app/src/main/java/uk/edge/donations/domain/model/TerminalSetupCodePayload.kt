package uk.edge.donations.domain.model

data class TerminalSetupCodePayload(
    val merchantCode: String,
    val terminalId: String,
    val baseUrl: String,
    val apiKey: String,
    val merchantName: String? = null,
)
