package uk.edge.donations.ui.setup

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.databinding.FragmentSetupCustomDonationBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class SetupCustomDonationFragment : Fragment() {
    private var binding: FragmentSetupCustomDonationBinding? = null
    private val viewModel: SetupViewModel by activityViewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentSetupCustomDonationBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        safeBinding.amountCountGroup.setOnCheckedChangeListener { _, checkedId ->
            val count = when (checkedId) {
                R.id.oneAmountButton -> 1
                R.id.twoAmountButton -> 2
                R.id.threeAmountButton -> 3
                else -> 4
            }
            viewModel.updateFixedAmountCount(count)
        }
        safeBinding.finishButton.setOnClickListener {
            viewModel.updateCustomAmountEnabled(safeBinding.customAmountSwitch.isChecked)
            findNavController().navigate(R.id.action_setupCustomDonationFragment_to_setupAmountsFragment)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        when (state.fixedAmountCount) {
                            1 -> safeBinding.oneAmountButton.isChecked = true
                            2 -> safeBinding.twoAmountButton.isChecked = true
                            3 -> safeBinding.threeAmountButton.isChecked = true
                            else -> safeBinding.fourAmountButton.isChecked = true
                        }
                        if (safeBinding.customAmountSwitch.isChecked != state.customAmountEnabled) {
                            safeBinding.customAmountSwitch.isChecked = state.customAmountEnabled
                        }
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
}
