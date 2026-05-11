package uk.edge.donations.domain.model

data class DonationSummary(
    val todayApprovedCount: Int = 0,
    val todayApprovedTotalMinor: Long = 0,
)
