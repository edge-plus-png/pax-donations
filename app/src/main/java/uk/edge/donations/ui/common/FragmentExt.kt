package uk.edge.donations.ui.common

import androidx.fragment.app.Fragment
import uk.edge.donations.EdgeDonationsApplication
import uk.edge.donations.di.AppContainer

val Fragment.appContainer: AppContainer
    get() = (requireActivity().application as EdgeDonationsApplication).appContainer
