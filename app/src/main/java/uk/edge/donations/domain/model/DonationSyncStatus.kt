package uk.edge.donations.domain.model

enum class DonationSyncStatus {
    PENDING,
    SYNCED,
    FAILED,
    LOCAL_ONLY,
}
