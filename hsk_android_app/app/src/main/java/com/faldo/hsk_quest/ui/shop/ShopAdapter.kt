package com.faldo.hsk_quest.ui.shop

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.faldo.hsk_quest.HskQuestApp
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.InventoryItem
import com.faldo.hsk_quest.data.model.ShopItem
import com.faldo.hsk_quest.databinding.ItemShopCardBinding
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.util.SpriteAnimator
import com.faldo.hsk_quest.util.UiLocaleMapper

sealed class ShopUiItem {
    data class CatalogEntry(
        val item: ShopItem,
        val ownedQuantity: Int = 0,
        val cartQuantity: Int = 0,
    ) : ShopUiItem()

    data class BagEntry(
        val item: InventoryItem,
    ) : ShopUiItem()
}

class ShopAdapter(
    private val onBuyClicked: (ShopItem) -> Unit = {},
    private val onUseClicked: (InventoryItem) -> Unit = {},
    private val onItemDetailClicked: ((ShopItem, Int) -> Unit)? = null,
    private val onCartDeltaClicked: ((ShopItem, Int) -> Unit)? = null,
    private val onBagTreatClicked: ((InventoryItem) -> Unit)? = null,
) : RecyclerView.Adapter<ShopAdapter.ShopViewHolder>() {

    private var items: List<ShopUiItem> = emptyList()

    val currentList: List<ShopUiItem> get() = items

    override fun getItemCount(): Int = items.size

    fun getItem(position: Int): ShopUiItem = items[position]

    /**
     * Applies item updates synchronously on the main thread so switching stores or Satchel tabs
     * never leaves stale ViewHolders visible for a frame during async diffing.
     */
    @SuppressLint("NotifyDataSetChanged")
    fun submitList(list: List<ShopUiItem>?, commitCallback: Runnable? = null) {
        val oldItems = items
        val newItems = list?.toList().orEmpty()
        items = newItems
        if (oldItems.size == newItems.size && oldItems.indices.all { sameItemId(oldItems[it], newItems[it]) }) {
            for (i in newItems.indices) {
                if (oldItems[i] != newItems[i]) {
                    notifyItemChanged(i)
                }
            }
        } else {
            notifyDataSetChanged()
        }
        commitCallback?.run()
    }

    private fun sameItemId(a: ShopUiItem, b: ShopUiItem): Boolean {
        return when {
            a is ShopUiItem.CatalogEntry && b is ShopUiItem.CatalogEntry -> a.item.id == b.item.id
            a is ShopUiItem.BagEntry && b is ShopUiItem.BagEntry ->
                a.item.itemId == b.item.itemId && a.item.id == b.item.id
            else -> false
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ShopViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        val layoutRes = if (parent.context.isModernTheme()) {
            R.layout.item_shop_modern
        } else {
            R.layout.item_shop_card
        }
        val root = inflater.inflate(layoutRes, parent, false)
        return ShopViewHolder(ItemShopCardBinding.bind(root))
    }

    override fun onBindViewHolder(holder: ShopViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onViewRecycled(holder: ShopViewHolder) {
        holder.stopAnimation()
        super.onViewRecycled(holder)
    }

    inner class ShopViewHolder(private val binding: ItemShopCardBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private var spriteAnimator: SpriteAnimator? = null
        private var boundSpriteKey: String? = null

        fun stopAnimation() {
            spriteAnimator?.stop()
            spriteAnimator = null
            boundSpriteKey = null
            binding.ivItemSprite.setImageDrawable(null)
        }

        private fun bindIconOrSprite(spriteRes: String?, itemId: String, iconEmoji: String) {
            val spriteMeta = SpriteAnimator.resolveShopItemSprite(
                binding.root.context,
                spriteRes,
                itemId,
            )
            if (spriteMeta != null) {
                val key = "${spriteMeta.drawableRes}:${spriteMeta.cols}"
                binding.tvItemIcon.visibility = View.GONE
                binding.ivItemSprite.visibility = View.VISIBLE
                if (boundSpriteKey != key || spriteAnimator == null) {
                    stopAnimation()
                    boundSpriteKey = key
                    spriteAnimator = SpriteAnimator.startHorizontalStripAnimation(
                        imageView = binding.ivItemSprite,
                        drawableRes = spriteMeta.drawableRes,
                        cols = spriteMeta.cols,
                        fps = 8,
                        scaleFactor = 3,
                    )
                }
            } else {
                stopAnimation()
                binding.ivItemSprite.visibility = View.GONE
                binding.tvItemIcon.visibility = View.VISIBLE
                binding.tvItemIcon.text = iconEmoji
            }
        }

        private fun bindHpBadge(hpRestorePct: Int, hpRestore: Int) {
            when {
                hpRestorePct > 0 -> {
                    binding.tvHpBadge.visibility = View.VISIBLE
                    binding.tvHpBadge.text = "+${hpRestorePct}% Max HP"
                }
                hpRestore > 0 -> {
                    binding.tvHpBadge.visibility = View.VISIBLE
                    binding.tvHpBadge.text = "+${hpRestore} HP"
                }
                else -> {
                    binding.tvHpBadge.visibility = View.GONE
                }
            }
        }

        private fun bindValueBadge(item: ShopItem) {
            val isModern = binding.root.context.isModernTheme()
            when {
                item.hpRestore > 0 && item.priceCoins > 0 -> {
                    binding.tvValueBadge.visibility = View.VISIBLE
                    binding.tvValueBadge.text = if (isModern) {
                        "${"%.1f".format(item.hpRestore.toFloat() / item.priceCoins)} HP/c"
                    } else {
                        "⚡ ${"%.1f".format(item.hpRestore.toFloat() / item.priceCoins)} HP/🪙"
                    }
                }
                item.hpRestorePct > 0 -> {
                    binding.tvValueBadge.visibility = View.VISIBLE
                    binding.tvValueBadge.text = if (isModern) binding.root.context.getString(R.string.shop_battle_heal) else "⚡ ${binding.root.context.getString(R.string.shop_battle_heal)}"
                }
                item.affectionBoost > 0 && item.priceCoins > 0 -> {
                    binding.tvValueBadge.visibility = View.VISIBLE
                    binding.tvValueBadge.text = if (isModern) {
                        "${"%.1f".format(item.affectionBoost.toFloat() / item.priceCoins)} Bond/c"
                    } else {
                        "⚡ ${"%.1f".format(item.affectionBoost.toFloat() / item.priceCoins)} ❤️/🪙"
                    }
                }
                else -> {
                    binding.tvValueBadge.visibility = View.GONE
                }
            }
        }

        fun bind(uiItem: ShopUiItem) {
            val ctx = binding.root.context
            val settings = (ctx.applicationContext as? HskQuestApp)?.container?.engineSettingsManager
            if (ctx.isModernTheme()) {
                binding.btnItemAction.cornerRadius = (ctx.resources.displayMetrics.density * 18).toInt()
            }
            binding.btnItemAction.attachSpringPress(settings)
            binding.btnCartMinus.attachSpringPress(settings)
            binding.btnCartPlus.attachSpringPress(settings)
            when (uiItem) {
                is ShopUiItem.CatalogEntry -> {
                    val item = uiItem.item
                    bindIconOrSprite(item.spriteRes, item.id, item.iconEmoji)
                    binding.tvItemName.text = UiLocaleMapper.shopItemName(ctx, item.id, item.name, item.nameZh)
                    binding.tvItemNameZh.text = item.nameZh
                    binding.tvItemDesc.text = UiLocaleMapper.shopItemDesc(ctx, item.id, item.description)

                    // HP badge
                    bindHpBadge(item.hpRestorePct, item.hpRestore)

                    // Affection badge
                    val isModern = ctx.isModernTheme()
                    if (item.affectionBoost > 0) {
                        binding.tvAffectionBadge.visibility = View.VISIBLE
                        binding.tvAffectionBadge.text = if (isModern) ctx.getString(R.string.shop_bond_fmt, item.affectionBoost) else "+${item.affectionBoost} ❤️"
                    } else {
                        binding.tvAffectionBadge.visibility = View.GONE
                    }

                    // Value efficiency badge
                    bindValueBadge(item)

                    // Price tag
                    binding.tvItemPriceTag.visibility = View.VISIBLE
                    binding.tvItemPriceTag.text = when {
                        isModern && item.priceCoins > 0 -> "${item.priceCoins} c"
                        isModern -> "${item.priceDiamonds} g"
                        item.priceCoins > 0 -> "${item.priceCoins} 🪙"
                        else -> "${item.priceDiamonds} 💎"
                    }

                    // Owned count
                    if (uiItem.ownedQuantity > 0) {
                        binding.tvItemOwnedCount.visibility = View.VISIBLE
                        binding.tvItemOwnedCount.text = ctx.getString(R.string.shop_owned_fmt, uiItem.ownedQuantity)
                    } else {
                        binding.tvItemOwnedCount.visibility = View.GONE
                    }

                    // Root click opens item detail popup if configured
                    if (onItemDetailClicked != null) {
                        binding.root.attachSpringPress(settings)
                        binding.root.setOnClickListener {
                            onItemDetailClicked.invoke(item, uiItem.ownedQuantity)
                        }
                    } else {
                        binding.root.setOnClickListener(null)
                    }

                    // Cart stepper or buy button
                    if (onCartDeltaClicked != null) {
                        if (uiItem.cartQuantity <= 0) {
                            binding.layoutCartStepper.visibility = View.GONE
                            binding.btnItemAction.visibility = View.VISIBLE
                            binding.btnItemAction.text = ctx.getString(R.string.shop_add)
                            binding.btnItemAction.isEnabled = true
                            binding.btnItemAction.setOnClickListener {
                                onCartDeltaClicked.invoke(item, 1)
                            }
                        } else {
                            binding.btnItemAction.visibility = View.GONE
                            binding.layoutCartStepper.visibility = View.VISIBLE
                            binding.tvCartQty.text = "${uiItem.cartQuantity}"
                            binding.btnCartMinus.setOnClickListener {
                                onCartDeltaClicked.invoke(item, -1)
                            }
                            binding.btnCartPlus.setOnClickListener {
                                onCartDeltaClicked.invoke(item, 1)
                            }
                        }
                    } else {
                        binding.layoutCartStepper.visibility = View.GONE
                        binding.btnItemAction.visibility = View.VISIBLE
                        binding.btnItemAction.apply {
                            text = if (item.priceCoins > 0) {
                                "${item.priceCoins} 🪙 Buy"
                            } else {
                                "${item.priceDiamonds} 💎 Buy"
                            }
                            isEnabled = true
                            setOnClickListener { onBuyClicked(item) }
                        }
                    }
                }

                is ShopUiItem.BagEntry -> {
                    val inv = uiItem.item
                    bindIconOrSprite(inv.spriteRes, inv.itemId, inv.iconEmoji)
                    binding.tvItemName.text = UiLocaleMapper.shopItemName(ctx, inv.itemId, inv.name, inv.nameZh)
                    binding.tvItemNameZh.text = inv.nameZh
                    binding.tvItemDesc.text = UiLocaleMapper.shopItemDesc(ctx, inv.itemId, inv.description)

                    // HP badge
                    bindHpBadge(inv.hpRestorePct, inv.hpRestore)

                    // Affection badge
                    if (inv.affectionBoost > 0) {
                        binding.tvAffectionBadge.visibility = View.VISIBLE
                        binding.tvAffectionBadge.text = if (ctx.isModernTheme()) ctx.getString(R.string.shop_bond_fmt, inv.affectionBoost) else "+${inv.affectionBoost} ❤️"
                    } else {
                        binding.tvAffectionBadge.visibility = View.GONE
                    }

                    binding.tvValueBadge.visibility = View.GONE
                    binding.tvItemPriceTag.visibility = View.GONE
                    binding.layoutCartStepper.visibility = View.GONE
                    binding.root.setOnClickListener(null)

                    // Quantity in bag
                    binding.tvItemOwnedCount.visibility = View.VISIBLE
                    binding.tvItemOwnedCount.text = ctx.getString(R.string.shop_bag_qty_fmt, inv.quantity)

                    // Use, Battle-Only guard, or Sanctuary redirect button
                    binding.btnItemAction.visibility = View.VISIBLE
                    val isBattlePotion = inv.hpRestorePct > 0 ||
                        inv.itemType == "elixir" ||
                        inv.itemType == "potion"
                    val isPetTreat = inv.itemType == "pet_food" ||
                        (inv.hpRestore <= 0 && inv.hpRestorePct <= 0 && inv.affectionBoost > 0)
                    binding.btnItemAction.apply {
                        when {
                            isBattlePotion -> {
                                text = ctx.getString(R.string.shop_battle_only)
                                isEnabled = false
                                alpha = 0.5f
                                setOnClickListener(null)
                            }
                            isPetTreat && onBagTreatClicked != null -> {
                                text = "${ctx.getString(R.string.title_sanctuary)} ›"
                                isEnabled = true
                                alpha = 1.0f
                                setOnClickListener { onBagTreatClicked.invoke(inv) }
                            }
                            else -> {
                                text = ctx.getString(R.string.shop_use)
                                isEnabled = true
                                alpha = 1.0f
                                setOnClickListener { onUseClicked(inv) }
                            }
                        }
                    }
                }
            }
        }
    }
}
