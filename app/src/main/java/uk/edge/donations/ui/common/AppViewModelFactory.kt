package uk.edge.donations.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import uk.edge.donations.di.AppContainer
import uk.edge.donations.ui.admin.AdminPinViewModel
import uk.edge.donations.ui.admin.AdminConnectivityViewModel
import uk.edge.donations.ui.admin.AdminHistoryViewModel
import uk.edge.donations.ui.admin.AdminOptionsViewModel
import uk.edge.donations.ui.admin.AdminReportViewModel
import uk.edge.donations.ui.admin.AdminRefundViewModel
import uk.edge.donations.ui.admin.AdminSettingsViewModel
import uk.edge.donations.ui.admin.AdminWifiSetupViewModel
import uk.edge.donations.ui.donation.DonationCustomAmountViewModel
import uk.edge.donations.ui.donation.DonationHomeViewModel
import uk.edge.donations.ui.donation.DonationProcessingViewModel
import uk.edge.donations.ui.donation.DonationThankYouViewModel
import uk.edge.donations.ui.launch.LaunchViewModel
import uk.edge.donations.ui.pairing.PairingViewModel
import uk.edge.donations.ui.setup.SetupViewModel

class AppViewModelFactory(
    private val appContainer: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(LaunchViewModel::class.java) -> LaunchViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
        ) as T

        modelClass.isAssignableFrom(SetupViewModel::class.java) -> SetupViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
            backOfficeSyncService = appContainer.backOfficeSyncService,
        ) as T

        modelClass.isAssignableFrom(PairingViewModel::class.java) -> PairingViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
            backOfficeSyncService = appContainer.backOfficeSyncService,
            softwareVersion = appContainer.softwareVersion,
        ) as T

        modelClass.isAssignableFrom(DonationHomeViewModel::class.java) -> DonationHomeViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
            sessionStore = appContainer.sessionStore,
        ) as T

        modelClass.isAssignableFrom(DonationCustomAmountViewModel::class.java) -> DonationCustomAmountViewModel(
            sessionStore = appContainer.sessionStore,
        ) as T

        modelClass.isAssignableFrom(DonationProcessingViewModel::class.java) -> DonationProcessingViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
            donationRepository = appContainer.donationRepository,
            paymentService = appContainer.paymentService,
            backOfficeSyncService = appContainer.backOfficeSyncService,
            sessionStore = appContainer.sessionStore,
            timeProvider = appContainer.timeProvider,
        ) as T

        modelClass.isAssignableFrom(DonationThankYouViewModel::class.java) -> DonationThankYouViewModel(
            sessionStore = appContainer.sessionStore,
            preferencesDataSource = appContainer.preferencesDataSource,
            receiptPrinter = appContainer.receiptPrinter,
        ) as T

        modelClass.isAssignableFrom(AdminPinViewModel::class.java) -> AdminPinViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
        ) as T

        modelClass.isAssignableFrom(AdminSettingsViewModel::class.java) -> AdminSettingsViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
            backOfficeSyncService = appContainer.backOfficeSyncService,
            softwareVersion = appContainer.softwareVersion,
        ) as T

        modelClass.isAssignableFrom(AdminOptionsViewModel::class.java) -> AdminOptionsViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
        ) as T

        modelClass.isAssignableFrom(AdminConnectivityViewModel::class.java) -> AdminConnectivityViewModel(
            backOfficeSyncService = appContainer.backOfficeSyncService,
            terminalConnectivityService = appContainer.terminalConnectivityService,
        ) as T

        modelClass.isAssignableFrom(AdminHistoryViewModel::class.java) -> AdminHistoryViewModel(
            donationRepository = appContainer.donationRepository,
        ) as T

        modelClass.isAssignableFrom(AdminWifiSetupViewModel::class.java) -> AdminWifiSetupViewModel(
            wifiSetupService = appContainer.terminalWifiSetupService,
        ) as T

        modelClass.isAssignableFrom(AdminReportViewModel::class.java) -> AdminReportViewModel(
            donationRepository = appContainer.donationRepository,
            preferencesDataSource = appContainer.preferencesDataSource,
            receiptPrinter = appContainer.receiptPrinter,
            zReportRequestRunner = appContainer.zReportRequestRunner,
            scheduledZReportScheduler = appContainer.scheduledZReportScheduler,
            timeProvider = appContainer.timeProvider,
        ) as T

        modelClass.isAssignableFrom(AdminRefundViewModel::class.java) -> AdminRefundViewModel(
            preferencesDataSource = appContainer.preferencesDataSource,
            donationRepository = appContainer.donationRepository,
            receiptPrinter = appContainer.receiptPrinter,
            positivePaymentCoordinator = appContainer.positivePaymentCoordinator,
            timeProvider = appContainer.timeProvider,
        ) as T

        else -> error("Unknown ViewModel ${modelClass.name}")
    }
}
