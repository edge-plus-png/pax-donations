package uk.edge.donations.domain.model

data class DonationReceiptSettings(
    val printEnabled: Boolean = true,
    val reprintEnabled: Boolean = true,
    val donationReceiptMode: String = "donation",
)
