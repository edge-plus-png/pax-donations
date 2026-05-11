package uk.edge.donations.ui.launch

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
import uk.edge.donations.databinding.FragmentLaunchRouterBinding
import uk.edge.donations.ui.common.AppViewModelFactory
import uk.edge.donations.ui.common.appContainer

class LaunchRouterFragment : Fragment() {
    private var binding: FragmentLaunchRouterBinding? = null
    private val viewModel: LaunchViewModel by viewModels { AppViewModelFactory(appContainer) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentLaunchRouterBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    if (state.ready) {
                        findNavController().navigate(
                            when (state.destination) {
                                LaunchDestination.PAIRING -> R.id.action_launchRouterFragment_to_pairingFragment
                                LaunchDestination.HOME -> R.id.action_launchRouterFragment_to_donationHomeFragment
                            },
                        )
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
