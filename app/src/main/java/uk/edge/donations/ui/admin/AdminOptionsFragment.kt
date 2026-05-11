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
import uk.edge.donations.databinding.FragmentAdminOptionsBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class AdminOptionsFragment : Fragment() {
    private var binding: FragmentAdminOptionsBinding? = null
    private val viewModel: AdminOptionsViewModel by viewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentAdminOptionsBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        safeBinding.openReportButton.setOnClickListener {
            findNavController().navigate(R.id.action_adminOptionsFragment_to_adminReportFragment)
        }
        safeBinding.openConnectivityButton.setOnClickListener {
            findNavController().navigate(R.id.action_adminOptionsFragment_to_adminConnectivityFragment)
        }
        safeBinding.openSettingsButton.setOnClickListener {
            findNavController().navigate(R.id.action_adminOptionsFragment_to_adminSettingsFragment)
        }
        safeBinding.openHistoryButton.setOnClickListener {
            findNavController().navigate(R.id.action_adminOptionsFragment_to_adminHistoryFragment)
        }
        safeBinding.openRefundButton.setOnClickListener {
            findNavController().navigate(R.id.action_adminOptionsFragment_to_adminRefundFragment)
        }
        safeBinding.exitAppButton.setOnClickListener {
            requireActivity().finishAffinity()
        }
        safeBinding.returnButton.setOnClickListener {
            findNavController().popBackStack()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    safeBinding.openReportButton.visibility = if (state.reportsEnabled) View.VISIBLE else View.GONE
                    safeBinding.openSettingsButton.visibility = if (state.settingsEnabled) View.VISIBLE else View.GONE
                    safeBinding.openHistoryButton.visibility = if (state.historyEnabled) View.VISIBLE else View.GONE
                    safeBinding.openConnectivityButton.visibility = if (state.connectivityEnabled) View.VISIBLE else View.GONE
                    safeBinding.openRefundButton.visibility = if (state.refundsEnabled) View.VISIBLE else View.GONE
                    safeBinding.exitAppButton.visibility = if (state.exitAppEnabled) View.VISIBLE else View.GONE
                }
            }
        }
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }
}
