package com.faldo.hsk_quest.ui.shop

import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.faldo.hsk_quest.HskQuestApp
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.InventoryItem
import com.faldo.hsk_quest.data.model.ShopItem
import com.faldo.hsk_quest.databinding.FragmentShopBinding
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernSheetChrome
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrColor
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.Sfx
import com.faldo.hsk_quest.util.SpriteAnimator
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.readableError
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/**
 * Imperial Market Hub, Specialty Store Catalog, Item Detail Inspector, and Multi-Item Cart Checkout.
 */
class ShopFragment : Fragment() {

    private var _binding: FragmentShopBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ShopViewModel by viewModels {
        val container = (requireActivity().application as HskQuestApp).container
        ShopViewModel.factory(
            shopRepository = container.shopRepository,
            playerRepository = container.playerRepository,
        )
    }

    private lateinit var adapter: ShopAdapter
    private var merchantAnimator: SpriteAnimator? = null
    private var detailSheet: BottomSheetDialog? = null
    private var detailAnimator: SpriteAnimator? = null
    private val checkoutRowAnimators = mutableListOf<SpriteAnimator>()
    private var lastRenderedMode: ShopScreenMode? = null

    private val loadingTips = listOf(
        "💡 Economy Tip: Higher-tier dishes like Peking Roast Duck restore 10.0 HP per Coin — 2.5x more efficient than Warm Rice Balls!",
        "💡 Combat Tip: Red Alchemical Potions heal 25%–100% of your Max HP directly inside quiz battles without wasting a turn!",
        "💡 Companion Tip: Keep your active Pet's Affection above 25% in the Sanctuary so its combat buff stays active!",
        "💡 Culinary Tip: Imperial Hotpot restores +1,040 Hero HP for 130 Coins (8.0 HP/Coin) — ideal for high-level adventurers!",
        "💡 Sanctuary Tip: Jade Bamboo Shoots restore a full +100 Pet Affection for only 70 Coins (1.43 ❤️/Coin)!",
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_shop_modern
        } else {
            R.layout.fragment_shop
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentShopBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupHubAndNavigation()
        startMerchantAnimation()
        setupRecyclerView()
        observeViewModel()

        (activity as? MainActivity)?.attachScrollListener(binding.layoutShopHub)
        binding.layoutShopHub.applyModernFloatingDockPadding()
        binding.rvShopItems.applyModernFloatingDockPadding()
        if (requireContext().isModernTheme()) {
            (binding.cardFloatingCheckoutBar.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = dp(80)
                binding.cardFloatingCheckoutBar.layoutParams = lp
            }
            (binding.btnConfirmCheckout.parent as? ViewGroup)?.let { row ->
                (row.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                    lp.bottomMargin = dp(80)
                    row.layoutParams = lp
                }
            }
        }
    }

    private fun setupHubAndNavigation() {
        binding.btnShopBack.setOnClickListener {
            viewModel.navigateBack()
        }

        binding.btnShopRetry.setOnClickListener {
            viewModel.loadData(force = true)
        }

        binding.btnShopCart.setOnClickListener {
            viewModel.openCheckout()
        }

        binding.cardStorePotions.setOnClickListener {
            viewModel.openStore(ShopFilter.ELIXIR)
        }

        binding.cardStoreFood.setOnClickListener {
            viewModel.openStore(ShopFilter.FOOD)
        }

        binding.cardStorePetFood.setOnClickListener {
            viewModel.openStore(ShopFilter.PET_FOOD)
        }

        binding.cardStoreBag.setOnClickListener {
            viewModel.openStore(ShopFilter.BAG)
        }

        val settings = appContainer.engineSettingsManager
        listOf(
            binding.btnShopBack,
            binding.btnShopRetry,
            binding.btnShopCart,
            binding.cardStorePotions,
            binding.cardStoreFood,
            binding.cardStorePetFood,
            binding.cardStoreBag,
            binding.btnFeedInSanctuary,
            binding.btnProceedCheckout,
            binding.btnClearCart,
            binding.btnConfirmCheckout,
        ).forEach { it.attachSpringPress(settings) }

        binding.btnFeedInSanctuary.setOnClickListener {
            val navOptions = androidx.navigation.NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setPopUpTo(R.id.homeFragment, false)
                .setEnterAnim(R.anim.slide_in_left_fade)
                .setExitAnim(R.anim.slide_out_right_fade)
                .setPopEnterAnim(R.anim.slide_in_right_fade)
                .setPopExitAnim(R.anim.slide_out_left_fade)
                .build()
            findNavController().navigate(R.id.petFragment, null, navOptions)
        }

        binding.btnProceedCheckout.setOnClickListener {
            viewModel.openCheckout()
        }

        binding.btnClearCart.setOnClickListener {
            viewModel.clearCart()
        }

        binding.btnConfirmCheckout.setOnClickListener {
            viewModel.checkoutCart()
        }

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (viewModel.isCheckingOut.value) return
                    when (viewModel.screenMode.value) {
                        ShopScreenMode.CHECKOUT, ShopScreenMode.STORE_CATALOG -> {
                            viewModel.navigateBack()
                        }
                        ShopScreenMode.HUB -> {
                            isEnabled = false
                            requireActivity().onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            },
        )
    }

    private fun startMerchantAnimation() {
        val b = _binding ?: return
        merchantAnimator?.stop()
        merchantAnimator = SpriteAnimator.startHorizontalStripAnimation(
            imageView = b.ivMerchantNpc,
            drawableRes = R.drawable.npc_mage_girl,
            cols = 10,
            fps = 8,
            scaleFactor = 3,
        )
    }

    private fun setupRecyclerView() {
        adapter = ShopAdapter(
            onBuyClicked = { item -> viewModel.updateCartQuantity(item.id, 1) },
            onUseClicked = { item -> onUseInventoryItem(item) },
            onItemDetailClicked = { item, ownedQty -> showItemDetailPopup(item, ownedQty) },
            onCartDeltaClicked = { item, delta -> viewModel.updateCartQuantity(item.id, delta) },
            onBagTreatClicked = {
                val navOptions = androidx.navigation.NavOptions.Builder()
                    .setLaunchSingleTop(true)
                    .setPopUpTo(R.id.homeFragment, false)
                    .setEnterAnim(R.anim.slide_in_left_fade)
                    .setExitAnim(R.anim.slide_out_right_fade)
                    .setPopEnterAnim(R.anim.slide_in_right_fade)
                    .setPopExitAnim(R.anim.slide_out_left_fade)
                    .build()
                findNavController().navigate(R.id.petFragment, null, navOptions)
            },
        )
        binding.rvShopItems.layoutManager = LinearLayoutManager(requireContext())
        binding.rvShopItems.itemAnimator = null
        binding.rvShopItems.adapter = adapter
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    val isModern = requireContext().isModernTheme()
                    viewModel.coins.collect { coins ->
                        binding.tvShopCoins.text = if (isModern) "%,d".format(coins) else "🪙 %,d".format(coins)
                        renderCartAndCheckoutUi()
                    }
                }

                launch {
                    val isModern = requireContext().isModernTheme()
                    viewModel.diamonds.collect { diamonds ->
                        binding.tvShopDiamonds.text = if (isModern) "%,d".format(diamonds) else "💎 %,d".format(diamonds)
                        renderCartAndCheckoutUi()
                    }
                }

                launch {
                    val isModern = requireContext().isModernTheme()
                    viewModel.hp.collect { hp ->
                        val maxHp = viewModel.maxHp.value
                        binding.tvShopHp.text = if (isModern) "$hp/$maxHp" else "❤️ $hp/$maxHp"
                    }
                }

                launch {
                    val isModern = requireContext().isModernTheme()
                    viewModel.maxHp.collect { maxHp ->
                        val hp = viewModel.hp.value
                        binding.tvShopHp.text = if (isModern) "$hp/$maxHp" else "❤️ $hp/$maxHp"
                    }
                }

                launch {
                    viewModel.screenState.collect { state ->
                        renderScreenState(state)
                    }
                }

                launch {
                    viewModel.cart.collect {
                        renderCartAndCheckoutUi()
                    }
                }

                launch {
                    viewModel.catalogItems.collect {
                        renderCartAndCheckoutUi()
                    }
                }

                launch {
                    val isModern = requireContext().isModernTheme()
                    viewModel.inventoryItems.collect { inv ->
                        val totalOwned = inv.sumOf { it.quantity }
                        val ownedLabel = getString(R.string.shop_owned_fmt, totalOwned)
                        val emptyLabel = getString(R.string.shop_empty_title)
                        binding.tvHubBagCount.text = when {
                            isModern && totalOwned > 0 -> ownedLabel
                            isModern -> emptyLabel
                            totalOwned > 0 -> "$ownedLabel →"
                            else -> "$emptyLabel →"
                        }
                    }
                }

                launch {
                    viewModel.isLoading.collect { loading ->
                        binding.pbShopLoading.visibility = if (loading) View.VISIBLE else View.GONE
                    }
                }

                launch {
                    viewModel.isCheckingOut.collect { checkingOut ->
                        updateCheckoutBlurOverlay(checkingOut)
                    }
                }

                launch {
                    viewModel.message.collect { msg ->
                        showHqToast(msg)
                    }
                }
            }
        }
    }

    private fun renderScreenState(state: ShopScreenState) {
        val isModeTransition = lastRenderedMode != null && lastRenderedMode != state.mode
        lastRenderedMode = state.mode
        when (state.mode) {
            ShopScreenMode.HUB -> {
                binding.btnShopBack.visibility = View.GONE
                binding.layoutShopCatalog.visibility = View.GONE
                binding.layoutShopCheckout.visibility = View.GONE
                adapter.submitList(emptyList())
                binding.layoutShopHub.visibility = View.VISIBLE
                if (isModeTransition) {
                    animateShopContainer(binding.layoutShopHub)
                }
            }
            ShopScreenMode.STORE_CATALOG -> {
                val isModern = requireContext().isModernTheme()
                binding.btnShopBack.visibility = View.VISIBLE
                binding.btnShopBack.text = if (isModern) getString(R.string.shop_hub_btn) else "← ${getString(R.string.shop_hub_btn)}"
                binding.layoutShopHub.visibility = View.GONE
                binding.layoutShopCheckout.visibility = View.GONE
                updateStoreHeader(state.filter)

                // Apply rows synchronously before revealing container so old store rows never flash
                adapter.submitList(state.items)
                renderEmptyOrErrorState(state.items, state.filter, state.catalogError)

                val wasHidden = binding.layoutShopCatalog.visibility != View.VISIBLE
                if (wasHidden) {
                    binding.rvShopItems.scrollToPosition(0)
                    binding.layoutShopCatalog.visibility = View.VISIBLE
                    if (isModeTransition) {
                        animateShopContainer(binding.layoutShopCatalog)
                    }
                }
            }
            ShopScreenMode.CHECKOUT -> {
                val isModern = requireContext().isModernTheme()
                binding.btnShopBack.visibility = View.VISIBLE
                binding.btnShopBack.text = if (isModern) getString(R.string.back) else "← ${getString(R.string.back)}"
                binding.layoutShopHub.visibility = View.GONE
                binding.layoutShopCatalog.visibility = View.GONE
                binding.layoutShopCheckout.visibility = View.VISIBLE
                if (isModeTransition) {
                    animateShopContainer(binding.layoutShopCheckout)
                }
            }
        }
        renderCartAndCheckoutUi()
    }

    private fun animateShopContainer(target: View) {
        if (appContainer.engineSettingsManager.reducedMotionEnabled.value) {
            target.alpha = 1f
            target.translationY = 0f
            return
        }
        target.alpha = 0f
        target.translationY = 14f
        target.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220L)
            .start()
    }

    private fun updateStoreHeader(filter: ShopFilter) {
        val isModern = requireContext().isModernTheme()
        when (filter) {
            ShopFilter.ELIXIR -> {
                val title = getString(R.string.shop_wing_potions)
                binding.tvStoreTitle.text = if (isModern) title else "🧪 $title"
                binding.tvStoreSubtitle.text = "${getString(R.string.shop_tap_detail)} · ${getString(R.string.shop_wing_potions_sub)}"
            }
            ShopFilter.FOOD -> {
                val title = getString(R.string.shop_wing_food)
                binding.tvStoreTitle.text = if (isModern) title else "🍜 $title"
                binding.tvStoreSubtitle.text = "${getString(R.string.shop_tap_detail)} · ${getString(R.string.shop_wing_food_sub)}"
            }
            ShopFilter.PET_FOOD -> {
                val title = getString(R.string.shop_wing_treats)
                binding.tvStoreTitle.text = if (isModern) title else "🐾 $title"
                binding.tvStoreSubtitle.text = "${getString(R.string.shop_tap_detail)} · ${getString(R.string.shop_wing_treats_sub)}"
            }
            ShopFilter.BAG -> {
                val title = getString(R.string.shop_wing_bag)
                binding.tvStoreTitle.text = if (isModern) title else "🎒 $title"
                binding.tvStoreSubtitle.text = getString(R.string.shop_wing_bag_sub)
            }
            ShopFilter.ALL -> {
                val title = getString(R.string.shop_specialty_wings)
                binding.tvStoreTitle.text = if (isModern) title else "⛩️ $title"
                binding.tvStoreSubtitle.text = getString(R.string.shop_tap_detail)
            }
        }
    }

    private fun renderCartAndCheckoutUi() {
        val isModern = requireContext().isModernTheme()
        val cartMap = viewModel.cart.value
        val catalogById = viewModel.catalogItems.value.associateBy { it.id }

        val totalQty = cartMap.values.sum()
        binding.btnShopCart.text = if (isModern) "$totalQty" else "🛒 $totalQty"

        var totalCoins = 0
        var totalDiamonds = 0
        var totalFlatHp = 0
        var totalPotionsCount = 0
        var totalAffection = 0

        for ((itemId, qty) in cartMap) {
            val item = catalogById[itemId] ?: continue
            totalCoins += item.priceCoins * qty
            totalDiamonds += item.priceDiamonds * qty
            totalFlatHp += item.hpRestore * qty
            if (item.hpRestorePct > 0) totalPotionsCount += qty
            totalAffection += item.affectionBoost * qty
        }

        val costParts = mutableListOf<String>()
        if (totalCoins > 0) costParts.add(if (isModern) "%,d Coins".format(totalCoins) else "%,d 🪙".format(totalCoins))
        if (totalDiamonds > 0) costParts.add(if (isModern) "%,d Gems".format(totalDiamonds) else "%,d 💎".format(totalDiamonds))
        val costText = if (costParts.isEmpty()) (if (isModern) "0 Coins" else "0 🪙") else costParts.joinToString(" + ")

        // Floating checkout bar in Store Catalog
        val showFloatingBar = viewModel.screenMode.value == ShopScreenMode.STORE_CATALOG &&
            viewModel.filter.value != ShopFilter.BAG &&
            totalQty > 0
        binding.cardFloatingCheckoutBar.visibility = if (showFloatingBar) View.VISIBLE else View.GONE
        binding.tvFloatingCartSummary.text = if (isModern) "$totalQty Item(s) · $costText" else "🛒 $totalQty Item(s) · $costText"

        // Populate Checkout Screen if visible
        if (viewModel.screenMode.value == ShopScreenMode.CHECKOUT) {
            populateCheckoutRows(cartMap, catalogById)
            binding.tvCheckoutTotalItems.text = "Total Provisions: $totalQty item(s)"

            val benefitParts = mutableListOf<String>()
            if (totalFlatHp > 0) benefitParts.add("+$totalFlatHp Hero HP")
            if (totalPotionsCount > 0) benefitParts.add("${totalPotionsCount}x % Max HP Battle Potion(s)")
            if (totalAffection > 0) benefitParts.add(if (isModern) "+$totalAffection Pet Bond" else "+$totalAffection ❤️ Pet Affection")
            binding.tvCheckoutTotalHeal.text = if (benefitParts.isNotEmpty()) {
                "Total Value: ${benefitParts.joinToString(" · ")}"
            } else {
                "Total Value: —"
            }

            binding.tvCheckoutTotalCost.text = "Total Cost: $costText"

            val remCoins = viewModel.coins.value - totalCoins
            val remDiamonds = viewModel.diamonds.value - totalDiamonds
            val canAfford = remCoins >= 0 && remDiamonds >= 0
            binding.tvCheckoutBalanceAfter.text = when {
                isModern && canAfford -> "Balance After: %,d Coins · %,d Gems".format(remCoins, remDiamonds)
                isModern -> "Insufficient Funds · Balance After: %,d Coins · %,d Gems".format(remCoins, remDiamonds)
                canAfford -> "Balance After Payment: %,d 🪙 · %,d 💎".format(remCoins, remDiamonds)
                else -> "⚠️ Insufficient Funds! Balance After: %,d 🪙 · %,d 💎".format(remCoins, remDiamonds)
            }
            binding.tvCheckoutBalanceAfter.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    when {
                        canAfford && isModern -> R.color.modern_text_secondary
                        canAfford -> R.color.hq_text_secondary
                        isModern -> R.color.modern_crimson
                        else -> R.color.hq_crimson
                    },
                ),
            )
            binding.btnConfirmCheckout.isEnabled = canAfford && totalQty > 0
        }
    }

    private fun populateCheckoutRows(
        cartMap: Map<String, Int>,
        catalogById: Map<String, ShopItem>,
    ) {
        checkoutRowAnimators.forEach { it.stop() }
        checkoutRowAnimators.clear()

        val container = binding.llCheckoutItems
        container.removeAllViews()
        val ctx = requireContext()
        val settings = appContainer.engineSettingsManager
        val cardBgRes = ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)
        val statBgRes = ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)

        for ((itemId, qty) in cartMap) {
            val item = catalogById[itemId] ?: continue
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(cardBgRes)
                val pad = dp(10)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = dp(8)
                }
            }

            val iconBox = FrameLayout(ctx).apply {
                setBackgroundResource(statBgRes)
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            }
            val spriteMeta = SpriteAnimator.resolveShopItemSprite(ctx, item.spriteRes, item.id)
            if (spriteMeta != null) {
                val iv = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
                }
                iconBox.addView(iv)
                checkoutRowAnimators.add(
                    SpriteAnimator.startHorizontalStripAnimation(
                        imageView = iv,
                        drawableRes = spriteMeta.drawableRes,
                        cols = spriteMeta.cols,
                        fps = 8,
                        scaleFactor = 3,
                    )
                )
            } else {
                val tvIcon = TextView(ctx).apply {
                    text = item.iconEmoji
                    textSize = 22f
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER,
                    )
                }
                iconBox.addView(tvIcon)
            }
            row.addView(iconBox)

            val infoCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(10)
                }
            }

            val tvTitle = TextView(ctx).apply {
                text = item.name
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
                textSize = 13f
                isSingleLine = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.BOLD)
            }
            infoCol.addView(tvTitle)

            val unitCost = if (item.priceCoins > 0) "${item.priceCoins} 🪙" else "${item.priceDiamonds} 💎"
            val subTotal = if (item.priceCoins > 0) {
                "${item.priceCoins * qty} 🪙"
            } else {
                "${item.priceDiamonds * qty} 💎"
            }
            val tvSub = TextView(ctx).apply {
                text = "${item.nameZh}  ·  $unitCost × $qty = $subTotal"
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                textSize = 11f
                isSingleLine = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            infoCol.addView(tvSub)
            row.addView(infoCol)

            // Stepper controls
            val stepper = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val btnMinus = TextView(ctx).apply {
                text = "−"
                gravity = Gravity.CENTER
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                setBackgroundResource(statBgRes)
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                attachSpringPress(settings)
                setOnClickListener { viewModel.updateCartQuantity(item.id, -1) }
            }
            val tvQty = TextView(ctx).apply {
                text = "$qty"
                gravity = Gravity.CENTER
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
                minWidth = dp(26)
            }
            val btnPlus = TextView(ctx).apply {
                text = "+"
                gravity = Gravity.CENTER
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                setBackgroundResource(statBgRes)
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                attachSpringPress(settings)
                setOnClickListener { viewModel.updateCartQuantity(item.id, 1) }
            }

            stepper.addView(btnMinus)
            stepper.addView(tvQty)
            stepper.addView(btnPlus)
            row.addView(stepper)

            container.addView(row)
        }
    }

    private fun updateCheckoutBlurOverlay(checkingOut: Boolean) {
        val b = _binding ?: return
        if (checkingOut) {
            (requireActivity().application as HskQuestApp).container.soundPlayer.play(Sfx.COIN)
            b.tvShopLoadingTip.text = loadingTips.random()
            b.layoutShopLoadingOverlay.visibility = View.VISIBLE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                b.shopMainContent.setRenderEffect(
                    RenderEffect.createBlurEffect(14f, 14f, Shader.TileMode.CLAMP),
                )
            }
        } else {
            b.layoutShopLoadingOverlay.visibility = View.GONE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                b.shopMainContent.setRenderEffect(null)
            }
        }
    }

    private fun showItemDetailPopup(item: ShopItem, ownedQty: Int) {
        detailSheet?.dismiss()
        detailAnimator?.stop()
        detailAnimator = null

        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val settings = appContainer.engineSettingsManager
        val sheetBgRes = ctx.resolveAttrRes(R.attr.hqSheetBg, R.drawable.bg_card_gold_border)
        val statBgRes = ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
        val sheet = BottomSheetDialog(ctx)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(sheetBgRes)
            val pad = dp(18)
            setPadding(pad, pad, pad, pad)
        }

        // Top row: Icon / Animated Sprite + Name & Category Tag
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val iconBox = FrameLayout(ctx).apply {
            setBackgroundResource(statBgRes)
            layoutParams = LinearLayout.LayoutParams(dp(60), dp(60))
        }

        val spriteMeta = SpriteAnimator.resolveShopItemSprite(ctx, item.spriteRes, item.id)

        if (spriteMeta != null) {
            val iv = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER)
            }
            iconBox.addView(iv)
            detailAnimator = SpriteAnimator.startHorizontalStripAnimation(
                imageView = iv,
                drawableRes = spriteMeta.drawableRes,
                cols = spriteMeta.cols,
                fps = 8,
                scaleFactor = 3,
            )
        } else {
            val tvEmoji = TextView(ctx).apply {
                text = item.iconEmoji
                textSize = 30f
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                )
            }
            iconBox.addView(tvEmoji)
        }
        headerRow.addView(iconBox)

        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }

        val tvName = TextView(ctx).apply {
            text = item.name
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            textSize = 16f
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
        }
        titleCol.addView(tvName)

        val tvNameZh = TextView(ctx).apply {
            text = item.nameZh
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
            textSize = 13f
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(1) }
        }
        titleCol.addView(tvNameZh)

        val categoryLabel = when (item.category) {
            "elixir" -> "🧪 Alchemical Battle Potion"
            "food" -> "🍜 Imperial Human Cuisine"
            "pet_food" -> "🐾 Companion Pet Delicacy"
            else -> "📦 Imperial Provision"
        }
        val categoryBadgeRes = when (item.category) {
            "elixir" -> R.drawable.ic_badge_potion
            "food" -> R.drawable.ic_badge_food
            "pet_food" -> R.drawable.ic_badge_pet_food
            else -> 0
        }
        val tvCategory = TextView(ctx).apply {
            text = categoryLabel
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_secondary))
            textSize = 11f
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            if (categoryBadgeRes != 0) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(categoryBadgeRes, 0, 0, 0)
                compoundDrawablePadding = dp(6)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(2) }
        }
        titleCol.addView(tvCategory)
        headerRow.addView(titleCol)
        root.addView(headerRow)

        // Lore description
        val tvDesc = TextView(ctx).apply {
            text = item.description
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
        }
        root.addView(tvDesc)

        // Stats Breakdown Card
        val statsBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(statBgRes)
            val pad = dp(12)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
        }

        val potionHealedHp = if (item.hpRestorePct > 0) {
            ((viewModel.maxHp.value.coerceAtLeast(100) * item.hpRestorePct) / 100.0).toInt().coerceAtLeast(1)
        } else {
            0
        }

        val effectStr = buildString {
            if (item.hpRestorePct > 0) append("+${item.hpRestorePct}% Max HP (+$potionHealedHp HP Mid-Battle)")
            if (item.hpRestore > 0) {
                if (isNotEmpty()) append(" · ")
                append("+${item.hpRestore} Hero HP (Out-of-Battle Rest)")
            }
            if (item.affectionBoost > 0) {
                if (isNotEmpty()) append(" · ")
                append("+${item.affectionBoost} ❤️ Pet Affection")
            }
        }

        val valueEfficiencyStr = when {
            item.hpRestore > 0 && item.priceCoins > 0 ->
                "🔥 ${"%.1f".format(item.hpRestore.toFloat() / item.priceCoins)} HP per Coin"
            item.hpRestorePct > 0 && item.priceCoins > 0 ->
                "⚡ ${"%.2f".format(potionHealedHp.toFloat() / item.priceCoins)} HP per Coin (In-Battle Emergency Rate)"
            item.affectionBoost > 0 && item.priceCoins > 0 ->
                "🔥 ${"%.1f".format(item.affectionBoost.toFloat() / item.priceCoins)} ❤️ per Coin"
            else -> "💎 Mythical Celestial Delicacy"
        }

        val priceStr = if (item.priceCoins > 0) {
            "${item.priceCoins} Coins 🪙"
        } else {
            "${item.priceDiamonds} Gems 💎"
        }

        val tvStatEffect = TextView(ctx).apply {
            text = "✨ Effect: $effectStr"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
        }
        val tvStatValue = TextView(ctx).apply {
            text = "📊 Value Efficiency: $valueEfficiencyStr"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        }
        val tvStatPrice = TextView(ctx).apply {
            text = "💰 Unit Price: $priceStr   |   🎒 Owned in Satchel: ${ownedQty}x"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_secondary))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        }

        statsBox.addView(tvStatEffect)
        statsBox.addView(tvStatValue)
        statsBox.addView(tvStatPrice)
        root.addView(statsBox)

        // Interactive Cart Stepper Row inside Popup
        val stepperRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14) }
        }

        val tvCartLabel = TextView(ctx).apply {
            text = "Quantity in Cart:"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        stepperRow.addView(tvCartLabel)

        val tvPopupQty = TextView(ctx).apply {
            text = "${viewModel.cart.value[item.id] ?: 0}"
            gravity = Gravity.CENTER
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            minWidth = dp(36)
        }

        val btnMinus = TextView(ctx).apply {
            text = "−"
            gravity = Gravity.CENTER
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            setBackgroundResource(statBgRes)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            attachSpringPress(settings)
            setOnClickListener {
                viewModel.updateCartQuantity(item.id, -1)
                tvPopupQty.text = "${viewModel.cart.value[item.id] ?: 0}"
            }
        }

        val btnPlus = TextView(ctx).apply {
            text = "+"
            gravity = Gravity.CENTER
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            setBackgroundResource(statBgRes)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            attachSpringPress(settings)
            setOnClickListener {
                viewModel.updateCartQuantity(item.id, 1)
                tvPopupQty.text = "${viewModel.cart.value[item.id] ?: 0}"
            }
        }

        stepperRow.addView(btnMinus)
        stepperRow.addView(tvPopupQty)
        stepperRow.addView(btnPlus)
        root.addView(stepperRow)

        // Action Buttons Row (Close & Checkout)
        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(16) }
        }

        val btnClose = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Keep Shopping"
            textSize = 12f
            insetTop = 0
            insetBottom = 0
            if (isModern) cornerRadius = dp(18)
            setPadding(dp(8), 0, dp(8), 0)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(6)
            }
            attachSpringPress(settings)
            setOnClickListener { sheet.dismiss() }
        }

        val btnCheckoutNow = MaterialButton(ctx).apply {
            text = if (isModern) "Checkout ›" else "Checkout 🛒"
            textSize = 12f
            insetTop = 0
            insetBottom = 0
            if (isModern) cornerRadius = dp(18)
            setPadding(dp(8), 0, dp(8), 0)
            setBackgroundColor(
                if (isModern) ctx.resolveAttrColor(R.attr.hqAccentColor) else ContextCompat.getColor(ctx, R.color.hq_gold)
            )
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_bg_deep))
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginStart = dp(6)
            }
            attachSpringPress(settings)
            setOnClickListener {
                if ((viewModel.cart.value[item.id] ?: 0) == 0) {
                    viewModel.updateCartQuantity(item.id, 1)
                }
                sheet.dismiss()
                viewModel.openCheckout()
            }
        }

        btnRow.addView(btnClose)
        btnRow.addView(btnCheckoutNow)
        root.addView(btnRow)

        sheet.setOnDismissListener {
            detailAnimator?.stop()
            detailAnimator = null
            if (detailSheet === sheet) {
                detailSheet = null
            }
        }

        detailSheet = sheet
        sheet.setContentView(root)
        sheet.applyModernSheetChrome()
        sheet.show()
    }

    private fun renderEmptyOrErrorState(
        items: List<ShopUiItem>,
        filter: ShopFilter,
        catalogError: String?,
    ) {
        if (items.isNotEmpty()) {
            binding.llShopEmpty.visibility = View.GONE
            return
        }
        if (filter == ShopFilter.BAG) {
            binding.llShopEmpty.visibility = View.VISIBLE
            binding.tvEmptyIcon.text = "🎒"
            binding.tvEmptyTitle.text = "Your satchel is empty"
            binding.tvEmptyDesc.text =
                "Visit the Imperial Market stores to stock up on potions, meals, and pet delicacies!"
            binding.btnShopRetry.visibility = View.GONE
        } else if (!catalogError.isNullOrBlank()) {
            binding.llShopEmpty.visibility = View.VISIBLE
            binding.tvEmptyIcon.text = "📡"
            binding.tvEmptyTitle.text = "Merchant Connection Lost"
            binding.tvEmptyDesc.text = readableError(catalogError)
            binding.btnShopRetry.visibility = View.VISIBLE
        } else {
            binding.llShopEmpty.visibility = View.GONE
        }
    }

    private fun onUseInventoryItem(item: InventoryItem) {
        viewModel.useItem(item)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onResume() {
        super.onResume()
        startMerchantAnimation()
        viewModel.loadData()
    }

    override fun onPause() {
        merchantAnimator?.stop()
        super.onPause()
    }

    override fun onDestroyView() {
        (activity as? MainActivity)?.setBottomNavVisible(true)
        checkoutRowAnimators.forEach { it.stop() }
        checkoutRowAnimators.clear()
        detailSheet?.dismiss()
        detailSheet = null
        detailAnimator?.stop()
        detailAnimator = null
        merchantAnimator?.stop()
        merchantAnimator = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            _binding?.shopMainContent?.setRenderEffect(null)
        }
        lastRenderedMode = null
        super.onDestroyView()
        _binding = null
    }
}
