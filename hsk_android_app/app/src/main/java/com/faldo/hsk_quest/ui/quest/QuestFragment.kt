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
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.DailyQuestItemResponse
import com.faldo.hsk_quest.data.model.DailyQuestListResponse
import com.faldo.hsk_quest.databinding.FragmentQuestBinding
import com.faldo.hsk_quest.databinding.ItemQuestCardBinding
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
        _binding = FragmentQuestBinding.inflate(inflater, container, false)
        return binding.root
    }

    private var lastRenderedQuestSignature: String = ""

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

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
                    viewModel.player.collect { player ->
                        if (player != null) {
                            binding.tvQuestDiamonds.text = "💎 %,d".format(player.stats.diamonds)
                            binding.tvQuestCoins.text = "🪙 %,d".format(player.stats.coins)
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
        binding.cardQuestSummary.visibility = View.VISIBLE
        binding.containerDailyQuests.visibility = View.VISIBLE
        binding.tvQuestDiamonds.text = "💎 %,d".format(daily.totalDiamonds)
        binding.tvQuestCoins.text = "🪙 %,d".format(daily.totalCoins)
        binding.tvQuestDate.text = "UTC ${daily.questDate}"

        val baseTotal = daily.totalBaseQuests.coerceAtLeast(1)
        val completed = daily.completedCount.coerceIn(0, baseTotal)
        binding.progressDailyOverall.max = baseTotal
        binding.progressDailyOverall.progress = completed

        val readySuffix = if (daily.claimableCount > 0) {
            " · ${daily.claimableCount} Ready to Claim"
        } else {
            ""
        }
        binding.tvQuestCompletionSummary.text =
            "$completed / $baseTotal Daily Quests Completed$readySuffix"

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
            val cardBinding = ItemQuestCardBinding.inflate(layoutInflater, container, false)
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
        val allClaimed = daily.quests.isNotEmpty() && daily.quests.all { it.isClaimed }
        when {
            daily.claimableCount > 0 -> {
                binding.btnClaimAllQuests.isEnabled = !isBusy
                binding.btnClaimAllQuests.text = if (isBusy) {
                    "Claiming Rewards..."
                } else {
                    "✨ Claim All (+${daily.claimableDiamonds} 💎)"
                }
            }
            allClaimed -> {
                binding.btnClaimAllQuests.isEnabled = false
                binding.btnClaimAllQuests.text = "✓ All Daily Quests Claimed Today"
            }
            else -> {
                binding.btnClaimAllQuests.isEnabled = false
                binding.btnClaimAllQuests.text = "Complete Quests to Earn 💎"
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastRenderedQuestSignature = ""
        _binding = null
    }
}
