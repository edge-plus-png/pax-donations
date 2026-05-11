package uk.edge.donations.ui.donation

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.HapticFeedbackConstants
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.core.os.bundleOf
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.core.format.CurrencyFormatter
import uk.edge.donations.databinding.FragmentDonationHomeBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class DonationHomeFragment : Fragment() {
    private var binding: FragmentDonationHomeBinding? = null
    private val viewModel: DonationHomeViewModel by viewModels { AppViewModelFactory(appContainer) }
    private var optionsTapCount = 0

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentDonationHomeBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        val amountButtons = listOf(
            safeBinding.amountButton1,
            safeBinding.amountButton2,
            safeBinding.amountButton3,
            safeBinding.amountButton4,
        )

        safeBinding.brandLogoImage.setOnClickListener {
            safeBinding.brandLogoImage.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            optionsTapCount += 1
            if (optionsTapCount >= 20) {
                optionsTapCount = 0
                if (viewModel.uiState.value.adminOptionsEnabled) {
                    safeBinding.brandLogoImage.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    Snackbar.make(safeBinding.root, R.string.admin_options_opening, Snackbar.LENGTH_SHORT).show()
                    findNavController().navigate(
                        R.id.action_donationHomeFragment_to_adminPinFragment,
                        bundleOf(uk.edge.donations.ui.admin.AdminPinFragment.ARG_TARGET_ACTION to uk.edge.donations.ui.admin.AdminPinFragment.TARGET_OPTIONS),
                    )
                }
            } else if (optionsTapCount >= 15) {
                val remainingTaps = 20 - optionsTapCount
                Snackbar.make(
                    safeBinding.root,
                    resources.getQuantityString(R.plurals.admin_options_taps_remaining, remainingTaps, remainingTaps),
                    Snackbar.LENGTH_SHORT,
                ).show()
            }
        }

        safeBinding.customAmountButton.setOnClickListener {
            findNavController().navigate(R.id.action_donationHomeFragment_to_donationCustomAmountFragment)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    safeBinding.merchantNameText.text = state.merchantName
                    safeBinding.supportingText.text = state.supportingText
                    safeBinding.multiAmountContainer.visibility = View.VISIBLE
                    safeBinding.singleAmountContainer.visibility = View.GONE
                    safeBinding.homePromptText.setText(R.string.home_prompt)
                    safeBinding.homePromptSubtitleText.setText(R.string.home_prompt_subtitle)

                    amountButtons.forEachIndexed { index, button ->
                        val amountMinor = state.donationAmounts.getOrNull(index)
                        button.visibility = if (amountMinor != null) View.VISIBLE else View.INVISIBLE
                        if (amountMinor != null) {
                            button.text = CurrencyFormatter.formatMinorCompact(amountMinor)
                            button.setOnClickListener {
                                viewModel.selectAmount(amountMinor)
                                findNavController().navigate(R.id.action_donationHomeFragment_to_donationProcessingFragment)
                            }
                        }
                    }

                    safeBinding.customAmountButton.visibility = if (state.customAmountEnabled) View.VISIBLE else View.GONE
                }
            }
        }
    }

    override fun onDestroyView() {
        optionsTapCount = 0
        binding = null
        super.onDestroyView()
    }
}
