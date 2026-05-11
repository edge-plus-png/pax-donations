package uk.edge.donations.ui.admin

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.databinding.FragmentAdminSettingsBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer
import java.text.DateFormat
import java.util.Date

class AdminSettingsFragment : Fragment() {
    private var binding: FragmentAdminSettingsBinding? = null
    private val viewModel: AdminSettingsViewModel by viewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentAdminSettingsBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        safeBinding.returnToKioskButton.setOnClickListener { findNavController().popBackStack() }
        safeBinding.openHistoryButton.setOnClickListener {
            findNavController().navigate(R.id.action_adminSettingsFragment_to_adminHistoryFragment)
        }
        safeBinding.unpairButton.setOnClickListener { viewModel.unpairTerminal() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        safeBinding.connectionStatusText.text = state.connectionState.detail ?: state.connectionState.status.name
                        safeBinding.merchantNameValue.text = state.config.merchantName.ifBlank { getString(R.string.not_available) }
                        safeBinding.merchantCodeValue.text = state.config.merchantCode.ifBlank { getString(R.string.not_available) }
                        safeBinding.terminalAssignmentValue.text = state.config.terminalAssignmentId.ifBlank { getString(R.string.not_available) }
                        safeBinding.terminalNameValue.text = state.config.terminalName.ifBlank { getString(R.string.not_available) }
                        safeBinding.locationCampaignValue.text = listOf(
                            state.config.locationLabel.takeIf { it.isNotBlank() },
                            state.config.campaignLabel.takeIf { it.isNotBlank() },
                        ).joinToString(" • ").ifBlank { getString(R.string.not_available) }
                        safeBinding.processorMidValue.text = state.config.processorMid.ifBlank { getString(R.string.not_available) }
                        safeBinding.processorTidValue.text = state.config.processorTid.ifBlank { getString(R.string.not_available) }
                        safeBinding.configVersionValue.text = state.config.configVersion.toString()
                        safeBinding.profileVersionValue.text = state.config.profileVersion.toString()
                        safeBinding.appVersionValue.text = state.softwareVersion
                        safeBinding.lastSyncValue.text = state.connectionState.lastSuccessfulSyncAt?.let {
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
                        } ?: getString(R.string.not_available)
                        safeBinding.pendingSyncValue.text = state.connectionState.pendingCount.toString()
                        safeBinding.fixedAmountsValue.text =
                            state.config.donationAmounts.take(state.config.fixedAmountCount).joinToString(" • ") {
                                uk.edge.donations.core.format.CurrencyFormatter.formatMinor(it)
                            }
                        safeBinding.customAmountValue.text = if (state.config.customAmountEnabled) {
                            getString(R.string.enabled_label)
                        } else {
                            getString(R.string.disabled_label)
                        }
                        safeBinding.receiptSettingsCard.visibility =
                            if (state.config.permissionsProfile.receiptSettingsVisible) View.VISIBLE else View.GONE
                        safeBinding.receiptSettingsValue.text = buildString {
                            append(
                                if (state.config.receiptSettings.printEnabled) {
                                    getString(R.string.receipt_print_allowed)
                                } else {
                                    getString(R.string.receipt_print_blocked)
                                },
                            )
                            append(" • ")
                            append(
                                if (state.config.receiptSettings.reprintEnabled) {
                                    getString(R.string.receipt_reprint_allowed)
                                } else {
                                    getString(R.string.receipt_reprint_blocked)
                                },
                            )
                        }
                        safeBinding.openHistoryButton.visibility = View.VISIBLE
                        safeBinding.unpairButton.visibility =
                            if (state.config.permissionsProfile.unpairTerminalEnabled) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    viewModel.messages.collect { message ->
                        Snackbar.make(safeBinding.root, message, Snackbar.LENGTH_SHORT).show()
                    }
                }
                launch {
                    viewModel.unpaired.collect {
                        findNavController().navigate(
                            R.id.launchRouterFragment,
                            null,
                            navOptions {
                                popUpTo(R.id.adminSettingsFragment) { inclusive = true }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }
}
