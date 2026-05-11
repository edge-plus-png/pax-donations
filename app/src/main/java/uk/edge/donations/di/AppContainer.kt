package uk.edge.donations.di

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import uk.edge.donations.core.time.DefaultTimeProvider
import uk.edge.donations.core.time.TimeProvider
import uk.edge.donations.data.local.EdgeDonationsDatabase
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.data.repository.DefaultDonationRepository
import uk.edge.donations.data.service.PaxPositiveDonationService
import uk.edge.donations.data.service.PositivePaymentCoordinator
import uk.edge.donations.data.service.PaxReceiptPrinter
import uk.edge.donations.data.service.QueuedBackOfficeSyncService
import uk.edge.donations.data.service.ScheduledZReportScheduler
import uk.edge.donations.data.service.TerminalConnectivityService
import uk.edge.donations.data.service.TerminalWifiSetupService
import uk.edge.donations.data.service.ZReportRequestRunner
import uk.edge.donations.domain.repository.DonationRepository
import uk.edge.donations.domain.service.BackOfficeSyncService
import uk.edge.donations.domain.service.PaymentService
import uk.edge.donations.domain.service.ReceiptPrinter
import uk.edge.donations.ui.donation.DonationSessionStore

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    val softwareVersion: String = runCatching {
        val packageInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        packageInfo.versionName ?: "unknown"
    }.getOrDefault("unknown")

    val timeProvider: TimeProvider = DefaultTimeProvider()
    val preferencesDataSource = PreferencesDataSource(appContext)
    val sessionStore = DonationSessionStore()
    val terminalConnectivityService = TerminalConnectivityService(appContext, ioDispatcher)
    val terminalWifiSetupService = TerminalWifiSetupService(appContext)

    private val database: EdgeDonationsDatabase = Room.databaseBuilder(
        appContext,
        EdgeDonationsDatabase::class.java,
        "edge_donations.db",
    ).fallbackToDestructiveMigration().build()

    val donationRepository: DonationRepository = DefaultDonationRepository(
        donationDao = database.donationDao(),
        timeProvider = timeProvider,
    )

    val scheduledZReportScheduler = ScheduledZReportScheduler(
        appContext = appContext,
        preferencesDataSource = preferencesDataSource,
        ioDispatcher = ioDispatcher,
    )

    val backOfficeSyncService: BackOfficeSyncService = QueuedBackOfficeSyncService(
        context = appContext,
        preferencesDataSource = preferencesDataSource,
        donationRepository = donationRepository,
        scheduledZReportScheduler = scheduledZReportScheduler,
        timeProvider = timeProvider,
        ioDispatcher = ioDispatcher,
    )

    val positivePaymentCoordinator = PositivePaymentCoordinator(
        appContext = appContext,
        ioDispatcher = ioDispatcher,
        preferencesDataSource = preferencesDataSource,
        donationRepository = donationRepository,
        backOfficeSyncService = backOfficeSyncService,
        timeProvider = timeProvider,
        currentActivityProvider = {
            (appContext as? uk.edge.donations.EdgeDonationsApplication)?.currentActivity
        },
    )

    val paymentService: PaymentService = PaxPositiveDonationService(
        appContext = appContext,
        ioDispatcher = ioDispatcher,
        positivePaymentCoordinator = positivePaymentCoordinator,
        currentActivityProvider = {
            (appContext as? uk.edge.donations.EdgeDonationsApplication)?.currentActivity
        },
    )

    val receiptPrinter: ReceiptPrinter = PaxReceiptPrinter(
        appContext = appContext,
        ioDispatcher = ioDispatcher,
        preferencesDataSource = preferencesDataSource,
    )

    val zReportRequestRunner = ZReportRequestRunner(
        positivePaymentCoordinator = positivePaymentCoordinator,
        donationRepository = donationRepository,
        preferencesDataSource = preferencesDataSource,
        receiptPrinter = receiptPrinter,
        timeProvider = timeProvider,
    )

}
