package com.faldo.hsk_quest.ui.leaderboard

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.LeaderboardEntry
import com.faldo.hsk_quest.databinding.ItemLeaderboardRankBinding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.AvatarLoader
import java.text.NumberFormat
import java.util.Locale

class LeaderboardAdapter :
    ListAdapter<LeaderboardEntry, LeaderboardAdapter.RankViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RankViewHolder {
        val layoutRes = if (parent.context.isModernTheme()) {
            R.layout.item_leaderboard_rank_modern
        } else {
            R.layout.item_leaderboard_rank
        }
        val root = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
        return RankViewHolder(ItemLeaderboardRankBinding.bind(root))
    }

    override fun onBindViewHolder(holder: RankViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class RankViewHolder(
        private val binding: ItemLeaderboardRankBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        private val numFmt = NumberFormat.getIntegerInstance(Locale.US)

        fun bind(entry: LeaderboardEntry) {
            val ctx = binding.root.context
            val isModern = ctx.isModernTheme()

            // Highlight the current player's row with the featured/gold border card
            binding.rankCardRoot.setBackgroundResource(
                if (entry.isMe) {
                    ctx.resolveAttrRes(R.attr.hqCardFeaturedBg, R.drawable.bg_card_gold_border)
                } else {
                    ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)
                }
            )

            if (isModern) {
                val ivMedal = binding.root.findViewById<ImageView>(R.id.iv_rank_medal)
                val ivAvatar = binding.root.findViewById<ImageView>(R.id.iv_rank_avatar)
                val tvMonogram = binding.root.findViewById<TextView>(R.id.tv_rank_monogram)

                when (entry.rank) {
                    1 -> {
                        ivMedal?.visibility = View.VISIBLE
                        ivMedal?.setImageResource(R.drawable.ic_modern_medal_gold)
                        binding.tvRankBadge.visibility = View.GONE
                    }
                    2 -> {
                        ivMedal?.visibility = View.VISIBLE
                        ivMedal?.setImageResource(R.drawable.ic_modern_medal_silver)
                        binding.tvRankBadge.visibility = View.GONE
                    }
                    3 -> {
                        ivMedal?.visibility = View.VISIBLE
                        ivMedal?.setImageResource(R.drawable.ic_modern_medal_bronze)
                        binding.tvRankBadge.visibility = View.GONE
                    }
                    else -> {
                        ivMedal?.visibility = View.GONE
                        binding.tvRankBadge.visibility = View.VISIBLE
                        binding.tvRankBadge.text = "#${entry.rank}"
                        binding.tvRankBadge.textSize = 13.5f
                        binding.tvRankBadge.setTextColor(
                            ContextCompat.getColor(
                                ctx,
                                if (entry.isMe) R.color.modern_accent_ivory else R.color.modern_text_secondary
                            )
                        )
                    }
                }

                tvMonogram?.text = entry.username.firstOrNull()?.uppercaseChar()?.toString() ?: "侠"
                if (ivAvatar != null) {
                    AvatarLoader.loadAvatar(
                        imageView = ivAvatar,
                        fallbackView = tvMonogram,
                        avatarUrl = entry.avatarUrl,
                        userId = entry.userId,
                        fallbackPetType = entry.activePetType,
                        fallbackPetSpriteKey = entry.activePetSpriteKey,
                    )
                }
            } else {
                when (entry.rank) {
                    1 -> {
                        binding.tvRankBadge.text = "🥇"
                        binding.tvRankBadge.textSize = 22f
                        binding.tvRankBadge.setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                    }
                    2 -> {
                        binding.tvRankBadge.text = "🥈"
                        binding.tvRankBadge.textSize = 22f
                        binding.tvRankBadge.setTextColor(ContextCompat.getColor(ctx, R.color.hq_silver))
                    }
                    3 -> {
                        binding.tvRankBadge.text = "🥉"
                        binding.tvRankBadge.textSize = 22f
                        binding.tvRankBadge.setTextColor(ContextCompat.getColor(ctx, R.color.hq_bronze))
                    }
                    else -> {
                        binding.tvRankBadge.text = "#${entry.rank}"
                        binding.tvRankBadge.textSize = 15f
                        binding.tvRankBadge.setTextColor(
                            ContextCompat.getColor(
                                ctx,
                                if (entry.isMe) R.color.hq_gold else R.color.hq_text_secondary
                            )
                        )
                    }
                }
            }

            binding.tvRankUsername.text = entry.username
            binding.tvRankUsername.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    when {
                        isModern && entry.isMe -> R.color.modern_accent_ivory
                        isModern -> R.color.modern_text_primary
                        entry.isMe -> R.color.hq_gold
                        else -> R.color.hq_text_primary
                    }
                )
            )
            binding.tvYouBadge.visibility = if (entry.isMe) View.VISIBLE else View.GONE

            binding.tvRankSubtitle.text = if (entry.highestAreaCleared > 0) {
                ctx.getString(R.string.lb_cleared_fmt, entry.level, entry.highestAreaCleared)
            } else {
                ctx.getString(R.string.lb_challenger_fmt, entry.level)
            }

            binding.tvRankDamage.text = if (isModern) {
                numFmt.format(entry.weeklyDamage)
            } else {
                "⚔️ ${numFmt.format(entry.weeklyDamage)}"
            }
        }
    }

    companion object DiffCallback : DiffUtil.ItemCallback<LeaderboardEntry>() {
        override fun areItemsTheSame(oldItem: LeaderboardEntry, newItem: LeaderboardEntry): Boolean =
            oldItem.userId == newItem.userId

        override fun areContentsTheSame(oldItem: LeaderboardEntry, newItem: LeaderboardEntry): Boolean =
            oldItem == newItem
    }
}
