package com.faldo.hsk_quest.ui.pet

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.databinding.ItemPetCardBinding
import com.faldo.hsk_quest.engine.PetBuffCatalog
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.rarityCardRes
import com.faldo.hsk_quest.util.SpriteAnimator
import com.faldo.hsk_quest.util.UiLocaleMapper

/**
 * Adapter for browsing and equipping rarity-sorted companions in the Sanctuary roster grid.
 */
class PetAdapter(
    private val onEquipClick: (PetItem) -> Unit,
) : ListAdapter<PetItem, PetAdapter.PetViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PetViewHolder {
        val layoutRes = if (parent.context.isModernTheme()) {
            R.layout.item_pet_modern
        } else {
            R.layout.item_pet_card
        }
        val view = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
        return PetViewHolder(ItemPetCardBinding.bind(view), onEquipClick)
    }

    override fun onBindViewHolder(holder: PetViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class PetViewHolder(
        private val binding: ItemPetCardBinding,
        private val onEquipClick: (PetItem) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(pet: PetItem) {
            val ctx = binding.root.context
            val isModern = ctx.isModernTheme()
            binding.tvPetThumbName.text = UiLocaleMapper.petSpeciesName(ctx, pet.petType, pet.name)

            val rarityText = UiLocaleMapper.rarityLabel(ctx, pet.rarity)
            val (rarityLabel, rarityColorRes) = when (pet.rarity.lowercase()) {
                "secret" -> (if (isModern) rarityText else "🔮 $rarityText") to
                    (if (isModern) R.color.modern_crimson else R.color.hq_crimson)
                "legendary" -> (if (isModern) rarityText else "🟡 $rarityText") to
                    (if (isModern) R.color.modern_accent_ivory else R.color.hq_gold)
                "epic" -> (if (isModern) rarityText else "🟣 $rarityText") to
                    (if (isModern) R.color.modern_violet else R.color.hq_violet)
                "rare" -> (if (isModern) rarityText else "🔵 $rarityText") to
                    (if (isModern) R.color.modern_sky else R.color.hq_sky)
                else -> (if (isModern) rarityText else "🟢 $rarityText") to
                    (if (isModern) R.color.modern_jade else R.color.hq_jade)
            }
            binding.tvPetThumbRarity.text = rarityLabel
            binding.tvPetThumbRarity.setTextColor(ContextCompat.getColor(ctx, rarityColorRes))
            binding.cardPetRoot.setBackgroundResource(ctx.rarityCardRes(pet.rarity))

            val buffTitle = UiLocaleMapper.petBuffTitle(ctx, pet.petType, pet.buffType)
            val buffSummary = UiLocaleMapper.petBuffSummary(ctx, pet.petType, pet.buffType)
            binding.tvPetThumbBuffTitle.text = if (isModern) buffTitle else "✨ $buffTitle"
            if (pet.isSleeping) {
                binding.tvPetThumbBuff.text = if (isModern) {
                    ctx.getString(R.string.pet_inactive_fmt, buffSummary)
                } else {
                    "💤 ${ctx.getString(R.string.pet_inactive_fmt, buffSummary)}"
                }
                binding.tvPetThumbBuff.setTextColor(
                    ContextCompat.getColor(ctx, if (isModern) R.color.modern_text_muted else R.color.hq_text_muted)
                )
            } else {
                binding.tvPetThumbBuff.text = buffSummary
                binding.tvPetThumbBuff.setTextColor(
                    ContextCompat.getColor(ctx, if (isModern) R.color.modern_text_secondary else R.color.hq_text_secondary)
                )
            }

            val affInt = pet.affection.toInt().coerceIn(0, 100)
            binding.progressThumbAffection.progress = affInt
            binding.progressThumbAffection.setIndicatorColor(
                ContextCompat.getColor(
                    ctx,
                    when {
                        pet.isSleeping && isModern -> R.color.modern_crimson
                        pet.isSleeping -> R.color.hq_crimson
                        isModern -> R.color.modern_accent_ivory
                        else -> R.color.hq_gold
                    },
                )
            )
            binding.tvThumbAffection.text = if (isModern) "$affInt/100" else "♥ $affInt/100"

            val activeBadgeColor = if (isModern) R.color.modern_accent_ivory else R.color.hq_gold
            val sleepBadgeColor = if (isModern) R.color.modern_crimson else R.color.hq_crimson
            when {
                pet.isActive -> {
                    binding.tvPetThumbStatus.visibility = View.VISIBLE
                    binding.tvPetThumbStatus.text = when {
                        pet.isSleeping && isModern -> ctx.getString(R.string.pet_status_sleep)
                        pet.isSleeping -> "★ ${ctx.getString(R.string.pet_status_sleep)}"
                        isModern -> ctx.getString(R.string.common_active)
                        else -> "★ ${ctx.getString(R.string.common_active)}"
                    }
                    binding.tvPetThumbStatus.setTextColor(
                        ContextCompat.getColor(ctx, if (pet.isSleeping) sleepBadgeColor else activeBadgeColor)
                    )
                }
                pet.isSleeping -> {
                    binding.tvPetThumbStatus.visibility = View.VISIBLE
                    binding.tvPetThumbStatus.text = if (isModern) ctx.getString(R.string.pet_status_rest) else "💤 ${ctx.getString(R.string.pet_status_rest)}"
                    binding.tvPetThumbStatus.setTextColor(ContextCompat.getColor(ctx, sleepBadgeColor))
                }
                else -> {
                    binding.tvPetThumbStatus.visibility = View.GONE
                }
            }

            val drawableRes = SpriteAnimator.resolvePetDrawable(ctx, pet.petType, pet.spriteKey)
            val frames = SpriteAnimator.loadFrames(
                imageView = binding.ivPetThumb,
                drawableRes = drawableRes,
                rows = 3,
                cols = 4,
                targetRow = 0,
                frameCount = 1,
            )
            if (frames.isNotEmpty()) {
                binding.ivPetThumb.setImageBitmap(frames[0])
            } else {
                binding.ivPetThumb.setImageResource(drawableRes)
            }

            if (pet.isActive) {
                binding.btnEquipThumb.text = if (isModern) ctx.getString(R.string.pet_equipped) else "${ctx.getString(R.string.pet_equipped)} ★"
                binding.btnEquipThumb.isEnabled = false
                binding.btnEquipThumb.setOnClickListener(null)
                binding.cardPetRoot.setOnClickListener(null)
                binding.btnEquipThumb.setTextColor(
                    ContextCompat.getColor(ctx, if (isModern) R.color.modern_accent_ivory else R.color.hq_gold)
                )
                binding.btnEquipThumb.strokeColor = ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, if (isModern) R.color.modern_hairline_strong else R.color.hq_stroke_gold)
                )
            } else {
                binding.btnEquipThumb.text = ctx.getString(R.string.pet_equip)
                binding.btnEquipThumb.isEnabled = true
                binding.btnEquipThumb.setTextColor(
                    ContextCompat.getColor(ctx, if (isModern) R.color.modern_text_primary else R.color.hq_text_primary)
                )
                binding.btnEquipThumb.strokeColor = ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, rarityColorRes)
                )
                binding.btnEquipThumb.setOnClickListener {
                    onEquipClick(pet)
                }
                binding.cardPetRoot.setOnClickListener {
                    onEquipClick(pet)
                }
            }
        }
    }

    companion object DiffCallback : DiffUtil.ItemCallback<PetItem>() {
        override fun areItemsTheSame(oldItem: PetItem, newItem: PetItem): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: PetItem, newItem: PetItem): Boolean =
            oldItem == newItem
    }
}
