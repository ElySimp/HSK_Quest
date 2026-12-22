package com.faldo.hsk_quest.ui.quest

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.DailyQuestItemResponse
import com.faldo.hsk_quest.data.model.DailyQuestListResponse
import com.faldo.hsk_quest.databinding.FragmentQuestBinding
import com.faldo.hsk_quest.databinding.ItemQuestCardBinding
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.util.Sfx
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.showHqToast
import kotlinx.coroutines.launch

/**
 * Daily Quest hub where players track daily milestones and claim Diamonds & Coins.
 */
class QuestFragment : Fragment() {

    private var _binding: FragmentQuestBinding? = null
    private val binding get() = _binding!!

    private val viewModel: QuestViewModel by viewModels {
        QuestViewModel.factory(
            appContainer.questRepository,
            appContainer.playerRepository,
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_quest_modern
        } else {
            R.layout.fragment_quest
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentQuestBinding.bind(root)
        return binding.root
    }

    private var lastRenderedQuestSignature: String = ""

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        (activity as? MainActivity)?.attachScrollListener(binding.questRoot)
        binding.questRoot.applyModernFloatingDockPadding()

        val settings = appContainer.engineSettingsManager
        if (requireContext().isModernTheme()) {
            binding.btnClaimAllQuests.cornerRadius = (resources.displayMetrics.density * 20).toInt()
        }
        binding.btnClaimAllQuests.attachSpringPress(settings)
        binding.btnQuestRetry.attachSpringPress(settings)

        binding.btnClaimAllQuests.setOnClickListener {
            viewModel.claimAll()
        }
        binding.btnQuestRetry.setOnClickListener {
            viewModel.loadQuests()
        }

        observeViewModel()
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadQuests()
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    val isModern = requireContext().isModernTheme()
                    viewModel.player.collect { player ->
                        if (player != null) {
                            binding.tvQuestDiamonds.text = if (isModern) "%,d".format(player.stats.diamonds) else "💎 %,d".format(player.stats.diamonds)
                            binding.tvQuestCoins.text = if (isModern) "%,d".format(player.stats.coins) else "🪙 %,d".format(player.stats.coins)
                        }
                    }
                }

                launch {
                    viewModel.dailyQuests.collect { daily ->
                        if (daily != null) {
                            renderDailyQuests(daily)
                        }
                    }
                }

                launch {
                    viewModel.isLoading.collect { loading ->
                        binding.pbQuestLoading.visibility = if (loading) View.VISIBLE else View.GONE
                    }
                }

                launch {
                    viewModel.errorMessage.collect { error ->
                        if (error.isNullOrBlank()) {
                            binding.layoutQuestError.visibility = View.GONE
                            binding.cardQuestSummary.visibility = View.VISIBLE
                            binding.containerDailyQuests.visibility = View.VISIBLE
                        } else {
                            binding.layoutQuestError.visibility = View.VISIBLE
                            binding.tvQuestError.text = error
                            if (viewModel.dailyQuests.value == null) {
                                binding.cardQuestSummary.visibility = View.GONE
                                binding.containerDailyQuests.visibility = View.GONE
                            }
                        }
                    }
                }

                launch {
                    viewModel.claimingKey.collect {
                        val daily = viewModel.dailyQuests.value
                        if (daily != null) {
                            renderDailyQuests(daily)
                        }
                    }
                }

                launch {
                    viewModel.claimSuccessEvent.collect {
                        appContainer.soundPlayer.play(Sfx.COIN)
                    }
                }

                launch {
                    viewModel.feedbackMessage.collect { msg ->
                        showHqToast(msg)
                    }
                }
            }
        }
    }

    private fun renderDailyQuests(daily: DailyQuestListResponse) {
        val isModern = requireContext().isModernTheme()
        binding.cardQuestSummary.visibility = View.VISIBLE
        binding.containerDailyQuests.visibility = View.VISIBLE
        binding.tvQuestDiamonds.text = if (isModern) "%,d".format(daily.totalDiamonds) else "💎 %,d".format(daily.totalDiamonds)
        binding.tvQuestCoins.text = if (isModern) "%,d".format(daily.totalCoins) else "🪙 %,d".format(daily.totalCoins)
        binding.tvQuestDate.text = "UTC ${daily.questDate}"

        val baseTotal = daily.totalBaseQuests.coerceAtLeast(1)
        val completed = daily.completedCount.coerceIn(0, baseTotal)
        binding.progressDailyOverall.max = baseTotal
        binding.progressDailyOverall.progress = completed

        val readySuffix = if (daily.claimableCount > 0) {
            getString(R.string.quest_ready_suffix_fmt, daily.claimableCount)
        } else {
            ""
        }
        binding.tvQuestCompletionSummary.text =
            getString(R.string.quest_summary_fmt, completed, baseTotal, readySuffix)

        val currentClaimingKey = viewModel.claimingKey.value
        updateClaimAllButton(daily, currentClaimingKey != null)

        val sig = "${daily.hashCode()}:$currentClaimingKey"
        if (sig == lastRenderedQuestSignature && binding.containerDailyQuests.childCount == daily.quests.size) {
            return
        }
        lastRenderedQuestSignature = sig

        // Render all 5 quest cards directly inside NestedScrollView so none are clipped
        val container = binding.containerDailyQuests
        container.removeAllViews()
        for (quest in daily.quests) {
            val cardRoot = layoutInflater.inflate(
                if (isModern) R.layout.item_quest_modern else R.layout.item_quest_card,
                container,
                false,
            )
            val cardBinding = ItemQuestCardBinding.bind(cardRoot)
            QuestAdapter.bindQuestCard(
                binding = cardBinding,
                quest = quest,
                claimingKey = currentClaimingKey,
                onClaimClick = { clicked -> viewModel.claimQuest(clicked.questKey) },
                onGoClick = ::navigateToQuestDestination,
            )
            container.addView(cardBinding.root)
        }
    }

    private fun navigateToQuestDestination(quest: DailyQuestItemResponse) {
        val key = quest.questKey.lowercase()
        val destId = when {
            key.startsWith("treasure_dive") ||
                key.startsWith("pet_") -> R.id.petFragment
            key.startsWith("shop_") -> R.id.shopFragment
            key.startsWith("use_item") ||
                key.startsWith("daily_bounty") -> R.id.homeFragment
            else -> R.id.worldMapFragment
        }
        val navOptions = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setPopUpTo(R.id.homeFragment, false)
            .build()
        findNavController().navigate(destId, null, navOptions)
    }

    private fun updateClaimAllButton(daily: DailyQuestListResponse, isBusy: Boolean) {
        val isModern = requireContext().isModernTheme()
        val allClaimed = daily.quests.isNotEmpty() && daily.quests.all { it.isClaimed }
        when {
            daily.claimableCount > 0 -> {
                binding.btnClaimAllQuests.isEnabled = !isBusy
                binding.btnClaimAllQuests.text = when {
                    isBusy -> getString(R.string.quest_claiming)
                    isModern -> getString(R.string.quest_claim_all_fmt, daily.claimableDiamonds)
                    else -> "✨ ${getString(R.string.quest_claim_all_fmt, daily.claimableDiamonds)}"
                }
            }
            allClaimed -> {
                binding.btnClaimAllQuests.isEnabled = false
                binding.btnClaimAllQuests.text = if (isModern) getString(R.string.quest_all_claimed) else "✓ ${getString(R.string.quest_all_claimed)}"
            }
            else -> {
                binding.btnClaimAllQuests.isEnabled = false
                binding.btnClaimAllQuests.text = getString(R.string.quest_complete_cta)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastRenderedQuestSignature = ""
        _binding = null
    }
}
