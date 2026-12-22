package com.faldo.hsk_quest.ui.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.databinding.FragmentRegisterBinding
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.util.Constants
import com.faldo.hsk_quest.util.appContainer
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch

class RegisterFragment : Fragment() {

    private var _binding: FragmentRegisterBinding? = null
    private val binding get() = _binding!!
    private var offlineDialog: AlertDialog? = null

    private val viewModel: AuthViewModel by viewModels {
        AuthViewModel.factory(appContainer.authRepository)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_register_modern
        } else {
            R.layout.fragment_register
        }
        val view = inflater.inflate(layoutRes, container, false)
        _binding = FragmentRegisterBinding.bind(view)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupHskChips()

        binding.btnRegister.attachSpringPress(appContainer.engineSettingsManager)
        binding.btnRegister.setOnClickListener { submit() }
        binding.etUsername.doAfterTextChanged { binding.tvError.visibility = View.GONE }
        binding.etPassword.doAfterTextChanged { binding.tvError.visibility = View.GONE }
        binding.etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        binding.btnGoLogin.setOnClickListener { findNavController().navigateUp() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { state ->
                    renderAuthState(
                        state = state,
                        button = binding.btnRegister,
                        progress = binding.progress,
                        errorView = binding.tvError,
                        inputs = listOf(
                            binding.etUsername,
                            binding.etPassword,
                            binding.chipGroupHsk,
                            binding.btnGoLogin,
                        ),
                    )
                    if (state is AuthViewModel.UiState.Success) {
                        viewModel.consumed()
                        findNavController().navigate(R.id.action_register_to_home)
                    }
                }
            }
        }
    }

    /** Builds one selectable chip per HSK level (1-9); HSK 1 is selected by default. */
    private fun setupHskChips() {
        val group = binding.chipGroupHsk
        group.removeAllViews()
        for (level in Constants.HSK_MIN_LEVEL..Constants.HSK_MAX_LEVEL) {
            val chip = Chip(requireContext()).apply {
                id = View.generateViewId()
                tag = level
                text = getString(R.string.hsk_level_format, level)
                isCheckable = true
                isChecked = level == Constants.HSK_MIN_LEVEL
            }
            group.addView(chip)
        }
    }

    private fun selectedHskLevel(): Int {
        val group = binding.chipGroupHsk
        val chip = group.findViewById<Chip>(group.checkedChipId)
        return (chip?.tag as? Int) ?: Constants.HSK_MIN_LEVEL
    }

    private fun submit() {
        if (!appContainer.networkMonitor.isOnline()) {
            offlineDialog?.dismiss()
            offlineDialog = ModernDialogHelper.createConfirmDialog(
                context = requireContext(),
                title = getString(R.string.common_no_internet_title),
                message = getString(R.string.auth_offline_register_msg),
                positiveText = getString(R.string.common_ok),
                negativeText = null,
                iconRes = R.drawable.ic_modern_info,
                iconTintRes = R.color.modern_sky,
            ).also { it.show() }
            return
        }
        viewModel.register(
            username = binding.etUsername.text?.toString().orEmpty(),
            password = binding.etPassword.text?.toString().orEmpty(),
            hskTarget = selectedHskLevel(),
        )
    }

    override fun onDestroyView() {
        offlineDialog?.dismiss()
        offlineDialog = null
        super.onDestroyView()
        _binding = null
    }
}
