package com.garapendewe.momo.youtube

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.garapendewe.momo.plugin.PluginContract
import com.garapendewe.momo.plugin.PluginEntry
import com.garapendewe.momo.youtube.YtController.State
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import com.google.android.material.textfield.TextInputEditText

private const val PREFS = "yt"
private const val KEY_MAP = "map"
private const val KEY_HEIGHT = "height"

/** The first web link in pasted text (apps copy a link wrapped in a sentence). */
private val LINK = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

/**
 * The add-on's page (opened from MOMO's grid, or by MOMO with a shared link): the cover of what is playing on the
 * dash, the controls and settings for it on one tab, and a playlist's rows on a second tab beside it. A thin view over [YtController], which keeps
 * playing when this page is closed.
 */
class YtActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private lateinit var stop: View
    private lateinit var cover: ImageView
    private lateinit var busy: ProgressBar
    private lateinit var count: TextView
    private lateinit var title: TextView
    private lateinit var by: TextView
    private lateinit var seek: SeekBar
    private lateinit var position: TextView
    private lateinit var duration: TextView
    private lateinit var previous: MaterialButton
    private lateinit var playPause: MaterialButton
    private lateinit var next: MaterialButton
    private lateinit var subtitles: MaterialButton
    private lateinit var tabs: TabLayout
    private lateinit var listEmpty: View
    private lateinit var listTitle: TextView
    private lateinit var listRows: RecyclerView
    private val rows = Rows()
    private var shownIndex = -1
    private lateinit var linkInput: TextInputEditText
    private lateinit var mapSwitch: MaterialSwitch

    private var shownItems: List<YtEngine.Entry>? = null
    private var seeking = false
    private var pendingLink: String? = null
    private var pendingAutoplay = false
    private var notificationAsked = false
    private var height = StreamPick.DEFAULT_HEIGHT

    // Asked when a link is opened: the notification that shows (and can stop) the playback. Whatever the answer,
    // the video plays. (The map beside the picture is MOMO's own now: this add-on needs no location.)
    private val requestNotification = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pendingLink?.let { YtController.open(this, it, pendingAutoplay) }
        pendingLink = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // An add-on: opened from MOMO, not by itself; and when MOMO is exited, playback stops with it.
        if (!PluginEntry.admit(this) { YtController.stop() }) return
        setContentView(R.layout.activity_yt)
        // Back (the arrow and the system gesture) goes to MOMO's home, not to whatever app the page came from.
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { PluginEntry.leaveToHost(this) }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { PluginEntry.leaveToHost(this@YtActivity) }
        })

        // The two pages are inflated here, up front, so every view exists before the first render; the pager
        // only arranges them side by side.
        val pager = findViewById<ViewPager2>(R.id.pager)
        val nowPage = layoutInflater.inflate(R.layout.page_yt_now, pager, false)
        val listPage = layoutInflater.inflate(R.layout.page_yt_list, pager, false)
        val pages = listOf(nowPage, listPage)
        pager.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = pages.size
            override fun getItemViewType(position: Int) = position
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(pages[viewType]) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
        }
        pager.offscreenPageLimit = 1
        tabs = findViewById(R.id.tabs)
        TabLayoutMediator(tabs, pager) { tab, i -> tab.setText(if (i == 0) R.string.yt_tab_now else R.string.yt_tab_list) }.attach()
        fun <T : View> find(id: Int): T = nowPage.findViewById(id) ?: listPage.findViewById(id)

        status = find(R.id.status)
        cover = find(R.id.cover)
        busy = find(R.id.busy)
        count = find(R.id.count)
        title = find(R.id.title)
        by = find(R.id.by)
        seek = find(R.id.seek)
        position = find(R.id.position)
        duration = find(R.id.duration)
        previous = find(R.id.previous)
        playPause = find(R.id.play_pause)
        next = find(R.id.next)
        subtitles = find(R.id.subtitles)
        listEmpty = find(R.id.list_empty)
        listTitle = find(R.id.list_title)
        listRows = find(R.id.list_rows)
        listRows.layoutManager = LinearLayoutManager(this)
        listRows.adapter = rows
        linkInput = find(R.id.link)
        mapSwitch = find(R.id.map_switch)

        // The cover keeps a video's 16:9 shape whatever picture (or none yet) is in it.
        cover.addOnLayoutChangeListener { v, left, _, right, _, _, _, _, _ ->
            val wanted = (right - left) * 9 / 16
            if (wanted > 0 && v.layoutParams.height != wanted) v.post { v.layoutParams = v.layoutParams.apply { height = wanted } }
        }

        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // "Full screen", as on Video Player and IPTV: off shows MOMO's map beside the picture.
        mapSwitch.isChecked = !prefs.getBoolean(KEY_MAP, true)
        YtController.showMap = !mapSwitch.isChecked
        mapSwitch.setOnCheckedChangeListener { _, full -> prefs.edit().putBoolean(KEY_MAP, !full).apply(); YtController.showMap = !full }
        YtController.autoNext = prefs.getBoolean("autonext", true)
        find<MaterialSwitch>(R.id.next_switch).apply {
            isChecked = YtController.autoNext
            setOnCheckedChangeListener { _, on -> YtController.autoNext = on; prefs.edit().putBoolean("autonext", on).apply() }
        }

        height = prefs.getInt(KEY_HEIGHT, StreamPick.DEFAULT_HEIGHT).takeIf { it in StreamPick.HEIGHTS } ?: StreamPick.DEFAULT_HEIGHT
        val quality = find<MaterialButtonToggleGroup>(R.id.quality)
        val buttons = mapOf(360 to R.id.q_360, 480 to R.id.q_480, 720 to R.id.q_720)
        quality.check(buttons.getValue(height))
        YtController.setQuality(height)
        quality.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            height = buttons.entries.first { it.value == id }.key
            prefs.edit().putInt(KEY_HEIGHT, height).apply()
            YtController.setQuality(height)
        }

        previous.setOnClickListener { YtController.previous() }
        next.setOnClickListener { YtController.next() }
        playPause.setOnClickListener { YtController.playPause() }
        subtitles.setOnClickListener { pickSubtitles() }
        stop = find(R.id.stop)
        stop.setOnClickListener { YtController.stop() }
        find<View>(R.id.paste).setOnClickListener {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip
            // Paste loads at once: the cover and title appear, and Play starts it.
            clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()?.let {
                linkInput.setText(it)
                open(it, autoplay = false)
            }
        }
        linkInput.setOnEditorActionListener { _, _, event ->
            // A soft keyboard's Go arrives once with no key event; a real Enter key arrives as down and up: take the down.
            if (event == null || event.action == android.view.KeyEvent.ACTION_DOWN) open(linkInput.text?.toString().orEmpty(), autoplay = false)
            true
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) position.text = clock(YtController.state.durationMs * progress / 1000)
            }
            override fun onStartTrackingTouch(bar: SeekBar) { seeking = true }
            override fun onStopTrackingTouch(bar: SeekBar) {
                seeking = false
                YtController.seekTo(YtController.state.durationMs * bar.progress / 1000)
            }
        })

        if (savedInstanceState == null) takeLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeLink(intent)
    }

    /** A link MOMO handed over with the open-page request. */
    private fun takeLink(intent: Intent?) {
        val link = intent?.getStringExtra(PluginContract.EXTRA_LINK)?.takeIf { it.isNotBlank() } ?: return
        intent.removeExtra(PluginContract.EXTRA_LINK) // once: a rotation must not start it again
        linkInput.setText(link)
        open(link, autoplay = true) // shared to MOMO: play it
    }

    private fun open(link: String, autoplay: Boolean) {
        val text = LINK.find(link)?.value ?: link.trim()
        if (text.isEmpty()) return
        fun missing(permission: String) = checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
        val wanted = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 && missing(Manifest.permission.POST_NOTIFICATIONS) && !notificationAsked) {
            notificationAsked = true // once per visit: a refusal must not bring the question back on every link
            wanted += Manifest.permission.POST_NOTIFICATIONS
        }
        if (wanted.isNotEmpty()) {
            pendingLink = text
            pendingAutoplay = autoplay
            requestNotification.launch(wanted.toTypedArray())
        } else {
            YtController.open(this, text, autoplay)
        }
    }

    override fun onStart() {
        super.onStart()
        if (!::status.isInitialized) return
        YtController.listener = { s -> render(s) }
        render(YtController.state)
    }

    override fun onStop() {
        YtController.listener = null
        super.onStop()
    }

    private fun pickSubtitles() {
        val s = YtController.state
        if (s.subtitles.isEmpty()) return
        val names = arrayOf(getString(R.string.yt_subtitles_off)) + s.subtitles.map { it.label }
        AlertDialog.Builder(this)
            .setTitle(R.string.yt_subtitles)
            .setSingleChoiceItems(names, s.subtitle + 1) { dialog, which -> YtController.setSubtitle(which - 1); dialog.dismiss() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun render(s: State) {
        status.text = s.status.ifEmpty { getString(R.string.yt_hint) }
        status.visibility = if (s.on && s.status.isEmpty()) View.GONE else View.VISIBLE
        stop.visibility = if (s.on && !s.stopped) View.VISIBLE else View.GONE // nothing to stop once stopped

        cover.setImageBitmap(s.cover)
        busy.visibility = if (s.loading || s.buffering) View.VISIBLE else View.GONE
        title.text = if (s.on) s.title else getString(R.string.yt_nothing)
        by.text = s.by
        val many = s.items.size > 1
        count.visibility = if (many && s.index >= 0) View.VISIBLE else View.GONE
        if (many) count.text = getString(R.string.yt_count, s.index + 1, s.items.size)

        if (!seeking) {
            seek.progress = if (s.durationMs > 0) (s.positionMs * 1000 / s.durationMs).toInt().coerceIn(0, 1000) else 0
            position.text = clock(s.positionMs)
        }
        seek.isEnabled = s.started && s.durationMs > 0 && !s.loading
        duration.text = if (s.durationMs > 0) clock(s.durationMs) else ""

        // While it buffers it is on its way to playing: show what a tap would do then (pause), not a stale Play.
        playPause.setIconResource(if (s.playing || s.buffering) R.drawable.ic_pause else R.drawable.ic_play)
        playPause.isEnabled = s.on && !s.loading && s.index >= 0
        playPause.alpha = if (playPause.isEnabled) 1f else 0.4f
        previous.isEnabled = s.index > 0
        next.isEnabled = s.index + 1 < s.items.size
        previous.alpha = if (previous.isEnabled) 1f else 0.4f
        next.alpha = if (next.isEnabled) 1f else 0.4f

        // Subtitles belong to a loaded video: nothing to choose before there is one.
        subtitles.visibility = if (s.on && !s.loading && s.index >= 0) View.VISIBLE else View.GONE
        subtitles.isEnabled = s.subtitles.isNotEmpty()
        subtitles.alpha = if (subtitles.isEnabled) 1f else 0.5f
        subtitles.text = when {
            s.subtitles.isEmpty() -> getString(if (s.loading) R.string.yt_subtitles else R.string.yt_subtitles_none)
            else -> getString(R.string.yt_subtitles_value, s.subtitles.getOrNull(s.subtitle)?.label ?: getString(R.string.yt_subtitles_off))
        }

        tabs.getTabAt(1)?.text = if (many) getString(R.string.yt_tab_list_count, s.items.size) else getString(R.string.yt_tab_list)
        listRows.visibility = if (many) View.VISIBLE else View.GONE
        listTitle.visibility = if (many) View.VISIBLE else View.GONE
        listEmpty.visibility = if (many) View.GONE else View.VISIBLE
        listTitle.text = s.listTitle.orEmpty()
        val items = if (many) s.items else emptyList()
        if (shownItems !== items || shownIndex != s.index) {
            val moved = shownIndex != s.index
            shownItems = items; shownIndex = s.index
            rows.show(items, s.index)
            // Keep the one playing in sight when the show moves on by itself.
            if (moved && s.index >= 0 && items.isNotEmpty()) listRows.scrollToPosition(s.index)
        }
    }

    /** The playlist: one row per video (its number, its title, its length); the one playing is amber. */
    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<YtEngine.Entry> = emptyList()
        private var current = -1

        fun show(new: List<YtEngine.Entry>, index: Int) {
            val same = new === items
            val before = current
            items = new; current = index
            if (same) { notifyItemChanged(before); notifyItemChanged(index) } else notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
            val ripple = TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(20), dp(6), dp(20), dp(6))
                setBackgroundResource(ripple)
                layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            }
            row.addView(TextView(parent.context).apply {
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
                minWidth = dp(34)
            })
            row.addView(TextView(parent.context).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(parent.context).apply {
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium)
                setTextColor(ContextCompat.getColor(this@YtActivity, R.color.text_muted))
                setPadding(dp(10), 0, 0, 0)
            })
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = holder.itemView as LinearLayout
            val entry = items[position]
            val playing = position == current
            (row.getChildAt(0) as TextView).apply {
                text = (position + 1).toString()
                setTextColor(ContextCompat.getColor(this@YtActivity, if (playing) R.color.amber else R.color.text_muted))
            }
            (row.getChildAt(1) as TextView).apply {
                text = entry.title
                setTextColor(ContextCompat.getColor(this@YtActivity, if (playing) R.color.amber else R.color.text_primary))
            }
            (row.getChildAt(2) as TextView).text = if (entry.seconds > 0) clock(entry.seconds * 1000) else ""
            row.setOnClickListener { YtController.play(holder.bindingAdapterPosition) }
        }
    }

    private fun clock(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
