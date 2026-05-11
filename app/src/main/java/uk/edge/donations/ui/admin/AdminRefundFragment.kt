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
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import uk.edge.donations.databinding.FragmentAdminRefundBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class AdminRefundFragment : Fragment() {
    private var binding: FragmentAdminRefundBinding? = null
    private val viewModel: AdminRefundViewModel by viewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentAdminRefundBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        safeBinding.startRefundButton.setOnClickListener {
            viewModel.startRefund(safeBinding.refundAmountEdit.text?.toString().orEmpty())
        }
        safeBinding.closeButton.setOnClickListener {
            findNavController().popBackStack()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        safeBinding.terminalLabelText.text = state.terminalLabel
                        safeBinding.startRefundButton.isEnabled = !state.isProcessing && !state.isPrinting
                        safeBinding.refundAmountEdit.isEnabled = !state.isProcessing && !state.isPrinting
                        safeBinding.startRefundButton.text = when {
                            state.isPrinting -> getString(uk.edge.donations.R.string.printing_refund_receipt)
                            state.isProcessing -> getString(uk.edge.donations.R.string.starting_positive_refund)
                            else -> getString(uk.edge.donations.R.string.start_positive_refund)
                        }
                    }
                }
                launch {
                    viewModel.messages.collect { feedback ->
                        if (feedback.clearAmount) safeBinding.refundAmountEdit.text?.clear()
                        Snackbar.make(safeBinding.root, feedback.message, Snackbar.LENGTH_SHORT).show()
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
