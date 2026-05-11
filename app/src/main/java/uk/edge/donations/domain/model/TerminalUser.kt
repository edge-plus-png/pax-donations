package uk.edge.donations.domain.model

enum class TerminalUserRole {
    OWNER,
    MANAGER,
    USER,
}

data class TerminalUser(
    val id: String,
    val name: String,
    val role: TerminalUserRole,
    val pinHash: String,
    val terminalAccessProfileId: String? = null,
    val terminalAccessProfileName: String? = null,
    val terminalAccessProfileKind: String? = null,
)
