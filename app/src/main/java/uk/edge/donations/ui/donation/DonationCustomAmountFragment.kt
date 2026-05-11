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
import uk.edge.donations.databinding.FragmentDonationCustomAmountBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class DonationCustomAmountFragment : Fragment() {
    private var binding: FragmentDonationCustomAmountBinding? = null
    private val viewModel: DonationCustomAmountViewModel by viewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentDonationCustomAmountBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        val digitButtons = listOf(
            safeBinding.digit0,
            safeBinding.digit1,
            safeBinding.digit2,
            safeBinding.digit3,
            safeBinding.digit4,
            safeBinding.digit5,
            safeBinding.digit6,
            safeBinding.digit7,
            safeBinding.digit8,
            safeBinding.digit9,
        )
        digitButtons.forEachIndexed { index, button ->
            button.setOnClickListener { viewModel.appendDigit(index) }
        }

        safeBinding.clearButton.setOnClickListener { viewModel.clear() }
        safeBinding.backButton.setOnClickListener { viewModel.backspace() }
        safeBinding.cancelButton.setOnClickListener { findNavController().popBackStack() }
        safeBinding.confirmButton.setOnClickListener {
            viewModel.confirmSelection()
            findNavController().navigate(R.id.action_donationCustomAmountFragment_to_donationProcessingFragment)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    safeBinding.amountDisplay.text = state.displayAmount
                    safeBinding.confirmButton.isEnabled = state.canConfirm
                }
            }
        }
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }
}
