package uk.edge.donations.ui.admin

import android.Manifest
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.data.service.WifiNetworkOption
import uk.edge.donations.data.service.WifiSecurity
import uk.edge.donations.databinding.DialogWifiPasswordBinding
import uk.edge.donations.databinding.FragmentWifiSetupBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class AdminWifiSetupFragment : Fragment() {
    private var _binding: FragmentWifiSetupBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AdminWifiSetupViewModel by viewModels { AppViewModelFactory(appContainer) }

    private val locationPermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            viewModel.onPermissionsUpdated()
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentWifiSetupBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.backButton.setOnClickListener { findNavController().popBackStack() }
        binding.refreshButton.setOnClickListener { viewModel.refreshNetworks() }
        binding.toggleWifiButton.setOnClickListener { viewModel.toggleWifi() }
        binding.permissionButton.setOnClickListener {
            locationPermissionsLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        bindState(state)
                    }
                }
                launch {
                    viewModel.messages.collect { message ->
                        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT).show()
                    }
                }
            }
        }

        viewModel.refreshNetworks()
    }

    private fun bindState(state: AdminWifiSetupUiState) {
        binding.currentNetworkValue.text = state.currentSsid ?: getString(R.string.wifi_setup_not_connected)
        binding.currentNetworkValue.alpha = if (state.currentSsid.isNullOrBlank()) 0.7f else 1f
        binding.refreshButton.isEnabled = !state.isRefreshing && !state.isConnecting && !state.isSwitchingWifi
        binding.refreshButton.text = getString(
            if (state.isRefreshing) R.string.wifi_setup_refreshing else R.string.wifi_setup_refresh,
        )
        binding.toggleWifiButton.isEnabled = !state.isRefreshing && !state.isConnecting && !state.isSwitchingWifi
        binding.toggleWifiButton.text = getString(
            when {
                state.isSwitchingWifi && state.wifiEnabled -> R.string.wifi_setup_turning_off
                state.isSwitchingWifi && !state.wifiEnabled -> R.string.wifi_setup_turning_on
                state.wifiEnabled -> R.string.wifi_setup_turn_off
                else -> R.string.wifi_setup_turn_on
            },
        )

        binding.permissionCard.isVisible = state.permissionsRequired
        binding.unsupportedText.isVisible = !state.unsupportedMessage.isNullOrBlank()
        binding.unsupportedText.text = state.unsupportedMessage.orEmpty()

        binding.networkListContainer.removeAllViews()
        binding.emptyNetworksText.isVisible = !state.permissionsRequired && state.networks.isEmpty()
        binding.emptyNetworksText.text = getString(
            if (state.wifiEnabled) R.string.wifi_setup_empty else R.string.wifi_setup_wifi_off,
        )
        state.networks.forEach { network ->
            val itemView = layoutInflater.inflate(R.layout.item_wifi_network, binding.networkListContainer, false)
            bindNetworkItem(itemView, network, state.isConnecting)
            binding.networkListContainer.addView(itemView)
        }
    }

    private fun bindNetworkItem(view: View, network: WifiNetworkOption, isConnecting: Boolean) {
        val nameText = view.findViewById<android.widget.TextView>(R.id.networkNameText)
        val detailText = view.findViewById<android.widget.TextView>(R.id.networkDetailText)
        val actionButton = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.connectButton)

        nameText.text = network.ssid
        detailText.text = getString(
            when {
                network.isConnected -> R.string.wifi_setup_connected_detail
                network.security == WifiSecurity.UNSUPPORTED -> R.string.wifi_setup_unsupported_detail
                network.security == WifiSecurity.PASSWORD -> R.string.wifi_setup_password_required_detail
                else -> R.string.wifi_setup_open_network_detail
            },
            network.signalLevel + 1,
        )
        actionButton.isEnabled = !isConnecting && network.security != WifiSecurity.UNSUPPORTED && !network.isConnected
        actionButton.text = getString(
            when {
                network.isConnected -> R.string.wifi_setup_connected_button
                else -> R.string.wifi_setup_connect
            },
        )
        actionButton.setOnClickListener {
            when (network.security) {
                WifiSecurity.OPEN -> viewModel.connectToNetwork(network, null)
                WifiSecurity.PASSWORD -> showPasswordPrompt(network)
                WifiSecurity.UNSUPPORTED -> Unit
            }
        }
    }

    private fun showPasswordPrompt(network: WifiNetworkOption) {
        val dialogBinding = DialogWifiPasswordBinding.inflate(layoutInflater)
        dialogBinding.networkNameText.text = network.ssid

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.wifi_setup_password_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.wifi_setup_connect) { _, _ ->
                val password = dialogBinding.passwordInput.text?.toString().orEmpty().trim()
                viewModel.connectToNetwork(network, password)
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
