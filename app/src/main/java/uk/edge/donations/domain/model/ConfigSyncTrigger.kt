package uk.edge.donations.domain.model

enum class ConfigSyncTrigger {
    INITIAL_SETUP,
    OWNER_SYNC_NOW,
    APP_LAUNCH,
    OWNER_SIGN_IN,
    TRANSACTION_SYNC,
}
