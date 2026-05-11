package uk.edge.donations.ui.donation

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
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.core.format.CurrencyFormatter
import uk.edge.donations.databinding.FragmentDonationThankYouBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class DonationThankYouFragment : Fragment() {
    private var binding: FragmentDonationThankYouBinding? = null
    private val viewModel: DonationThankYouViewModel by viewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentDonationThankYouBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        viewModel.startAutoReturn()
        safeBinding.printReceiptButton.setOnClickListener { viewModel.printReceipt() }
        safeBinding.doneButton.setOnClickListener { viewModel.done() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        safeBinding.titleText.text = state.title
                        safeBinding.messageText.text = state.message
                        safeBinding.amountText.text = CurrencyFormatter.formatMinor(state.amountMinor)
                        safeBinding.printReceiptButton.visibility = if (state.showPrintReceipt) View.VISIBLE else View.GONE
                        safeBinding.printReceiptButton.text = state.printButtonLabel
                        safeBinding.footerText.text = state.footerMessage
                    }
                }
                launch {
                    viewModel.returnHome.collect {
                        findNavController().navigate(R.id.action_donationThankYouFragment_to_donationHomeFragment)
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
