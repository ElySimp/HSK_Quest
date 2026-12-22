package com.faldo.hsk_quest

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupWithNavController
import androidx.recyclerview.widget.RecyclerView
import com.faldo.hsk_quest.BuildConfig
import com.faldo.hsk_quest.data.local.UiThemeMode
import com.faldo.hsk_quest.data.model.Player
import com.faldo.hsk_quest.data.remote.SessionEventBus
import com.faldo.hsk_quest.databinding.ActivityMainBinding
import com.faldo.hsk_quest.databinding.SheetModernLauncherBinding
import com.faldo.hsk_quest.ui.settings.SettingsFragment
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernSheetChrome
import com.faldo.hsk_quest.util.AppUpdateInfo
import com.faldo.hsk_quest.util.AppUpdateVersionHelper
import com.faldo.hsk_quest.util.AvatarLoader
import com.faldo.hsk_quest.util.DisplayScaleNormalizer
import com.faldo.hsk_quest.util.UiLocaleMapper
import com.faldo.hsk_quest.util.UpdateCheckState
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * Single activity hosting NavHostFragment with DrawerLayout, MaterialToolbar, and 5-Tab BottomNavigationView.
 * Controls directional tab transitions, drawer animations, window insets, and immersive screens (battle/auth).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController
    private lateinit var appBarConfiguration: AppBarConfiguration

    private val tabOrder = listOf(
        R.id.homeFragment,
        R.id.worldMapFragment,
        R.id.questFragment,
        R.id.petFragment,
        R.id.characterFragment,
    )

    private var currentTabIndex: Int = 0
    private var currentDestinationId: Int? = null
    private var isImmersiveScreen: Boolean = false
    private var isModernUi: Boolean = false
    private var isShowingModernTopBar: Boolean = false
    private var systemTopInsetPx: Int = 0
    private var systemBottomInsetPx: Int = 0
    private var systemLeftInsetPx: Int = 0
    private var systemRightInsetPx: Int = 0
    private var imeBottomInsetPx: Int = 0
    private val activeNotifUsername = MutableStateFlow("guest")
    private var latestPlayer: Player? = null
    private var latestUnreadCount: Int = 0
    private var modernLauncherSheet: BottomSheetDialog? = null
    private var hasPromptedUpdateThisSession: Boolean = false
    private var pendingUpdatePrompt: AppUpdateInfo? = null

    private fun clearBottomNavSelection() {
        val menu = binding.bottomNav.menu
        menu.setGroupCheckable(0, true, false)
        for (i in 0 until menu.size()) {
            menu.getItem(i).isChecked = false
        }
        menu.setGroupCheckable(0, true, true)
    }

    private fun styleLogoutDrawerItem() {
        val logoutItem = binding.navView.menu.findItem(R.id.nav_logout) ?: return
        val crimson = ContextCompat.getColor(this, R.color.hq_crimson)
        val styledTitle = SpannableString(logoutItem.title).apply {
            setSpan(ForegroundColorSpan(crimson), 0, length, 0)
        }
        logoutItem.title = styledTitle
        logoutItem.icon?.mutate()?.let { icon ->
            DrawableCompat.setTint(icon, crimson)
            logoutItem.icon = icon
        }
    }

    private fun syncDrawerCheckedItem(destinationId: Int) {
        val rootMenu = binding.navView.menu
        var foundTarget = false
        for (i in 0 until rootMenu.size()) {
            val item = rootMenu.getItem(i)
            val subMenu = item.subMenu
            if (subMenu != null) {
                for (j in 0 until subMenu.size()) {
                    val subItem = subMenu.getItem(j)
                    if (subItem.isCheckable) {
                        val match = (subItem.itemId == destinationId)
                        subItem.isChecked = match
                        if (match) foundTarget = true
                    }
                }
            } else if (item.isCheckable) {
                val match = (item.itemId == destinationId)
                item.isChecked = match
                if (match) foundTarget = true
            }
        }
        if (foundTarget) {
            binding.navView.setCheckedItem(destinationId)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(DisplayScaleNormalizer.wrapContext(newBase))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        DisplayScaleNormalizer.applyInPlace(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val appContainer = (application as HskQuestApp).container
        isModernUi = appContainer.engineSettingsManager.uiThemeMode.value == UiThemeMode.MODERN
        setTheme(
            if (isModernUi) R.style.Theme_Hsk_android_app_Modern
            else R.style.Theme_Hsk_android_app_Legacy,
        )
        DisplayScaleNormalizer.applyInPlace(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupWindowInsets()
        if (isModernUi) {
            setupModernChrome()
        }

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHostFragment.navController

        // Top-level destinations that display the hamburger icon
        val topLevelDestinations = setOf(
            R.id.homeFragment,
            R.id.worldMapFragment,
            R.id.questFragment,
            R.id.characterFragment,
            R.id.petFragment,
            R.id.shopFragment,
            R.id.gachaFragment,
            R.id.leaderboardFragment,
            R.id.practiceFragment,
            R.id.translatorFragment,
            R.id.notificationsFragment,
            R.id.settingsFragment,
        )

        appBarConfiguration = AppBarConfiguration(topLevelDestinations, binding.drawerLayout)

        // Setup Toolbar with NavController and Notification Bell menu
        binding.toolbar.setupWithNavController(navController, appBarConfiguration)
        binding.toolbar.inflateMenu(R.menu.toolbar_main_menu)
        styleLogoutDrawerItem()
        val notifActionView = binding.toolbar.menu.findItem(R.id.action_notifications)?.actionView
        notifActionView?.setOnClickListener {
            if (navController.currentDestination?.id != R.id.notificationsFragment) {
                val navOptions = buildScreenNavOptions(popUpToHome = true)
                navController.navigate(R.id.notificationsFragment, null, navOptions)
            }
        }
        if (isModernUi && notifActionView != null) {
            notifActionView.setBackgroundResource(R.drawable.bg_modern_circle_btn)
            notifActionView.findViewById<ImageView>(R.id.iv_toolbar_bell)
                ?.setColorFilter(ContextCompat.getColor(this, R.color.modern_text_primary))
        }

        // Setup 5-Tab BottomNavigationView with directional slide + fade animations
        binding.bottomNav.setOnItemSelectedListener { menuItem ->
            val targetId = menuItem.itemId
            if (targetId !in tabOrder) return@setOnItemSelectedListener false

            animateBottomTabSelection(targetId)

            val currentDestId = navController.currentDestination?.id
            if (currentDestId == targetId) {
                return@setOnItemSelectedListener true
            }

            navigateToTabWithAnimation(targetId)
            true
        }

        binding.bottomNav.setOnItemReselectedListener { menuItem ->
            val targetId = menuItem.itemId
            animateBottomTabSelection(targetId)
            if (navController.currentDestination?.id != targetId && targetId in tabOrder) {
                navigateToTabWithAnimation(targetId)
            }
        }

        // Custom handling for drawer items with smooth transition animations
        binding.navView.setNavigationItemSelectedListener { menuItem ->
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            when (menuItem.itemId) {
                R.id.nav_logout -> {
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(getString(R.string.dialog_logout_title))
                        .setMessage(getString(R.string.dialog_logout_msg))
                        .setNegativeButton(getString(R.string.common_cancel), null)
                        .setPositiveButton(getString(R.string.common_log_out)) { _, _ ->
                            lifecycleScope.launch {
                                performFullLogoutAndRedirectToLogin(showExpiredToast = false)
                            }
                        }
                        .show()
                    true
                }
                in tabOrder -> {
                    if (navController.currentDestination?.id != menuItem.itemId) {
                        navigateToTabWithAnimation(menuItem.itemId)
                    }
                    true
                }
                else -> {
                    if (navController.currentDestination?.id != menuItem.itemId) {
                        val navOptions = buildScreenNavOptions(popUpToHome = true)
                        navController.navigate(menuItem.itemId, null, navOptions)
                    }
                    true
                }
            }
        }

        // Hide toolbar and lock drawer on auth/splash/battle/camera screens
        navController.addOnDestinationChangedListener { _, destination, _ ->
            lifecycleScope.launch {
                val container = (application as HskQuestApp).container
                val uname = container.tokenManager.getUsername() ?: "guest"
                activeNotifUsername.value = uname
                container.engineSettingsManager.refreshDevModeForUser(uname)
            }
            val isImmersive = when (destination.id) {
                R.id.splashFragment,
                R.id.loginFragment,
                R.id.registerFragment,
                R.id.battleFragment,
                R.id.cameraOcrFragment -> true
                else -> false
            }
            isImmersiveScreen = isImmersive
            currentDestinationId = destination.id
            updateSnowfallOverlay()
            maybeShowPendingUpdateDialog()

            val isImeVisible = ViewCompat.getRootWindowInsets(binding.mainContentContainer)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true

            if (isModernUi) {
                binding.toolbar.visibility = View.GONE
                binding.bottomNav.visibility = View.GONE
                binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)

                val showChrome = !isImmersive
                val showTopBar = showChrome && destination.id != R.id.homeFragment
                isShowingModernTopBar = showTopBar
                binding.modernTopBar.visibility = if (showTopBar) View.VISIBLE else View.GONE
                if (showTopBar) {
                    binding.tvModernScreenTitle.text = modernTitleFor(destination.id)
                    binding.btnModernTopBell.visibility =
                        if (destination.id == R.id.notificationsFragment) View.GONE else View.VISIBLE
                    binding.btnModernTopSettings.visibility =
                        if (destination.id == R.id.settingsFragment) View.GONE else View.VISIBLE
                }

                binding.modernFloatingDockContainer.visibility =
                    if (showChrome && !isImeVisible) View.VISIBLE else View.GONE

                val navLp = binding.navHostFragment.layoutParams as? ConstraintLayout.LayoutParams
                if (navLp != null) {
                    if (showTopBar) {
                        navLp.topToTop = ConstraintLayout.LayoutParams.UNSET
                        navLp.topToBottom = R.id.modern_top_bar
                    } else {
                        navLp.topToBottom = ConstraintLayout.LayoutParams.UNSET
                        navLp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                    }
                    navLp.bottomToTop = ConstraintLayout.LayoutParams.UNSET
                    navLp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                    binding.navHostFragment.layoutParams = navLp
                }

                applyModernEdgeToEdgeInsets()
                val accent = (application as HskQuestApp).container.ambientMoodStore.palette.value.accentColor
                updateModernDockSelection(destination.id, accent)
            } else if (isImmersive) {
                binding.toolbar.visibility = View.GONE
                binding.bottomNav.visibility = View.GONE
                binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
            } else {
                binding.toolbar.visibility = View.VISIBLE
                binding.bottomNav.visibility = if (isImeVisible) View.GONE else View.VISIBLE
                binding.bottomNav.translationY = 0f
                binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)

                // Keep checked bottom nav tab and drawer item in sync across submenus
                syncDrawerCheckedItem(destination.id)
                val tabIdx = tabOrder.indexOf(destination.id)
                if (tabIdx >= 0) {
                    currentTabIndex = tabIdx
                    binding.bottomNav.menu.findItem(destination.id)?.isChecked = true
                } else {
                    clearBottomNavSelection()
                }
            }
        }

        // Global 401 session-expired handler, drawer header profile, & unread notifications badge observer
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    val container = (application as HskQuestApp).container
                    if (isModernUi) {
                        container.ambientMoodStore.palette.collect { palette ->
                            val reduced = container.engineSettingsManager.reducedMotionEnabled.value
                            binding.ambientBackdrop.setAmbientPalette(palette, reduced)
                            updateModernDockSelection(navController.currentDestination?.id, palette.accentColor)
                        }
                    }
                }
                launch {
                    val settings = (application as HskQuestApp).container.engineSettingsManager
                    combine(settings.snowfallEnabled, settings.reducedMotionEnabled) { _, _ -> Unit }
                        .collect {
                            updateSnowfallOverlay()
                        }
                }
                launch {
                    val container = (application as HskQuestApp).container
                    SessionEventBus.sessionExpired.collect {
                        performFullLogoutAndRedirectToLogin(showExpiredToast = true)
                    }
                }
                launch {
                    val container = (application as HskQuestApp).container
                    container.playerRepository.observeLocalPlayer().collect { player ->
                        latestPlayer = player
                        val headerView = binding.navView.getHeaderView(0) ?: return@collect
                        val tvUser = headerView.findViewById<TextView>(R.id.tv_nav_username)
                        val tvSub = headerView.findViewById<TextView>(R.id.tv_nav_level_target)
                        if (player != null) {
                            tvUser?.text = player.username
                            tvSub?.text = getString(
                                R.string.home_nav_meta_fmt,
                                player.stats.level,
                                player.hskTarget,
                                UiLocaleMapper.leagueLabel(this@MainActivity, player.stats.league),
                            )
                        } else {
                            tvUser?.text = getString(R.string.app_name)
                            tvSub?.text = getString(R.string.nav_header_tagline)
                        }
                    }
                }
                launch {
                    val container = (application as HskQuestApp).container
                    @OptIn(ExperimentalCoroutinesApi::class)
                    activeNotifUsername
                        .flatMapLatest { uname -> container.appNotificationDao.observeUnreadCount(uname) }
                        .collect { unread ->
                            latestUnreadCount = unread
                            if (isModernUi) {
                                val dotVis = if (unread > 0) View.VISIBLE else View.GONE
                                binding.viewModernTopBellDot.visibility = dotVis
                                binding.viewModernLauncherDot.visibility = dotVis
                            }
                            val bellBadge = binding.toolbar.menu
                                .findItem(R.id.action_notifications)
                                ?.actionView
                                ?.findViewById<TextView>(R.id.tv_bell_badge)
                            if (bellBadge != null) {
                                bellBadge.visibility = if (unread > 0) View.VISIBLE else View.GONE
                                bellBadge.text = if (unread > 99) "99+" else unread.toString()
                            }
                            val drawerItem = binding.navView.menu.findItem(R.id.notificationsFragment)
                            if (drawerItem != null) {
                                drawerItem.title = if (unread > 0) {
                                    "${getString(R.string.nav_notifications)} ($unread)"
                                } else {
                                    getString(R.string.nav_notifications)
                                }
                            }
                        }
                }
            }
        }

        // Background GitHub Releases update check (rate-limited by AppUpdateManager cooldown)
        lifecycleScope.launch {
            val container = (application as HskQuestApp).container
            if (!container.networkMonitor.isOnline()) return@launch
            val state = container.appUpdateManager.checkForUpdate(force = false)
            if (state is UpdateCheckState.UpdateAvailable &&
                !container.appUpdateManager.isTagDismissed(state.info.tagName)
            ) {
                pendingUpdatePrompt = state.info
                maybeShowPendingUpdateDialog()
            }
        }
    }

    private fun maybeShowPendingUpdateDialog() {
        if (hasPromptedUpdateThisSession || isFinishing || isDestroyed) return
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (isImmersiveScreen) return
        val destId = currentDestinationId ?: return
        if (destId == R.id.settingsFragment) return

        val info = pendingUpdatePrompt ?: return
        pendingUpdatePrompt = null
        hasPromptedUpdateThisSession = true

        val sizeSuffix = info.apkAsset?.sizeBytes?.takeIf { it > 0L }?.let { bytes ->
            " (${AppUpdateVersionHelper.formatBytes(bytes)})"
        }.orEmpty()
        val notesSnippet = info.releaseNotes
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(4)
            .joinToString("\n")
            .take(240)
        val message = buildString {
            append(getString(R.string.dialog_update_body_installed, BuildConfig.VERSION_NAME))
            append('\n')
            append(getString(R.string.dialog_update_body_latest, info.tagName, sizeSuffix))
            if (notesSnippet.isNotEmpty()) {
                append("\n\n")
                append(getString(R.string.dialog_update_whats_new))
                append('\n')
                append(notesSnippet)
            }
        }

        val container = (application as HskQuestApp).container
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.dialog_update_title))
            .setMessage(message)
            .setNegativeButton(getString(R.string.common_later)) { _, _ ->
                container.appUpdateManager.markTagDismissed(info.tagName)
            }
            .setPositiveButton(getString(R.string.dialog_update_cta)) { _, _ ->
                val args = Bundle().apply {
                    putBoolean(SettingsFragment.ARG_SCROLL_TO_UPDATES, true)
                }
                navController.navigate(
                    R.id.settingsFragment,
                    args,
                    buildScreenNavOptions(popUpToHome = true),
                )
            }
            .show()
    }

    private suspend fun performFullLogoutAndRedirectToLogin(showExpiredToast: Boolean) {
        val container = (application as HskQuestApp).container
        container.authRepository.logout()
        container.playerRepository.clearMemoryCache()
        container.questRepository.clearMemoryCache()
        container.petRepository.clearMemoryCache()
        container.shopRepository.clearMemoryCache()
        container.gachaRepository.clearMemoryCache()
        container.leaderboardRepository.clearMemoryCache()
        SessionEventBus.resetExpiryFlag()

        if (showExpiredToast) {
            Toast.makeText(this, getString(R.string.toast_session_expired), Toast.LENGTH_LONG).show()
        }

        val currentId = navController.currentDestination?.id
        if (currentId != R.id.loginFragment && currentId != R.id.registerFragment) {
            val navOptions = NavOptions.Builder()
                .setPopUpTo(R.id.nav_graph, true)
                .setEnterAnim(R.anim.screen_enter)
                .setExitAnim(R.anim.screen_exit)
                .build()
            navController.navigate(R.id.loginFragment, null, navOptions)
        }
    }

    /**
     * Navigates between primary bottom tabs using directional slide + fade + scale animations
     * determined by the relative tab index (left-to-right vs right-to-left).
     */
    private fun navigateToTabWithAnimation(targetId: Int) {
        val targetIndex = tabOrder.indexOf(targetId).coerceAtLeast(0)
        val currentDestId = navController.currentDestination?.id
        val fromIndex = tabOrder.indexOf(currentDestId).takeIf { it >= 0 } ?: currentTabIndex
        val reducedMotion = (application as HskQuestApp).container.engineSettingsManager.reducedMotionEnabled.value

        val movingRight = targetIndex > fromIndex
        val enterAnim = when {
            reducedMotion -> 0
            isModernUi -> R.anim.modern_enter
            movingRight -> R.anim.slide_in_right_fade
            else -> R.anim.slide_in_left_fade
        }
        val exitAnim = when {
            reducedMotion -> 0
            isModernUi -> R.anim.modern_exit
            movingRight -> R.anim.slide_out_left_fade
            else -> R.anim.slide_out_right_fade
        }
        val popEnter = when {
            reducedMotion -> 0
            isModernUi -> R.anim.modern_pop_enter
            else -> R.anim.slide_in_left_fade
        }
        val popExit = when {
            reducedMotion -> 0
            isModernUi -> R.anim.modern_pop_exit
            else -> R.anim.slide_out_right_fade
        }

        currentTabIndex = targetIndex

        val navOptions = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setPopUpTo(R.id.homeFragment, inclusive = false)
            .setEnterAnim(enterAnim)
            .setExitAnim(exitAnim)
            .setPopEnterAnim(popEnter)
            .setPopExitAnim(popExit)
            .build()

        navController.navigate(targetId, null, navOptions)
    }

    private fun buildScreenNavOptions(popUpToHome: Boolean): NavOptions {
        val reducedMotion = (application as HskQuestApp).container.engineSettingsManager.reducedMotionEnabled.value
        val enterAnim = when {
            reducedMotion -> 0
            isModernUi -> R.anim.modern_enter
            else -> R.anim.screen_enter
        }
        val exitAnim = when {
            reducedMotion -> 0
            isModernUi -> R.anim.modern_exit
            else -> R.anim.screen_exit
        }
        val popEnterAnim = when {
            reducedMotion -> 0
            isModernUi -> R.anim.modern_pop_enter
            else -> R.anim.screen_pop_enter
        }
        val popExitAnim = when {
            reducedMotion -> 0
            isModernUi -> R.anim.modern_pop_exit
            else -> R.anim.screen_pop_exit
        }
        return NavOptions.Builder()
            .setLaunchSingleTop(true)
            .apply {
                if (popUpToHome) {
                    setPopUpTo(R.id.homeFragment, false)
                }
            }
            .setEnterAnim(enterAnim)
            .setExitAnim(exitAnim)
            .setPopEnterAnim(popEnterAnim)
            .setPopExitAnim(popExitAnim)
            .build()
    }

    /**
     * Transforms the chrome into a genuine dark-first frosted navigation shell:
     * no MaterialToolbar or classic drawer, floating 4-tab capsule dock + Explore launcher orb.
     */
    private fun setupModernChrome() {
        val settings = (application as HskQuestApp).container.engineSettingsManager
        binding.ambientBackdrop.visibility = View.VISIBLE
        binding.drawerLayout.setBackgroundColor(ContextCompat.getColor(this, R.color.modern_bg_obsidian))
        binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        binding.toolbar.visibility = View.GONE
        binding.bottomNav.visibility = View.GONE

        // Extend NavHost edge-to-edge behind the floating dock
        val navLp = binding.navHostFragment.layoutParams as? ConstraintLayout.LayoutParams
        if (navLp != null) {
            navLp.bottomToTop = ConstraintLayout.LayoutParams.UNSET
            navLp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            binding.navHostFragment.layoutParams = navLp
        }

        val dockMap = listOf(
            binding.tabModernHome to R.id.homeFragment,
            binding.tabModernRealms to R.id.worldMapFragment,
            binding.tabModernLab to R.id.practiceFragment,
            binding.tabModernSanctuary to R.id.petFragment,
        )
        dockMap.forEach { (tabView, destId) ->
            tabView.attachSpringPress(settings)
            tabView.setOnClickListener {
                if (navController.currentDestination?.id != destId) {
                    navigateToModernDestination(destId, isTab = true)
                }
            }
        }

        binding.btnModernLauncher.attachSpringPress(settings)
        binding.btnModernLauncher.setOnClickListener {
            showModernLauncherSheet()
        }

        binding.btnModernBack.attachSpringPress(settings)
        binding.btnModernBack.setOnClickListener {
            if (!navController.popBackStack()) {
                navigateToModernDestination(R.id.homeFragment, isTab = true)
            }
        }

        binding.btnModernTopBell.attachSpringPress(settings)
        binding.btnModernTopBell.setOnClickListener {
            if (navController.currentDestination?.id != R.id.notificationsFragment) {
                navigateToModernDestination(R.id.notificationsFragment, isTab = false)
            }
        }

        binding.btnModernTopSettings.attachSpringPress(settings)
        binding.btnModernTopSettings.setOnClickListener {
            if (navController.currentDestination?.id != R.id.settingsFragment) {
                navigateToModernDestination(R.id.settingsFragment, isTab = false)
            }
        }
    }

    private fun navigateToModernDestination(destId: Int, isTab: Boolean) {
        val navOptions = buildScreenNavOptions(popUpToHome = true)
        if (isTab) {
            currentTabIndex = tabOrder.indexOf(destId).coerceAtLeast(0)
        }
        navController.navigate(destId, null, navOptions)
    }

    private fun updateModernDockSelection(destinationId: Int?, accentColor: Int) {
        if (!isModernUi) return
        val secondary = ContextCompat.getColor(this, R.color.modern_text_secondary)
        val primary = ContextCompat.getColor(this, R.color.modern_text_primary)
        val activeBgTint = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 44))

        val tabs = listOf(
            Triple(binding.tabModernHome, binding.ivDockHome to binding.tvDockHome, R.id.homeFragment),
            Triple(binding.tabModernRealms, binding.ivDockRealms to binding.tvDockRealms, R.id.worldMapFragment),
            Triple(binding.tabModernLab, binding.ivDockLab to binding.tvDockLab, R.id.practiceFragment),
            Triple(binding.tabModernSanctuary, binding.ivDockSanctuary to binding.tvDockSanctuary, R.id.petFragment),
        )

        var matchedDockTab = false
        tabs.forEach { (container, pair, destId) ->
            val (iconView, textView) = pair
            val selected = (destinationId == destId)
            if (selected) {
                matchedDockTab = true
                container.setBackgroundResource(R.drawable.bg_modern_dock_active_pill)
                container.backgroundTintList = activeBgTint
                iconView.imageTintList = ColorStateList.valueOf(accentColor)
                textView.setTextColor(primary)
                textView.setTypeface(null, Typeface.BOLD)
            } else {
                container.background = null
                container.backgroundTintList = null
                iconView.imageTintList = ColorStateList.valueOf(secondary)
                textView.setTextColor(secondary)
                textView.setTypeface(null, Typeface.NORMAL)
            }
        }

        binding.ivModernLauncher.imageTintList = ColorStateList.valueOf(
            if (!matchedDockTab && destinationId != null && destinationId != R.id.homeFragment) accentColor else primary
        )
    }

    private fun updateSnowfallOverlay() {
        val settings = (application as HskQuestApp).container.engineSettingsManager
        val shouldShow = isModernUi &&
            settings.snowfallEnabled.value &&
            !settings.reducedMotionEnabled.value &&
            currentDestinationId in SNOWFALL_DESTINATIONS
        binding.snowfallOverlay.setSnowActive(shouldShow)
    }

    companion object {
        private val SNOWFALL_DESTINATIONS = setOf(
            R.id.homeFragment,
            R.id.worldMapFragment,
            R.id.petFragment,
            R.id.gachaFragment,
            R.id.shopFragment,
            R.id.characterFragment,
            R.id.questFragment,
            R.id.leaderboardFragment,
            R.id.translatorFragment,
        )
    }

    private fun modernTitleFor(destinationId: Int): String = when (destinationId) {
        R.id.worldMapFragment -> getString(R.string.title_realms)
        R.id.practiceFragment -> getString(R.string.title_study_studio)
        R.id.translatorFragment -> getString(R.string.nav_translator)
        R.id.petFragment -> getString(R.string.title_sanctuary)
        R.id.questFragment -> getString(R.string.nav_quest)
        R.id.gachaFragment -> getString(R.string.title_celestial_summon)
        R.id.shopFragment -> getString(R.string.title_market)
        R.id.leaderboardFragment -> getString(R.string.title_weekly_league)
        R.id.characterFragment -> getString(R.string.title_hero_profile)
        R.id.notificationsFragment -> getString(R.string.title_alerts)
        R.id.settingsFragment -> getString(R.string.title_settings)
        else -> getString(R.string.app_name)
    }

    private fun showModernLauncherSheet() {
        modernLauncherSheet?.dismiss()
        val settings = (application as HskQuestApp).container.engineSettingsManager
        val sheet = BottomSheetDialog(this)
        val sb = SheetModernLauncherBinding.inflate(layoutInflater)

        val player = latestPlayer
        if (player != null) {
            sb.tvLauncherUsername.text = player.username
            sb.tvLauncherMeta.text = getString(
                R.string.home_nav_meta_fmt,
                player.stats.level,
                player.hskTarget,
                UiLocaleMapper.leagueLabel(this, player.stats.league),
            )
            val activePet = (application as HskQuestApp).container.petRepository.cachedActivePet
            AvatarLoader.loadAvatar(
                imageView = sb.ivLauncherAvatar,
                fallbackView = sb.ivLauncherAvatarFallback,
                avatarUrl = player.avatarUrl,
                userId = player.userId,
                fallbackPetType = activePet?.petType,
                fallbackPetSpriteKey = activePet?.spriteKey,
            )
        } else {
            sb.tvLauncherUsername.text = getString(R.string.app_name)
            sb.tvLauncherMeta.text = getString(R.string.nav_header_tagline)
            sb.ivLauncherAvatar.visibility = View.GONE
            sb.ivLauncherAvatarFallback.visibility = View.VISIBLE
        }
        sb.tvLauncherNotifSub.text = if (latestUnreadCount > 0) {
            getString(R.string.launcher_alerts_unread_fmt, latestUnreadCount)
        } else {
            getString(R.string.common_all_caught_up)
        }

        val destinations = listOf(
            sb.cardLauncherProfile to R.id.characterFragment,
            sb.tileLauncherQuests to R.id.questFragment,
            sb.tileLauncherGacha to R.id.gachaFragment,
            sb.tileLauncherShop to R.id.shopFragment,
            sb.tileLauncherLens to R.id.cameraOcrFragment,
            sb.tileLauncherTranslator to R.id.translatorFragment,
            sb.tileLauncherLeaderboard to R.id.leaderboardFragment,
            sb.tileLauncherNotifications to R.id.notificationsFragment,
            sb.tileLauncherProfile to R.id.characterFragment,
            sb.tileLauncherSettings to R.id.settingsFragment,
        )
        destinations.forEach { (view, destId) ->
            view.attachSpringPress(settings)
            view.setOnClickListener {
                sheet.dismiss()
                if (navController.currentDestination?.id != destId) {
                    navigateToModernDestination(destId, isTab = false)
                }
            }
        }

        sb.btnLauncherLogout.attachSpringPress(settings)
        sb.btnLauncherLogout.setOnClickListener {
            sheet.dismiss()
            ModernDialogHelper.createConfirmDialog(
                context = this,
                title = getString(R.string.dialog_signout_title),
                message = getString(R.string.dialog_signout_msg),
                positiveText = getString(R.string.common_sign_out),
                negativeText = getString(R.string.common_cancel),
                iconRes = R.drawable.ic_modern_retreat_crest,
                isDestructive = true,
                onPositive = {
                    lifecycleScope.launch {
                        performFullLogoutAndRedirectToLogin(showExpiredToast = false)
                    }
                },
            ).show()
        }

        sheet.setOnDismissListener {
            if (modernLauncherSheet === sheet) {
                modernLauncherSheet = null
            }
        }
        modernLauncherSheet = sheet
        sheet.setContentView(sb.root)
        sheet.applyModernSheetChrome()
        sheet.show()
    }

    /**
     * Plays a tactile spring pop animation on the selected BottomNavigationView tab item.
     */
    private fun animateBottomTabSelection(itemId: Int) {
        if ((application as HskQuestApp).container.engineSettingsManager.reducedMotionEnabled.value) {
            return
        }
        val itemView = binding.bottomNav.findViewById<View>(itemId) ?: return
        itemView.animate().cancel()
        itemView.scaleX = 0.90f
        itemView.scaleY = 0.90f
        itemView.animate()
            .scaleX(1.0f)
            .scaleY(1.0f)
            .setDuration(240L)
            .setInterpolator(OvershootInterpolator(2.2f))
            .start()
    }

    fun setBottomNavVisible(visible: Boolean) {
        if (isModernUi) {
            binding.bottomNav.visibility = View.GONE
            binding.modernFloatingDockContainer.visibility =
                if (visible && !isImmersiveScreen) View.VISIBLE else View.GONE
        } else {
            binding.bottomNav.translationY = 0f
            binding.bottomNav.visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    fun slideHideBottomNav() {
        // Bottom nav is cleanly docked below NavHostFragment so it never covers content.
    }

    fun slideShowBottomNav() {
        binding.bottomNav.translationY = 0f
    }

    fun attachScrollListener(scrollView: View) {
        // Retained for binary/source compatibility; docked bottom bar does not overlap scroll content.
    }

    fun attachRecyclerScrollListener(recyclerView: RecyclerView) {
        // Retained for binary/source compatibility; docked bottom bar does not overlap recycler content.
    }

    /**
     * Applies system status bar, navigation bar, cutout, and IME insets to the main content
     * container and navigation drawer so top/bottom controls never overlap system bars.
     */
    private fun setupWindowInsets() {
        val extraTopBufferPx = (resources.displayMetrics.density * 4).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainContentContainer) { view, insets ->
            val sysBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            val imeBars = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())

            systemTopInsetPx = sysBars.top + extraTopBufferPx
            systemBottomInsetPx = sysBars.bottom
            systemLeftInsetPx = sysBars.left
            systemRightInsetPx = sysBars.right
            imeBottomInsetPx = imeBars.bottom

            if (!isImmersiveScreen) {
                if (isModernUi) {
                    binding.bottomNav.visibility = View.GONE
                    binding.modernFloatingDockContainer.visibility = if (imeVisible) View.GONE else View.VISIBLE
                } else {
                    binding.bottomNav.visibility = if (imeVisible) View.GONE else View.VISIBLE
                }
            }

            if (isModernUi) {
                // True edge-to-edge: let AmbientBackdropView render full-bleed behind status & gesture bars
                view.updatePadding(0, 0, 0, 0)
                applyModernEdgeToEdgeInsets()
            } else {
                val bottomPad = maxOf(sysBars.bottom, imeBars.bottom)
                view.updatePadding(
                    left = sysBars.left,
                    top = sysBars.top + extraTopBufferPx,
                    right = sysBars.right,
                    bottom = bottomPad,
                )
            }
            insets
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.navView) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(
                top = bars.top + extraTopBufferPx,
                bottom = bars.bottom,
            )
            insets
        }

        // Prevent BottomNavigationView from double-padding bottom system bar insets
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNav) { _, insets ->
            insets
        }
    }

    private fun applyModernEdgeToEdgeInsets() {
        if (!isModernUi) return
        (binding.modernTopBar.layoutParams as? ConstraintLayout.LayoutParams)?.let { lp ->
            if (lp.topMargin != systemTopInsetPx) {
                lp.topMargin = systemTopInsetPx
                binding.modernTopBar.layoutParams = lp
            }
        }
        val dockBottomMargin = (12 * resources.displayMetrics.density).toInt() + systemBottomInsetPx
        (binding.modernFloatingDockContainer.layoutParams as? ConstraintLayout.LayoutParams)?.let { lp ->
            if (lp.bottomMargin != dockBottomMargin) {
                lp.bottomMargin = dockBottomMargin
                binding.modernFloatingDockContainer.layoutParams = lp
            }
        }
        val navTopPad = if (isShowingModernTopBar) 0 else systemTopInsetPx
        val navBottomPad = when {
            imeBottomInsetPx > 0 -> imeBottomInsetPx
            isImmersiveScreen -> systemBottomInsetPx
            else -> 0
        }
        binding.navHostFragment.updatePadding(
            left = systemLeftInsetPx,
            top = navTopPad,
            right = systemRightInsetPx,
            bottom = navBottomPad,
        )
    }

    override fun onDestroy() {
        modernLauncherSheet?.dismiss()
        modernLauncherSheet = null
        super.onDestroy()
    }
}
