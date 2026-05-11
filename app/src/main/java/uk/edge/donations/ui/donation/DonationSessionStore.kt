package uk.edge.donations.ui.donation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uk.edge.donations.domain.model.DonationRecord

data class DonationSessionState(
    val selectedAmountMinor: Long? = null,
    val lastCompletedDonation: DonationRecord? = null,
)

class DonationSessionStore {
    private val mutableState = MutableStateFlow(DonationSessionState())
    val state: StateFlow<DonationSessionState> = mutableState.asStateFlow()

    fun selectAmount(amountMinor: Long) {
        mutableState.value = mutableState.value.copy(
            selectedAmountMinor = amountMinor,
            lastCompletedDonation = null,
        )
    }

    fun setCompletedDonation(record: DonationRecord) {
        mutableState.value = mutableState.value.copy(lastCompletedDonation = record)
    }

    fun clear() {
        mutableState.value = DonationSessionState()
    }
}
