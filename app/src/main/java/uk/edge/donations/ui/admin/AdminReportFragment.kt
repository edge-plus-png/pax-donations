package uk.edge.donations.ui.admin

import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import uk.edge.donations.databinding.FragmentAdminReportBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer
import kotlinx.coroutines.launch

class AdminReportFragment : Fragment() {
    private var binding: FragmentAdminReportBinding? = null
    private val viewModel: AdminReportViewModel by viewModels { AppViewModelFactory(appContainer) }
    private var isBindingState = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentAdminReportBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        safeBinding.closeButton.setOnClickListener {
            findNavController().popBackStack()
        }
        safeBinding.dayCloseButton.setOnClickListener {
            viewModel.requestPositiveEndOfDay()
        }
        safeBinding.printTotalsButton.setOnClickListener {
            viewModel.printTotalsSoFar()
        }
        safeBinding.reprintLastZButton.setOnClickListener {
            viewModel.reprintLatestZMarker()
        }
        safeBinding.scheduledZSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (isBindingState) return@setOnCheckedChangeListener
            viewModel.updateScheduledZEnabled(isChecked)
        }
        safeBinding.scheduledZTimeEdit.setOnClickListener { showScheduledTimePicker() }
        safeBinding.scheduledZTimeInputLayout.setOnClickListener { showScheduledTimePicker() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    isBindingState = true
                    val actionsEnabled = !state.isLaunchingZReport && !state.isPrintingTotals
                    safeBinding.dayCloseButton.isEnabled = actionsEnabled
                    safeBinding.printTotalsButton.isEnabled = actionsEnabled
                    safeBinding.reprintLastZButton.isEnabled = actionsEnabled && state.recentZReportMarkers.isNotEmpty()
                    if (safeBinding.scheduledZSwitch.isChecked != state.scheduledZEnabled) {
                        safeBinding.scheduledZSwitch.isChecked = state.scheduledZEnabled
                    }
                    val currentTimeInput = safeBinding.scheduledZTimeEdit.text?.toString().orEmpty()
                    if (currentTimeInput != state.scheduledZTimeInput) {
                        safeBinding.scheduledZTimeEdit.setText(state.scheduledZTimeInput)
                    }
                    safeBinding.scheduledZContainer.visibility =
                        if (state.scheduledZControlsAvailable) View.VISIBLE else View.GONE
                    safeBinding.lateNightCloseContainer.visibility =
                        if (state.lateNightCloseEnabled) View.VISIBLE else View.GONE
                    safeBinding.scheduledZTimeEdit.isEnabled = state.scheduledZEnabled
                    safeBinding.scheduledZTimeInputLayout.isEnabled = state.scheduledZEnabled
                    safeBinding.dayCloseButton.text = getString(
                        if (state.isLaunchingZReport) {
                            uk.edge.donations.R.string.closing_day_in_progress
                        } else {
                            uk.edge.donations.R.string.close_day_action
                        },
                    )
                    safeBinding.printTotalsButton.text = getString(
                        if (state.isPrintingTotals) {
                            uk.edge.donations.R.string.printing_totals_so_far
                        } else {
                            uk.edge.donations.R.string.print_totals_so_far
                        },
                    )
                    isBindingState = false

                    state.feedbackMessage?.let { message ->
                        Snackbar.make(safeBinding.root, message, Snackbar.LENGTH_SHORT)
                            .setBackgroundTint(
                                ContextCompat.getColor(
                                    requireContext(),
                                    if (state.isError) uk.edge.donations.R.color.warning_text else uk.edge.donations.R.color.success_text,
                                ),
                            )
                            .show()
                        viewModel.clearFeedback()
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        viewModel.onScreenResumed()
    }

    private fun showScheduledTimePicker() {
        val state = viewModel.uiState.value
        if (!state.scheduledZControlsAvailable || !state.scheduledZEnabled) return
        val (hour, minute) = parseTime(state.scheduledZTimeInput) ?: (3 to 0)
        TimePickerDialog(
            requireContext(),
            { _, selectedHour, selectedMinute ->
                val value = "%02d:%02d".format(selectedHour, selectedMinute)
                viewModel.updateScheduledZTimeInput(value)
                viewModel.saveScheduledZ(showFeedback = true)
            },
            hour,
            minute,
            true,
        ).show()
    }

    private fun parseTime(value: String): Pair<Int, Int>? {
        val parts = value.trim().split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }
}
