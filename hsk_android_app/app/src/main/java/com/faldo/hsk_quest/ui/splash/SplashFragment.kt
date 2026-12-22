package com.faldo.hsk_quest.ui.splash

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.databinding.FragmentSplashBinding
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.util.Constants
import com.faldo.hsk_quest.util.appContainer
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shows the logo, restores the stored session, then routes to Home or Login.
 */
class SplashFragment : Fragment() {

    private var _binding: FragmentSplashBinding? = null
    private val binding get() = _binding!!
    private var offlineDialog: AlertDialog? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_splash_modern
        } else {
            R.layout.fragment_splash
        }
        val view = inflater.inflate(layoutRes, container, false)
        _binding = FragmentSplashBinding.bind(view)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        playIntroAnimation()

        viewLifecycleOwner.lifecycleScope.launch {
            val hasSession = async { appContainer.authRepository.restoreSession() }
            delay(Constants.SPLASH_MIN_DURATION_MS)
            val sessionActive = hasSession.await()
            proceedAfterSplash(sessionActive)
        }
    }

    private fun proceedAfterSplash(hasSession: Boolean) {
        if (!isAdded || _binding == null) return
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.splashFragment) return

        if (appContainer.networkMonitor.isOnline()) {
            offlineDialog?.dismiss()
            nav.navigate(
                if (hasSession) R.id.action_splash_to_home else R.id.action_splash_to_login
            )
            return
        }

        binding.progress.visibility = View.INVISIBLE
        offlineDialog?.dismiss()
        offlineDialog = ModernDialogHelper.createConfirmDialog(
            context = requireContext(),
            title = getString(R.string.common_no_internet_title),
            message = getString(R.string.splash_offline_msg),
            positiveText = getString(R.string.common_retry),
            negativeText = if (hasSession) getString(R.string.common_continue_offline) else null,
            iconRes = R.drawable.ic_modern_info,
            iconTintRes = R.color.modern_sky,
            cancelable = false,
            onPositive = {
                _binding?.progress?.visibility = View.VISIBLE
                proceedAfterSplash(hasSession)
            },
            onNegative = if (hasSession) {
                {
                    if (isAdded && findNavController().currentDestination?.id == R.id.splashFragment) {
                        findNavController().navigate(R.id.action_splash_to_home)
                    }
                }
            } else {
                null
            },
        ).also { it.show() }
    }

    private fun playIntroAnimation() {
        binding.tvLogo.apply {
            scaleX = 0.6f
            scaleY = 0.6f
            alpha = 0f
            animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600).start()
        }
        listOf(binding.tvAppName, binding.tvTagline).forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = 24f
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(300L + i * 150L).setDuration(450).start()
        }
    }

    override fun onDestroyView() {
        offlineDialog?.dismiss()
        offlineDialog = null
        super.onDestroyView()
        _binding = null
    }
}
