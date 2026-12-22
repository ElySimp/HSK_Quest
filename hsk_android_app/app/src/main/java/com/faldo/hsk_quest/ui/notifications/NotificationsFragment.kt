package com.faldo.hsk_quest.ui.notifications

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.local.entity.AppNotificationEntity
import com.faldo.hsk_quest.data.repository.BattleSyncManager
import com.faldo.hsk_quest.databinding.FragmentNotificationsBinding
import com.faldo.hsk_quest.databinding.ItemNotificationCardBinding
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.showHqToast
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Displays background battle verification logs, offline queue status, and any
 * invalidated session notifications with forfeited XP/Coin deltas.
 */
class NotificationsFragment : Fragment() {

    private var _binding: FragmentNotificationsBinding? = null
    private val binding get() = _binding!!

    private val adapter = NotificationAdapter()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_notifications_modern
        } else {
            R.layout.fragment_notifications
        }
        val view = inflater.inflate(layoutRes, container, false)
        _binding = FragmentNotificationsBinding.bind(view)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.rvNotifications.layoutManager = LinearLayoutManager(requireContext())
        binding.rvNotifications.adapter = adapter
        binding.rvNotifications.applyModernFloatingDockPadding()
        (activity as? MainActivity)?.attachScrollListener(binding.rvNotifications)
        binding.btnSyncPendingNow.attachSpringPress(appContainer.engineSettingsManager)
        binding.btnClearNotifications.attachSpringPress(appContainer.engineSettingsManager)
        binding.rvNotifications.applyModernFloatingDockPadding()

        val settings = appContainer.engineSettingsManager
        binding.btnSyncPendingNow.attachSpringPress(settings)
        binding.btnClearNotifications.attachSpringPress(settings)

        binding.btnSyncPendingNow.setOnClickListener {
            if (!appContainer.networkMonitor.isOnline()) {
                showHqToast(getString(R.string.notif_connect_first))
                return@setOnClickListener
            }
            binding.btnSyncPendingNow.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                val username = appContainer.tokenManager.getUsername() ?: "guest"
                appContainer.battleSyncManager.flushPendingQueue(username)
                if (_binding != null) {
                    binding.btnSyncPendingNow.isEnabled = true
                    showHqToast(getString(R.string.notif_sync_done))
                }
            }
        }

        binding.btnClearNotifications.setOnClickListener {
            ModernDialogHelper.createConfirmDialog(
                context = requireContext(),
                title = getString(R.string.notif_clear_title),
                message = getString(R.string.notif_clear_msg),
                positiveText = getString(R.string.notif_clear_all),
                negativeText = getString(R.string.common_cancel),
                iconRes = R.drawable.ic_modern_bell_crest,
                iconTintRes = R.color.modern_crimson,
                isDestructive = true,
                onPositive = {
                    viewLifecycleOwner.lifecycleScope.launch {
                        val username = appContainer.tokenManager.getUsername() ?: "guest"
                        appContainer.appNotificationDao.clearForUser(username)
                        showHqToast(getString(R.string.notif_cleared_toast))
                    }
                },
            ).show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val username = appContainer.tokenManager.getUsername() ?: "guest"

            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    appContainer.appNotificationDao.observeForUser(username).collect { list ->
                        adapter.submit(list)
                        val isEmpty = list.isEmpty()
                        binding.btnClearNotifications.isEnabled = !isEmpty
                        binding.tvNotificationsEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
                        binding.rvNotifications.visibility = if (isEmpty) View.GONE else View.VISIBLE
                    }
                }
                launch {
                    appContainer.pendingBattleSyncDao.observePendingCount(username).collect { pendingCount ->
                        binding.btnSyncPendingNow.isEnabled = pendingCount > 0
                        binding.tvPendingSyncStatus.text = if (pendingCount > 0) {
                            getString(R.string.notif_pending_fmt, pendingCount)
                        } else {
                            getString(R.string.notif_all_synced)
                        }
                        binding.tvPendingSyncStatus.setTextColor(
                            ContextCompat.getColor(
                                requireContext(),
                                if (pendingCount > 0) R.color.hq_gold else R.color.hq_jade,
                            )
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        val appScope = appContainer.appScope
        appScope.launch {
            val username = appContainer.tokenManager.getUsername() ?: "guest"
            appContainer.appNotificationDao.markAllRead(username)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class NotificationAdapter : RecyclerView.Adapter<NotificationAdapter.Holder>() {

        private val items = mutableListOf<AppNotificationEntity>()
        private val timeFormatter = SimpleDateFormat("MMM d · HH:mm", Locale.getDefault())

        fun submit(newItems: List<AppNotificationEntity>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val layoutRes = if (parent.context.isModernTheme()) {
                R.layout.item_notification_modern
            } else {
                R.layout.item_notification_card
            }
            val view = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
            return Holder(ItemNotificationCardBinding.bind(view))
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(items[position], timeFormatter)
        }

        override fun getItemCount(): Int = items.size

        class Holder(private val b: ItemNotificationCardBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: AppNotificationEntity, fmt: SimpleDateFormat) {
                val ctx = b.root.context
                val isModern = ctx.isModernTheme()
                val jade = ContextCompat.getColor(
                    ctx,
                    if (isModern) R.color.modern_jade else R.color.hq_jade,
                )
                val gold = ContextCompat.getColor(
                    ctx,
                    if (isModern) R.color.modern_accent_ivory else R.color.hq_gold,
                )
                val crimson = ContextCompat.getColor(
                    ctx,
                    if (isModern) R.color.modern_crimson else R.color.hq_crimson,
                )
                val secondary = ContextCompat.getColor(
                    ctx,
                    if (isModern) R.color.modern_sky else R.color.hq_text_secondary,
                )

                val (pillText, accentColor) = when (item.type) {
                    BattleSyncManager.TYPE_SESSION_INVALIDATED -> {
                        (if (isModern) ctx.getString(R.string.notif_pill_invalidated) else "⚠️ ${ctx.getString(R.string.notif_pill_invalidated)}") to crimson
                    }
                    BattleSyncManager.TYPE_SYNC_OK -> {
                        (if (isModern) ctx.getString(R.string.notif_pill_verified) else "✅ ${ctx.getString(R.string.notif_pill_verified)}") to jade
                    }
                    BattleSyncManager.TYPE_SYNC_PENDING -> {
                        (if (isModern) ctx.getString(R.string.notif_pill_queued) else "🕒 ${ctx.getString(R.string.notif_pill_queued)}") to gold
                    }
                    else -> (if (isModern) ctx.getString(R.string.notif_pill_notice) else "ℹ️ ${ctx.getString(R.string.notif_pill_notice)}") to secondary
                }
                b.tvNotifTypePill.text = pillText
                b.tvNotifTypePill.setTextColor(accentColor)
                b.tvNotifUnreadDot.visibility = if (item.isRead) View.GONE else View.VISIBLE
                b.tvNotifTime.text = fmt.format(Date(item.createdAt))
                b.tvNotifTitle.text = item.title
                b.tvNotifMessage.text = item.message

                if (item.xpDelta != 0 || item.coinsDelta != 0) {
                    b.tvNotifDeltaBadge.visibility = View.VISIBLE
                    val xpStr = if (item.xpDelta >= 0) "+${item.xpDelta} XP" else "${item.xpDelta} XP"
                    val coinStr = if (item.coinsDelta >= 0) "+${item.coinsDelta} Coins" else "${item.coinsDelta} Coins"
                    b.tvNotifDeltaBadge.text = "$xpStr  ·  $coinStr"
                    b.tvNotifDeltaBadge.setTextColor(
                        if (item.xpDelta < 0 || item.coinsDelta < 0) crimson else jade
                    )
                } else {
                    b.tvNotifDeltaBadge.visibility = View.GONE
                }
            }
        }
    }
}
