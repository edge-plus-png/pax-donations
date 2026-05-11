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
import uk.edge.donations.databinding.FragmentSetupAmountsBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class SetupAmountsFragment : Fragment() {
    private var binding: FragmentSetupAmountsBinding? = null
    private val viewModel: SetupViewModel by activityViewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentSetupAmountsBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        safeBinding.continueButton.setOnClickListener {
            viewModel.updateAmounts(
                safeBinding.amount1Edit.text?.toString().orEmpty(),
                safeBinding.amount2Edit.text?.toString().orEmpty(),
                safeBinding.amount3Edit.text?.toString().orEmpty(),
                safeBinding.amount4Edit.text?.toString().orEmpty(),
            )
            viewModel.validateAmounts {
                viewModel.finishSetup()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        safeBinding.setupAmountsTitle.setText(
                            if (state.fixedAmountCount == 1) {
                                R.string.setup_single_amount_title
                            } else {
                                R.string.setup_amounts_title
                            },
                        )
                        safeBinding.setupAmountsSubtitle.setText(
                            if (state.fixedAmountCount == 1) {
                                R.string.setup_single_amount_subtitle
                            } else {
                                R.string.setup_amounts_subtitle
                            },
                        )
                        safeBinding.amount1Layout.visibility = View.VISIBLE
                        safeBinding.amount2Layout.visibility = if (state.fixedAmountCount >= 2) View.VISIBLE else View.GONE
                        safeBinding.amount3Layout.visibility = if (state.fixedAmountCount >= 3) View.VISIBLE else View.GONE
                        safeBinding.amount4Layout.visibility = if (state.fixedAmountCount >= 4) View.VISIBLE else View.GONE
                        bindIfChanged(safeBinding.amount1Edit, state.amount1)
                        bindIfChanged(safeBinding.amount2Edit, state.amount2)
                        bindIfChanged(safeBinding.amount3Edit, state.amount3)
                        bindIfChanged(safeBinding.amount4Edit, state.amount4)
                    }
                }
                launch {
                    viewModel.messages.collect { message ->
                        Snackbar.make(safeBinding.root, message, Snackbar.LENGTH_SHORT).show()
                    }
                }
                launch {
                    viewModel.completed.collect {
                        findNavController().navigate(R.id.action_setupAmountsFragment_to_donationHomeFragment)
                    }
                }
            }
        }
    }

    private fun bindIfChanged(editText: com.google.android.material.textfield.TextInputEditText, value: String) {
        if (editText.text?.toString() != value) editText.setText(value)
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }
}
