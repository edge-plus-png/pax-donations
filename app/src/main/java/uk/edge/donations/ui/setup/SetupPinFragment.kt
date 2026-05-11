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
import uk.edge.donations.databinding.FragmentSetupPinBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class SetupPinFragment : Fragment() {
    private var binding: FragmentSetupPinBinding? = null
    private val viewModel: SetupViewModel by activityViewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentSetupPinBinding.inflate(inflater, container, false)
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
            button.setOnClickListener { viewModel.appendPinDigit(index) }
        }
        safeBinding.clearButton.setOnClickListener { viewModel.clearPin() }
        safeBinding.backButton.setOnClickListener { viewModel.backspacePin() }
        safeBinding.continueButton.setOnClickListener {
            viewModel.validatePin {
                viewModel.acceptPin()
                findNavController().navigate(R.id.action_setupPinFragment_to_setupConfirmPinFragment)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        safeBinding.pinDots.text = "•".repeat(state.pin.length)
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
