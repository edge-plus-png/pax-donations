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
import androidx.recyclerview.widget.LinearLayoutManager
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.databinding.FragmentAdminHistoryBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class AdminHistoryFragment : Fragment() {
    private var binding: FragmentAdminHistoryBinding? = null
    private val viewModel: AdminHistoryViewModel by viewModels { AppViewModelFactory(appContainer) }
    private val adapter = AdminHistoryAdapter()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentAdminHistoryBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val safeBinding = binding ?: return
        safeBinding.historyList.layoutManager = LinearLayoutManager(requireContext())
        safeBinding.historyList.adapter = adapter
        safeBinding.backButton.setOnClickListener { findNavController().popBackStack() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    adapter.submitList(state.items)
                    safeBinding.emptyText.visibility = if (state.items.isEmpty()) View.VISIBLE else View.GONE
                    safeBinding.historyList.visibility = if (state.items.isEmpty()) View.GONE else View.VISIBLE
                }
            }
        }
    }

    override fun onDestroyView() {
        binding?.historyList?.adapter = null
        binding = null
        super.onDestroyView()
    }
}
