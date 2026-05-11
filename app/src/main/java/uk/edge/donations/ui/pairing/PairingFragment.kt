package uk.edge.donations.ui.pairing

import android.Manifest
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.databinding.FragmentPairingBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class PairingFragment : Fragment() {
    private var binding: FragmentPairingBinding? = null
    private val viewModel: PairingViewModel by viewModels { AppViewModelFactory(appContainer) }
    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                launchQrScanner()
            } else {
                showScanMessage(getString(R.string.qr_scan_permission_denied))
            }
        }

    private val qrScanLauncher = registerForActivityResult(ScanContract()) { result ->
        val scannedCode = result.contents?.trim().orEmpty()
        if (scannedCode.isBlank()) {
            showScanMessage(getString(R.string.qr_scan_cancelled))
            return@registerForActivityResult
        }
        viewModel.applyScannedSetupCode(scannedCode)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentPairingBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        viewModel.refreshProfileIfPaired()
        safeBinding.linkButton.setOnClickListener {
            viewModel.updateSetupCode(safeBinding.setupCodeEdit.text?.toString().orEmpty())
            viewModel.submit()
        }
        safeBinding.scanQrButton.setOnClickListener {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        if (safeBinding.setupCodeEdit.text?.toString() != state.setupCode) {
                            safeBinding.setupCodeEdit.setText(state.setupCode)
                        }
                        safeBinding.linkButton.isEnabled = !state.isBusy
                        safeBinding.scanQrButton.isEnabled = !state.isBusy
                        safeBinding.setupCodeEdit.isEnabled = !state.isBusy
                        safeBinding.statusText.text = state.statusNote
                    }
                }
                launch {
                    viewModel.uiState.collect { state ->
                        state.message?.let { message ->
                            Snackbar.make(safeBinding.root, message, Snackbar.LENGTH_SHORT).show()
                            viewModel.updateSetupCode(safeBinding.setupCodeEdit.text?.toString().orEmpty())
                        }
                    }
                }
                launch {
                    viewModel.paired.collect {
                        findNavController().navigate(
                            R.id.launchRouterFragment,
                            null,
                            androidx.navigation.navOptions {
                                popUpTo(R.id.pairingFragment) { inclusive = true }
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

    private fun launchQrScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt(getString(R.string.qr_scan_prompt))
            setBeepEnabled(false)
            setOrientationLocked(true)
            addExtra(Intents.Scan.SCAN_TYPE, Intents.Scan.MIXED_SCAN)
        }
        qrScanLauncher.launch(options)
    }

    private fun showScanMessage(message: String) {
        val safeBinding = binding
        if (safeBinding != null) {
            Snackbar.make(safeBinding.root, message, Snackbar.LENGTH_SHORT).show()
        }
    }
}
