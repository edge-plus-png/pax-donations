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
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.databinding.FragmentAdminPinBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class AdminPinFragment : Fragment() {
    private var binding: FragmentAdminPinBinding? = null
    private val viewModel: AdminPinViewModel by viewModels { AppViewModelFactory(appContainer) }
    private val targetAction: String
        get() = arguments?.getString(ARG_TARGET_ACTION).orEmpty().ifBlank { TARGET_SETTINGS }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentAdminPinBinding.inflate(inflater, container, false)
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

        safeBinding.backButton.setOnClickListener { viewModel.backspace() }
        safeBinding.clearButton.setOnClickListener { viewModel.clear() }
        safeBinding.unlockButton.setOnClickListener { viewModel.submit() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        safeBinding.merchantLabelText.text = state.merchantLabel
                        safeBinding.pinDots.text = "•".repeat(state.pin.length).ifBlank { "----" }
                        safeBinding.errorText.text = state.errorMessage.orEmpty()
                        safeBinding.errorText.visibility = if (state.errorMessage == null) View.GONE else View.VISIBLE
                        safeBinding.unlockButton.isEnabled = state.pin.isNotBlank()
                    }
                }
                launch {
                    viewModel.unlocked.collect {
                        when (targetAction) {
                            TARGET_OPTIONS -> findNavController().navigate(R.id.action_adminPinFragment_to_adminOptionsFragment)
                            TARGET_EXIT_APP -> requireActivity().finishAffinity()
                            else -> findNavController().navigate(R.id.action_adminPinFragment_to_adminSettingsFragment)
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_TARGET_ACTION = "targetAction"
        const val TARGET_OPTIONS = "options"
        const val TARGET_SETTINGS = "settings"
        const val TARGET_EXIT_APP = "exitApp"
    }
}
