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
import uk.edge.donations.databinding.FragmentDonationProcessingBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class DonationProcessingFragment : Fragment() {
    private var binding: FragmentDonationProcessingBinding? = null
    private val viewModel: DonationProcessingViewModel by viewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentDonationProcessingBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        viewModel.startProcessing()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        safeBinding.amountText.text = CurrencyFormatter.formatMinor(state.amountMinor)
                        safeBinding.statusText.text = state.statusText
                    }
                }
                launch {
                    viewModel.navigateToThankYou.collect {
                        findNavController().navigate(R.id.action_donationProcessingFragment_to_donationThankYouFragment)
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
