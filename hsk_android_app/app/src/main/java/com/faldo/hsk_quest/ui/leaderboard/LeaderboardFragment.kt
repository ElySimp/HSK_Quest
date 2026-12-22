package com.faldo.hsk_quest.ui.leaderboard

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
import androidx.recyclerview.widget.LinearLayoutManager
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.WeeklyLeaderboardResponse
import com.faldo.hsk_quest.databinding.FragmentLeaderboardBinding
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.util.UiLocaleMapper
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.readableError
import com.faldo.hsk_quest.util.showHqToast
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

class LeaderboardFragment : Fragment() {

    private var _binding: FragmentLeaderboardBinding? = null
    private val binding get() = _binding!!

    private val viewModel: LeaderboardViewModel by viewModels {
        LeaderboardViewModel.factory(appContainer.leaderboardRepository)
    }

    private lateinit var adapter: LeaderboardAdapter
    private var suppressChipCallback = false
    private val numFmt = NumberFormat.getIntegerInstance(Locale.US)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_leaderboard_modern
        } else {
            R.layout.fragment_leaderboard
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentLeaderboardBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = LeaderboardAdapter()
        binding.rvLeaderboard.layoutManager = LinearLayoutManager(requireContext())
        binding.rvLeaderboard.adapter = adapter
        (activity as? MainActivity)?.attachScrollListener(binding.rvLeaderboard)
        binding.rvLeaderboard.applyModernFloatingDockPadding()

        val settings = appContainer.engineSettingsManager
        if (requireContext().isModernTheme()) {
            binding.btnRefreshLeaderboard.cornerRadius = (resources.displayMetrics.density * 17).toInt()
            binding.btnRetryLeaderboard.cornerRadius = (resources.displayMetrics.density * 20).toInt()
        }
        listOf(
            binding.btnRefreshLeaderboard,
            binding.btnRetryLeaderboard,
            binding.chipLeagueBronze,
            binding.chipLeagueSilver,
            binding.chipLeagueGold,
            binding.chipLeagueRadiant,
        ).forEach { it.attachSpringPress(settings) }

        binding.btnRefreshLeaderboard.setOnClickListener {
            viewModel.loadLeaderboard(viewModel.selectedLeague.value)
        }
        binding.btnRetryLeaderboard.setOnClickListener {
            viewModel.loadLeaderboard(viewModel.selectedLeague.value)
        }

        binding.chipGroupLeagues.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressChipCallback) return@setOnCheckedStateChangeListener
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val league = when (checkedId) {
                R.id.chip_league_bronze -> "bronze"
                R.id.chip_league_silver -> "silver"
                R.id.chip_league_gold -> "gold"
                R.id.chip_league_radiant -> "radiant"
                else -> "bronze"
            }
            if (league != viewModel.selectedLeague.value) {
                viewModel.loadLeaderboard(league)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect(::renderState) }
                launch { viewModel.secondsRemaining.collect(::renderCountdown) }
                launch {
                    viewModel.feedbackMessage.collect { msg ->
                        showHqToast(readableError(msg))
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadLeaderboard(viewModel.selectedLeague.value)
    }

    private fun renderState(state: LeaderboardViewModel.UiState) {
        when (state) {
            LeaderboardViewModel.UiState.Loading -> {
                binding.pbLeaderboardLoading.visibility = View.VISIBLE
                binding.rvLeaderboard.visibility = View.GONE
                binding.layoutLeaderboardEmpty.visibility = View.GONE
                binding.layoutLeaderboardError.visibility = View.GONE
                binding.tvResetCountdown.visibility = View.GONE
            }
            is LeaderboardViewModel.UiState.Loaded -> {
                binding.pbLeaderboardLoading.visibility = View.GONE
                binding.layoutLeaderboardError.visibility = View.GONE
                binding.tvResetCountdown.visibility = View.VISIBLE
                bindLeaderboard(state.data)
            }
            is LeaderboardViewModel.UiState.Error -> {
                binding.pbLeaderboardLoading.visibility = View.GONE
                binding.rvLeaderboard.visibility = View.GONE
                binding.layoutLeaderboardEmpty.visibility = View.GONE
                binding.tvResetCountdown.visibility = View.GONE
                binding.layoutLeaderboardError.visibility = View.VISIBLE
                binding.tvLeaderboardErrorMsg.text = readableError(state.message)
            }
        }
    }

    private fun bindLeaderboard(data: WeeklyLeaderboardResponse) {
        // Sync selected chip with server's active league view without re-triggering listener
        val targetChipId = when (data.league.lowercase()) {
            "silver" -> R.id.chip_league_silver
            "gold" -> R.id.chip_league_gold
            "radiant" -> R.id.chip_league_radiant
            else -> R.id.chip_league_bronze
        }
        if (binding.chipGroupLeagues.checkedChipId != targetChipId) {
            suppressChipCallback = true
            binding.chipGroupLeagues.check(targetChipId)
            suppressChipCallback = false
        }

        // Bind player's own league banner (drawable emblem already depicts the tier)
        val (_, leagueLabel, colorRes) = formatLeagueVisuals(data.myLeague)
        binding.tvMyLeagueTitle.text = leagueLabel
        binding.tvMyLeagueTitle.setTextColor(ContextCompat.getColor(requireContext(), colorRes))
        val emblemRes = when (data.myLeague.lowercase()) {
            "radiant" -> R.drawable.ic_league_radiant
            "gold" -> R.drawable.ic_league_gold
            "silver" -> R.drawable.ic_league_silver
            else -> R.drawable.ic_league_bronze
        }
        binding.tvMyLeagueTitle.setCompoundDrawablesRelativeWithIntrinsicBounds(emblemRes, 0, 0, 0)
        binding.tvMyLeagueTitle.compoundDrawablePadding =
            (8 * resources.displayMetrics.density).toInt()

        val isModern = requireContext().isModernTheme()
        val myRank = data.me?.rank
        val myDamage = data.me?.weeklyDamage ?: 0
        binding.tvMyRankValue.text = if (myRank != null && myRank > 0) "#$myRank" else "—"
        binding.tvMyWeeklyDamage.text = if (isModern) {
            "${numFmt.format(myDamage)} DMG"
        } else {
            "⚔️ ${numFmt.format(myDamage)} DMG"
        }

        val rewardText = when {
            data.projectedRewardDiamonds > 0 && !data.projectedRewardTitle.isNullOrBlank() ->
                if (isModern) {
                    getString(R.string.lb_projected_title_fmt, data.projectedRewardDiamonds, data.projectedRewardTitle)
                } else {
                    "Projected: 💎 ${data.projectedRewardDiamonds} · \"${data.projectedRewardTitle}\""
                }
            data.projectedRewardDiamonds > 0 ->
                if (isModern) {
                    getString(R.string.lb_projected_fmt, data.projectedRewardDiamonds)
                } else {
                    "Projected: 💎 ${data.projectedRewardDiamonds} Gems"
                }
            else ->
                getString(R.string.lb_qualify_hint)
        }
        binding.tvProjectedReward.text = rewardText

        val isViewingOwnLeague = data.league.equals(data.myLeague, ignoreCase = true)
        binding.tvLeagueScopeHint.text = if (isViewingOwnLeague) {
            getString(R.string.lb_scope_own_fmt, leagueUnlockHint(data.myLeague))
        } else {
            getString(R.string.lb_scope_other_fmt, formatLeagueVisuals(data.league).second, leagueUnlockHint(data.league))
        }

        if (data.entries.isEmpty()) {
            binding.rvLeaderboard.visibility = View.GONE
            binding.layoutLeaderboardEmpty.visibility = View.VISIBLE
        } else {
            binding.layoutLeaderboardEmpty.visibility = View.GONE
            binding.rvLeaderboard.visibility = View.VISIBLE
            adapter.submitList(data.entries)
        }
    }

    private fun renderCountdown(seconds: Int) {
        val days = seconds / 86_400
        val hours = (seconds % 86_400) / 3_600
        val mins = (seconds % 3_600) / 60
        binding.tvResetCountdown.text = if (requireContext().isModernTheme()) {
            getString(R.string.lb_reset_fmt, days, hours, mins)
        } else {
            "⏳ ${getString(R.string.lb_reset_fmt, days, hours, mins)}"
        }
    }

    private fun formatLeagueVisuals(league: String): Triple<String, String, Int> {
        val label = getString(R.string.lb_league_title_fmt, UiLocaleMapper.leagueLabel(requireContext(), league))
        return when (league.lowercase()) {
            "radiant" -> Triple("👑", label, R.color.hq_violet)
            "gold" -> Triple("🥇", label, R.color.hq_gold)
            "silver" -> Triple("🥈", label, R.color.hq_silver)
            else -> Triple("🥉", label, R.color.hq_bronze)
        }
    }

    private fun leagueUnlockHint(league: String): String =
        when (league.lowercase()) {
            "radiant" -> "Areas 7–9"
            "gold" -> "Area 6"
            "silver" -> "Areas 4–5"
            else -> "Areas 0–3"
        }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
