package uk.edge.donations.domain.model

data class DonationAppConfig(
    val merchantId: String,
    val merchantName: String,
    val merchantCode: String,
    val terminalAssignmentId: String,
    val terminalName: String,
    val locationId: String = "",
    val locationLabel: String = "",
    val campaignId: String = "",
    val campaignLabel: String = "",
    val backOfficeUrl: String,
    val terminalApiKey: String,
    val fixedAmountCount: Int,
    val donationAmounts: List<Long>,
    val customAmountEnabled: Boolean,
    val defaultDonationAmount: Long? = null,
    val thankYouMessage: String,
    val receiptSettings: DonationReceiptSettings = DonationReceiptSettings(),
    val permissionsProfile: DonationPermissionsProfile = DonationPermissionsProfile(),
    val configVersion: Int = 0,
    val profileVersion: Int = 0,
    val processorMid: String = "",
    val processorTid: String = "",
    val supportPinHash: String = "",
    val terminalUsers: List<TerminalUser> = emptyList(),
) {
    companion object {
        val defaultAmounts = listOf(100L, 200L, 500L, 1_000L)
        const val defaultFixedAmountCount = 4
    }
}
