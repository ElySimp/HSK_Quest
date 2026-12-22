package com.faldo.hsk_quest.ui.quest

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.faldo.hsk_quest.HskQuestApp
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.DailyQuestItemResponse
import com.faldo.hsk_quest.databinding.ItemQuestCardBinding
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrColor
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.UiLocaleMapper

/**
 * Adapter rendering today's Daily Quests, live progress bars, Diamond/Coin rewards, and claim actions.
 */
class QuestAdapter(
    private val onClaimClick: (DailyQuestItemResponse) -> Unit,
    private val onGoClick: (DailyQuestItemResponse) -> Unit = {},
) : ListAdapter<DailyQuestItemResponse, QuestAdapter.QuestViewHolder>(DiffCallback) {

    var claimingKey: String? = null
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QuestViewHolder {
        val layoutRes = if (parent.context.isModernTheme()) {
            R.layout.item_quest_modern
        } else {
            R.layout.item_quest_card
        }
        val root = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
        return QuestViewHolder(ItemQuestCardBinding.bind(root)) { claimingKey }
    }

    override fun onBindViewHolder(holder: QuestViewHolder, position: Int) {
        holder.bind(getItem(position), onClaimClick, onGoClick)
    }

    class QuestViewHolder(
        private val binding: ItemQuestCardBinding,
        private val currentClaimingKey: () -> String?,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(
            quest: DailyQuestItemResponse,
            onClaimClick: (DailyQuestItemResponse) -> Unit,
            onGoClick: (DailyQuestItemResponse) -> Unit,
        ) {
            bindQuestCard(binding, quest, currentClaimingKey(), onClaimClick, onGoClick)
        }
    }

    companion object DiffCallback : DiffUtil.ItemCallback<DailyQuestItemResponse>() {
        override fun areItemsTheSame(
            oldItem: DailyQuestItemResponse,
            newItem: DailyQuestItemResponse,
        ): Boolean = oldItem.questKey == newItem.questKey

        override fun areContentsTheSame(
            oldItem: DailyQuestItemResponse,
            newItem: DailyQuestItemResponse,
        ): Boolean = oldItem == newItem

        fun bindQuestCard(
            binding: ItemQuestCardBinding,
            quest: DailyQuestItemResponse,
            claimingKey: String?,
            onClaimClick: (DailyQuestItemResponse) -> Unit,
            onGoClick: (DailyQuestItemResponse) -> Unit = {},
        ) {
            val ctx = binding.root.context
            val isModern = ctx.isModernTheme()
            val target = quest.target.coerceAtLeast(1)
            val progress = quest.progress.coerceIn(0, target)

            binding.tvQuestIcon.text = quest.icon.ifBlank { "📜" }
            binding.tvQuestTitle.text = UiLocaleMapper.dailyQuestTitle(ctx, quest.questKey, target, quest.title)
            binding.tvQuestDesc.text = UiLocaleMapper.dailyQuestDesc(ctx, quest.questKey, target, quest.description)
            binding.progressQuest.max = target
            binding.progressQuest.progress = progress
            binding.tvQuestProgress.text = "$progress / $target"

            binding.tvQuestRewards.text = buildString {
                if (quest.rewardDiamonds > 0) {
                    append(if (isModern) ctx.getString(R.string.quest_rewards_gems_fmt, quest.rewardDiamonds) else "+${quest.rewardDiamonds} 💎")
                }
                if (quest.rewardDiamonds > 0 && quest.rewardCoins > 0) {
                    append(if (isModern) " · " else "   ")
                }
                if (quest.rewardCoins > 0) {
                    append(if (isModern) ctx.getString(R.string.quest_rewards_coins_fmt, quest.rewardCoins) else "+${quest.rewardCoins} 🪙")
                }
            }

            if (isModern) {
                binding.root.findViewById<ImageView>(R.id.iv_quest_icon_modern)?.let { iv ->
                    val key = quest.questKey.lowercase()
                    val (iconRes, tintRes) = when {
                        key.startsWith("treasure_dive") || key.startsWith("pet_blackjack") ->
                            R.drawable.ic_modern_cards to R.color.modern_violet
                        key.startsWith("pet_") ->
                            R.drawable.ic_modern_paw to R.color.modern_jade
                        key.startsWith("shop_") ->
                            R.drawable.ic_nav_shop to R.color.modern_accent_ivory
                        key.startsWith("use_item") ->
                            R.drawable.ic_modern_heart_glow to R.color.modern_crimson
                        key.startsWith("daily_bounty") ->
                            R.drawable.ic_modern_star to R.color.modern_accent_ivory
                        else ->
                            R.drawable.ic_modern_sword to R.color.modern_sky
                    }
                    iv.setImageResource(iconRes)
                    iv.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, tintRes))
                }
            }

            val isBusyThis = claimingKey == quest.questKey || claimingKey == "__ALL__"
            val settings = (ctx.applicationContext as? HskQuestApp)?.container?.engineSettingsManager
            if (isModern) {
                binding.btnQuestClaim.cornerRadius = (ctx.resources.displayMetrics.density * 19).toInt()
            }
            binding.btnQuestClaim.attachSpringPress(settings)

            when {
                quest.isClaimed -> {
                    binding.cardQuestRoot.setBackgroundResource(
                        if (isModern) R.drawable.bg_modern_card else R.drawable.bg_card_common_border
                    )
                    binding.cardQuestRoot.alpha = 0.80f
                    binding.progressQuest.setIndicatorColor(
                        ContextCompat.getColor(ctx, if (isModern) R.color.modern_jade else R.color.hq_jade)
                    )
                    binding.btnQuestClaim.text = if (isModern) ctx.getString(R.string.quest_claimed) else "${ctx.getString(R.string.quest_claimed)} ✓"
                    binding.btnQuestClaim.isEnabled = false
                    binding.btnQuestClaim.setOnClickListener(null)
                    binding.btnQuestClaim.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(ctx, if (isModern) R.color.modern_surface_pill else R.color.hq_surface_high)
                    )
                    binding.btnQuestClaim.setTextColor(
                        ContextCompat.getColor(ctx, if (isModern) R.color.modern_jade else R.color.hq_jade)
                    )
                }
                quest.canClaim -> {
                    val accentColor = if (isModern) {
                        ctx.resolveAttrColor(R.attr.hqAccentColor)
                    } else {
                        ContextCompat.getColor(ctx, R.color.hq_gold)
                    }
                    binding.cardQuestRoot.setBackgroundResource(
                        ctx.resolveAttrRes(R.attr.hqCardFeaturedBg, R.drawable.bg_card_gold_border)
                    )
                    binding.cardQuestRoot.alpha = 1.0f
                    binding.progressQuest.setIndicatorColor(accentColor)
                    binding.btnQuestClaim.text = if (isBusyThis) "…" else ctx.getString(R.string.home_claim)
                    binding.btnQuestClaim.isEnabled = !isBusyThis
                    binding.btnQuestClaim.backgroundTintList = ColorStateList.valueOf(accentColor)
                    binding.btnQuestClaim.setTextColor(ContextCompat.getColor(ctx, R.color.hq_bg_deep))
                    binding.btnQuestClaim.setOnClickListener { onClaimClick(quest) }
                }
                else -> {
                    binding.cardQuestRoot.setBackgroundResource(
                        ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)
                    )
                    binding.cardQuestRoot.alpha = 1.0f
                    binding.progressQuest.setIndicatorColor(
                        ContextCompat.getColor(ctx, if (isModern) R.color.modern_sky else R.color.hq_sky)
                    )
                    binding.btnQuestClaim.text = if (isModern) ctx.getString(R.string.quest_go) else "Go →"
                    binding.btnQuestClaim.isEnabled = true
                    binding.btnQuestClaim.setOnClickListener { onGoClick(quest) }
                    binding.btnQuestClaim.backgroundTintList = ColorStateList.valueOf(
                        if (isModern) ContextCompat.getColor(ctx, R.color.modern_surface_raised)
                        else ContextCompat.getColor(ctx, R.color.hq_surface_light)
                    )
                    binding.btnQuestClaim.setTextColor(
                        if (isModern) ctx.resolveAttrColor(R.attr.hqAccentColor)
                        else ContextCompat.getColor(ctx, R.color.hq_gold)
                    )
                }
            }
        }
    }
}
