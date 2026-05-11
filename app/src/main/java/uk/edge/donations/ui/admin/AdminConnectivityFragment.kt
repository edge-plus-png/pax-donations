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
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.databinding.FragmentAdminConnectivityBinding
import uk.edge.donations.domain.model.BackOfficeConnectionStatus
import uk.edge.donations.domain.model.SyncLaneState
import uk.edge.donations.domain.model.SyncLaneStatus
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class AdminConnectivityFragment : Fragment() {
    private var binding: FragmentAdminConnectivityBinding? = null
    private val viewModel: AdminConnectivityViewModel by viewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentAdminConnectivityBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return

        safeBinding.openWifiButton.setOnClickListener {
            findNavController().navigate(R.id.action_adminConnectivityFragment_to_adminWifiSetupFragment)
        }
        safeBinding.syncNowButton.setOnClickListener {
            viewModel.syncNow()
        }
        safeBinding.backButton.setOnClickListener {
            findNavController().popBackStack()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        val terminal = state.terminalConnectivityState
                        safeBinding.backOfficeValue.text = when (state.backOfficeState.status) {
                            BackOfficeConnectionStatus.NEEDS_SETUP -> getString(R.string.back_office_status_needs_setup)
                            BackOfficeConnectionStatus.READY_TO_SYNC -> getString(R.string.back_office_status_ready)
                            BackOfficeConnectionStatus.SYNCING -> getString(R.string.connectivity_syncing)
                            BackOfficeConnectionStatus.CONNECTED -> getString(R.string.back_office_status_connected)
                            BackOfficeConnectionStatus.RETRYING -> getString(R.string.back_office_status_retrying)
                            BackOfficeConnectionStatus.OFFLINE -> getString(R.string.back_office_status_offline)
                        }
                        safeBinding.backOfficeDetail.text = when (state.backOfficeState.status) {
                            BackOfficeConnectionStatus.RETRYING ->
                                state.backOfficeState.detail ?: getString(R.string.back_office_status_detail_retrying)
                            else ->
                                getString(R.string.connectivity_tools_back_office_help)
                        }
                        safeBinding.settingsSyncValue.text = laneLabel(state.backOfficeState.settingsLane)
                        safeBinding.settingsSyncDetail.text = state.backOfficeState.settingsLane.detail.orEmpty()
                        safeBinding.salesSyncValue.text = laneLabel(state.backOfficeState.salesLane)
                        safeBinding.salesSyncDetail.text = state.backOfficeState.salesLane.detail.orEmpty()
                        safeBinding.closeSyncValue.text = laneLabel(state.backOfficeState.closeLane)
                        safeBinding.closeSyncDetail.text = state.backOfficeState.closeLane.detail.orEmpty()
                        safeBinding.wifiValue.text = getString(
                            if (terminal.isWifiConnected) R.string.connectivity_connected else R.string.connectivity_not_connected,
                        )
                        safeBinding.mobileValue.text = getString(
                            if (terminal.isMobileConnected) R.string.connectivity_connected else R.string.connectivity_not_connected,
                        )
                        safeBinding.networkValue.text = getString(
                            if (terminal.isNetworkConnected) R.string.connectivity_online else R.string.connectivity_offline,
                        )
                        safeBinding.syncNowButton.isEnabled = !state.isSyncingNow
                        safeBinding.syncNowButton.text = getString(
                            if (state.isSyncingNow) R.string.connectivity_syncing_now else R.string.sync_now,
                        )
                    }
                }
                launch {
                    viewModel.messages.collect { message ->
                        Snackbar.make(safeBinding.root, message, Snackbar.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    private fun laneLabel(lane: SyncLaneState): String = when (lane.status) {
        SyncLaneStatus.NEEDS_SETUP -> getString(R.string.connectivity_lane_needs_setup)
        SyncLaneStatus.READY_TO_SYNC -> getString(R.string.connectivity_lane_ready)
        SyncLaneStatus.SYNCING -> getString(R.string.connectivity_syncing)
        SyncLaneStatus.CONNECTED -> getString(R.string.connectivity_lane_connected)
        SyncLaneStatus.RETRYING -> getString(R.string.connectivity_lane_retrying)
        SyncLaneStatus.OFFLINE -> getString(R.string.back_office_status_offline)
        SyncLaneStatus.LOCAL_ONLY -> getString(R.string.connectivity_lane_local_only)
    }
}
