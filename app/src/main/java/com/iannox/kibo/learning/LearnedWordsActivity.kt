package com.iannox.kibo.learning

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.iannox.kibo.R

/** Lists every learned word with fuzzy search, so single words can be forgotten. */
class LearnedWordsActivity : Activity() {

    private class Row(val entry: LearnedVocabulary.Entry) {
        val key = FuzzyMatcher.Key(entry.word)
    }

    private var rows: List<Row> = emptyList()
    private var visible: List<Row> = emptyList()
    // Forgetting only edits storage; the engine is rebuilt once when the screen is left.
    private var engineStale = false

    private lateinit var search: EditText
    private lateinit var summary: TextView
    private lateinit var emptyState: TextView
    private lateinit var forgetAll: Button
    private val adapter = WordsAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.kb_background))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(pillButton("←", getColor(R.color.key_bg), getColor(R.color.key_text)) { finish() })
        header.addView(TextView(this).apply {
            text = "Learned words"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_text))
            setPadding(dp(12), 0, 0, 0)
        })
        content.addView(header)

        content.addView(TextView(this).apply {
            text = "Words Kibo picked up from your typing, with how often you wrote them. " +
                "Forgetting a word removes its boost and its sentence context; it is learned " +
                "again only if you keep using it."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(getColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(8), 0, dp(12))
        })

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        search = EditText(this).apply {
            hint = "Search (typos and accents are fine)"
            setTextColor(getColor(R.color.key_text))
            setHintTextColor(getColor(R.color.key_text) and 0x00FFFFFF or 0x80000000.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = rounded(getColor(R.color.key_bg), 14)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = applyFilter()
            })
        }
        searchRow.addView(search)
        searchRow.addView(pillButton("✕", getColor(R.color.key_action_bg), getColor(R.color.key_text)) {
            search.setText("")
        }.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8) })
        content.addView(searchRow)

        summary = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_enter_bg))
            setPadding(dp(2), dp(12), 0, dp(6))
        }
        content.addView(summary)

        emptyState = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(getColor(R.color.key_text))
            alpha = 0.6f
            gravity = Gravity.CENTER
            setPadding(0, dp(32), 0, dp(32))
        }
        content.addView(emptyState)

        content.addView(ListView(this).apply {
            adapter = this@LearnedWordsActivity.adapter
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(6)
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        })

        forgetAll = Button(this).apply {
            text = "Forget all learned words"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_enter_text))
            background = rounded(getColor(R.color.key_enter_bg), 12)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply {
                topMargin = dp(10)
            }
            setOnClickListener { confirmForgetAll() }
        }
        content.addView(forgetAll)

        root.addView(content)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        setContentView(root)
        reload()
    }

    override fun onPause() {
        super.onPause()
        if (engineStale) {
            engineStale = false
            LearnedVocabulary.applyToEngine(this)
        }
    }

    private fun reload() {
        rows = LearnedVocabulary.entries(this).map(::Row)
        applyFilter()
    }

    private fun applyFilter() {
        val query = search.text?.toString().orEmpty()
        visible = if (query.isBlank()) rows else FuzzyMatcher.rank(query, rows) { it.key }
        adapter.notifyDataSetChanged()
        summary.text = when {
            rows.isEmpty() -> ""
            query.isBlank() -> "${rows.size} words"
            else -> "${visible.size} of ${rows.size} words"
        }
        emptyState.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        emptyState.text = if (rows.isEmpty()) "Nothing learned yet" else "No word matches \"$query\""
        forgetAll.isEnabled = rows.isNotEmpty()
        forgetAll.alpha = if (rows.isEmpty()) 0.4f else 1f
    }

    private fun forget(entry: LearnedVocabulary.Entry) {
        LearnedVocabulary.forget(this, listOf(entry.word))
        engineStale = true
        reload()
    }

    private fun confirmForgetAll() {
        AlertDialog.Builder(this)
            .setTitle("Forget all learned words?")
            .setMessage("${rows.size} words and their sentence context will be removed. Personal dictionary entries are kept.")
            .setPositiveButton("Forget all") { _, _ ->
                LearnedVocabulary.forgetAll(this)
                engineStale = true
                reload()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private inner class WordsAdapter : BaseAdapter() {
        override fun getCount() = visible.size
        override fun getItem(position: Int) = visible[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView as? WordRowView ?: WordRowView()
            row.bind(visible[position].entry)
            return row
        }
    }

    private inner class WordRowView : LinearLayout(this@LearnedWordsActivity) {
        private val word = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_text))
            isSingleLine = true
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        private val uses = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_enter_bg))
            setPadding(dp(8), 0, dp(8), 0)
        }
        private var bound: LearnedVocabulary.Entry? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(6), dp(6))
            background = rounded(getColor(R.color.key_bg), 12)
            layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            addView(word)
            addView(uses)
            addView(pillButton("✕", getColor(R.color.key_action_bg), getColor(R.color.key_text)) {
                bound?.let(::forget)
            })
        }

        fun bind(entry: LearnedVocabulary.Entry) {
            bound = entry
            word.text = entry.word
            uses.text = if (entry.uses > 0) "${entry.uses}×" else ""
            contentDescription = "${entry.word}, used ${entry.uses} times"
        }
    }

    private fun pillButton(label: String, bg: Int, fg: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(fg)
        background = rounded(bg, 12)
        minimumWidth = 0
        minimumHeight = 0
        setPadding(dp(14), dp(8), dp(14), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        setOnClickListener { onClick() }
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
