package com.faldo.hsk_quest.ui.translator

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.TranslatorLanguage
import com.faldo.hsk_quest.util.MandarinToneColorizer

class TranslatorBubbleAdapter(
    private val isModernTheme: Boolean,
    private val onSpeakClick: (String, TranslatorLanguage) -> Unit,
    private val onCopyClick: (String) -> Unit,
) : ListAdapter<TranslatorViewModel.ConversationTurn, TranslatorBubbleAdapter.BubbleViewHolder>(DiffCallback) {

    class BubbleViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val cardBubble: LinearLayout = itemView.findViewById(R.id.card_bubble)
        val tvDirectionBadge: TextView = itemView.findViewById(R.id.tv_bubble_direction)
        val tvSourceText: TextView = itemView.findViewById(R.id.tv_bubble_source)
        val tvSourcePinyin: TextView = itemView.findViewById(R.id.tv_bubble_source_pinyin)
        val tvTranslatedText: TextView = itemView.findViewById(R.id.tv_bubble_translated)
        val tvTranslatedPinyin: TextView = itemView.findViewById(R.id.tv_bubble_translated_pinyin)
        val btnSpeak: TextView = itemView.findViewById(R.id.btn_bubble_speak)
        val btnCopy: TextView = itemView.findViewById(R.id.btn_bubble_copy)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BubbleViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_translator_bubble, parent, false)
        return BubbleViewHolder(view)
    }

    override fun onBindViewHolder(holder: BubbleViewHolder, position: Int) {
        val item = getItem(position)
        val ctx = holder.itemView.context

        val lp = holder.cardBubble.layoutParams as FrameLayout.LayoutParams
        lp.gravity = if (item.isFromLangA) Gravity.START else Gravity.END
        holder.cardBubble.layoutParams = lp

        if (isModernTheme) {
            holder.cardBubble.setBackgroundResource(
                if (item.isFromLangA) R.drawable.bg_modern_card else R.drawable.bg_modern_card_featured
            )
            holder.tvDirectionBadge.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (item.isFromLangA) R.color.modern_sky else R.color.modern_jade,
                )
            )
        } else {
            holder.cardBubble.setBackgroundResource(
                if (item.isFromLangA) R.drawable.bg_card else R.drawable.bg_card_raised
            )
            holder.tvDirectionBadge.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (item.isFromLangA) R.color.hq_sky else R.color.hq_jade,
                )
            )
        }

        holder.tvDirectionBadge.text = "${item.sourceLang.shortBadge} → ${item.targetLang.shortBadge}"
        holder.tvSourceText.text = item.sourceText

        val srcPinyin = item.sourcePinyin?.trim().orEmpty()
        if (srcPinyin.isNotEmpty()) {
            holder.tvSourcePinyin.visibility = View.VISIBLE
            holder.tvSourcePinyin.text = MandarinToneColorizer.colorizePinyin(srcPinyin)
        } else {
            holder.tvSourcePinyin.visibility = View.GONE
        }

        holder.tvTranslatedText.text = item.translatedText

        val tgtPinyin = item.translatedPinyin?.trim().orEmpty()
        if (tgtPinyin.isNotEmpty()) {
            holder.tvTranslatedPinyin.visibility = View.VISIBLE
            holder.tvTranslatedPinyin.text = MandarinToneColorizer.colorizePinyin(tgtPinyin)
        } else {
            holder.tvTranslatedPinyin.visibility = View.GONE
        }

        holder.btnSpeak.setOnClickListener {
            onSpeakClick(item.translatedText, item.targetLang)
        }
        holder.btnCopy.setOnClickListener {
            onCopyClick(item.translatedText)
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<TranslatorViewModel.ConversationTurn>() {
        override fun areItemsTheSame(
            oldItem: TranslatorViewModel.ConversationTurn,
            newItem: TranslatorViewModel.ConversationTurn,
        ): Boolean = oldItem.id == newItem.id

        override fun areContentsTheSame(
            oldItem: TranslatorViewModel.ConversationTurn,
            newItem: TranslatorViewModel.ConversationTurn,
        ): Boolean = oldItem == newItem
    }
}
