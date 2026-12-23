package io.github.mayziran.chooseupdate

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class MainTab(val label: String) {
    COMMON("共有应用"),
    LISTS("隐藏名单"),
    SETTINGS("设置"),
}

private enum class SourceFilter(val label: String) {
    ALL("全部"),
    UNSET("未设置"),
    PLAY("Play"),
    OFFICIAL("官方"),
    BOTH("停更"),
    EXCLUDED("排除"),
}

private enum class AppSort(val label: String) {
    NAME("名称"),
    INSTALLED("安装时间"),
    UPDATED("更新时间"),
}

private data class ScanOutcome(
    val cache: StoreCache,
    val statusText: String,
    val removedCount: Int = 0,
)

private data class PlayCheck(
    val apps: List<CachedApp>,
    val failures: Int,
    val failedPackages: Set<String>,
)

class MainActivity : Activity() {
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var tabRow: LinearLayout
    private lateinit var saveButton: TextView
    private val tabViews = LinkedHashMap<MainTab, TextView>()
    private val filterChips = LinkedHashMap<SourceFilter, TextView>()
    private val sortChips = LinkedHashMap<AppSort, TextView>()

    private var tab = MainTab.COMMON
    private val appIconCache = HashMap<String, Drawable?>()
    private var config: UpdateConfig = UpdateConfig(
        OfficialStore.OPPO,
        emptySet(),
        emptySet(),
        0L,
    )
    private var cache: StoreCache? = null
    private var commonApps: List<CachedApp> = emptyList()
    private var installedCache: List<InstalledApp>? = null
    private var dirty = false
    @Volatile
    private var busy = false
    private var searchQuery = ""
    private var sourceFilter = SourceFilter.ALL
    private var appSort = AppSort.NAME
    private var includeSystemApps = false
    private var playRegion = PlayRegions.system
    private var backupTreeUri: Uri? = null
    private var backupTreeName: String? = null
    private val resolvedLabels = HashMap<String, String?>()
    @Volatile
    private var statusMessage: String? = null
    private var statusLine: TextView? = null
    private var saveHint: TextView? = null
    private var progressBar: ProgressBar? = null
    private var commonListContainer: LinearLayout? = null
    private var commonCountLine: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Palette.BG
        window.navigationBarColor = Palette.BG
        config = ConfigStore.load(this)
        val settings = getSharedPreferences("settings", MODE_PRIVATE)
        includeSystemApps = settings.getBoolean("include_system", false)
        appSort = runCatching {
            AppSort.valueOf(settings.getString("app_sort", AppSort.NAME.name).orEmpty())
        }.getOrDefault(AppSort.NAME)
        playRegion = PlayRegionStore.load(this)
        backupTreeUri = settings.getString("backup_tree_uri", null)
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }
        backupTreeName = settings.getString("backup_tree_name", null)
        loadCache()
        buildUi()
        render()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_BACKUP_DIR || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        backupTreeUri = uri
        backupTreeName = runCatching { ConfigBackup.directoryName(this, uri) }.getOrNull()
        getSharedPreferences("settings", MODE_PRIVATE).edit()
            .putString("backup_tree_uri", uri.toString())
            .putString("backup_tree_name", backupTreeName)
            .apply()
        render()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }

        val top = horizontal()
        top.setPadding(dp(16), dp(12), dp(16), dp(4))
        val titleCol = vertical()
        titleCol.addView(text("ChooseUpdate", 24f, Palette.TEXT, true))
        titleCol.addView(
            text("Play × 官方商店 · 更新管家", 11f, Palette.MUTED).apply {
                setPadding(0, dp(3), 0, 0)
            },
        )
        top.addView(weighted(titleCol, 1f))
        saveButton = pill("已保存", false) { saveConfig() }
        top.addView(saveButton)

        tabRow = horizontal()
        tabRow.setPadding(dp(14), dp(0), dp(14), dp(8))
        for (item in MainTab.entries) {
            val chip = pill(item.label, item == tab) { switchTab(item) }
            chip.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(8) }
            tabViews[item] = chip
            tabRow.addView(chip)
        }

        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        content = vertical()
        content.setPadding(dp(16), dp(0), dp(16), dp(28))
        scroll.addView(content)

        saveHint = text(
            "点右上角「保存修改」后强行停止应用商店生效",
            12f,
            Palette.ACCENT,
            true,
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = ripple(roundedBackground(Palette.ACCENT_DARK, 12, Palette.ACCENT))
            isClickable = true
            isFocusable = true
            setOnClickListener { saveConfig() }
            visibility = View.GONE
        }

        root.addView(top)
        root.addView(tabRow)
        root.addView(
            saveHint,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                leftMargin = dp(16)
                rightMargin = dp(16)
                bottomMargin = dp(8)
            },
        )
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        setContentView(root)
    }

    private fun switchTab(target: MainTab) {
        if (busy || tab == target) return
        tab = target
        render()
        scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun refreshTabs() {
        for ((item, view) in tabViews) {
            val selected = item == tab
            view.text = item.label
            view.setTextColor(if (selected) Palette.BG else Palette.MUTED)
            view.background = ripple(
                roundedBackground(
                    if (selected) Palette.ACCENT else Palette.SURFACE_2,
                    999,
                    if (selected) null else Palette.BORDER,
                ),
            )
        }
    }

    private fun refreshSaveButton() {
        saveButton.text = if (dirty) "保存修改" else "已保存"
        saveButton.setTextSize(if (dirty) 15f else 13f)
        saveButton.setTextColor(if (dirty) Palette.BG else Palette.MUTED)
        saveButton.background = ripple(
            roundedBackground(
                if (dirty) Palette.ACCENT else Palette.SURFACE_2,
                999,
                if (dirty) null else Palette.BORDER,
            ),
        )
        saveButton.alpha = if (dirty) 1f else 0.8f
        saveHint?.visibility = if (dirty) View.VISIBLE else View.GONE
    }

    private fun render() {
        content.removeAllViews()
        refreshTabs()
        refreshSaveButton()
        statusLine = null
        progressBar = null
        commonListContainer = null
        commonCountLine = null
        when (tab) {
            MainTab.COMMON -> renderCommon()
            MainTab.LISTS -> renderLists()
            MainTab.SETTINGS -> renderSettings()
        }
    }

    private fun renderCommon() {
        content.addView(heroCard())
        content.addView(space(10))
        content.addView(searchCard())
        content.addView(space(8))
        content.addView(filterRow())
        content.addView(sortRow())
        commonCountLine = text("", 12f, Palette.MUTED).apply {
            setPadding(dp(4), dp(8), dp(4), dp(6))
        }
        content.addView(commonCountLine)
        commonListContainer = vertical()
        content.addView(commonListContainer)
        renderCommonList()
    }

    private fun heroCard(): LinearLayout {
        val card = card(21)
        val top = horizontal()
        val storeCol = vertical()
        storeCol.addView(text("官方商店", 10f, Palette.MUTED, true).apply { letterSpacing = 0.08f })
        storeCol.addView(text(config.officialStore.label, 17f, Palette.TEXT, true))
        top.addView(weighted(storeCol, 1f))
        top.addView(pill("更改", false) { switchTab(MainTab.SETTINGS) })
        card.addView(top)

        val stats = horizontal()
        stats.setPadding(0, dp(14), 0, dp(2))
        val activeCommon = commonApps.count { !config.isExcluded(it.packageName) }
        stats.addView(statCell(activeCommon.toString(), "共有应用"))
        stats.addView(statCell(config.hiddenFromPlay.size.toString(), "隐藏 Play"))
        stats.addView(statCell(config.hiddenFromDomestic.size.toString(), "隐藏 ${config.officialStore.shortLabel}"))
        card.addView(stats)

        val actions = horizontal()
        actions.setPadding(0, dp(12), 0, 0)
        val check = detectionButton(
            if (cache == null) "开始检测" else "增量检测",
            primary = true,
        ) { startDetection(full = cache == null) }
        val refresh = detectionButton("完整检测", primary = false) {
            startDetection(full = true)
        }
        if (busy) {
            check.alpha = 0.5f
            refresh.alpha = 0.5f
        }
        actions.addView(check)
        if (cache != null) {
            actions.addView(refresh.margin(dp(8), 0, 0, 0))
        }
        card.addView(actions)
        card.addView(
            text(
                if (cache == null) {
                    "首次检测会完整扫描 Play 和官方商店。"
                } else {
                    "增量检测只处理新装/卸载；完整检测刷新全部版本。"
                },
                10.5f,
                Palette.MUTED,
            ).apply {
                setPadding(0, dp(8), 0, 0)
            },
        )

        statusLine = text(
            statusMessage ?: defaultStatus(),
            11f,
            Palette.MUTED,
        ).apply {
            setPadding(0, dp(10), 0, 0)
        }
        card.addView(statusLine)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = ColorStateList.valueOf(Palette.ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(Palette.SURFACE_3)
            visibility = if (busy) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(3),
            ).apply { topMargin = dp(8) }
        }
        card.addView(progressBar)
        return card
    }

    private fun statCell(value: String, label: String): LinearLayout = vertical().apply {
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        addView(text(value, 23f, Palette.TEXT, true))
        addView(text(label, 10f, Palette.MUTED).apply { setPadding(0, dp(3), 0, 0) })
    }

    private fun defaultStatus(): String = if (cache == null) {
        "还没有缓存 · 先检测一次"
    } else {
        "缓存 ${commonApps.size} 个 · 上次检测 ${formatTime(cache?.timestamp ?: 0L)}"
    }

    private fun searchCard(): LinearLayout {
        val card = horizontal()
        card.setPadding(dp(12), dp(3), dp(12), dp(3))
        card.background = roundedBackground(Palette.SURFACE, 16, Palette.BORDER)
        val editor = EditText(this).apply {
            hint = "搜索应用名或包名"
            textSize = 13f
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.FAINT)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setPadding(0, dp(7), 0, dp(7))
            setText(searchQuery)
            setSelection(text.length)
        }
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty()
                renderCommonList()
            }

            override fun afterTextChanged(s: Editable?) {}
        })
        card.addView(editor, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (searchQuery.isNotEmpty()) {
            card.addView(text("清除", 12f, Palette.MUTED, true).apply {
                setPadding(dp(10), dp(8), 0, dp(8))
                isClickable = true
                setOnClickListener {
                    searchQuery = ""
                    editor.setText("")
                }
            })
        }
        return card
    }

    private fun filterRow(): HorizontalScrollView {
        filterChips.clear()
        val row = horizontal()
        for (item in SourceFilter.entries) {
            val chip = pill(item.label, item == sourceFilter) {
                sourceFilter = item
                refreshFilterChips()
                renderCommonList()
            }
            chip.textSize = 11f
            chip.setPadding(dp(10), dp(5), dp(10), dp(5))
            chip.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(6) }
            filterChips[item] = chip
            row.addView(chip)
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(
                row,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
    }

    private fun refreshFilterChips() {
        for ((item, view) in filterChips) {
            val selected = item == sourceFilter
            view.setTextColor(if (selected) Palette.BG else Palette.MUTED)
            view.background = ripple(
                roundedBackground(
                    if (selected) Palette.ACCENT else Palette.SURFACE_2,
                    999,
                    if (selected) null else Palette.BORDER,
                ),
            )
        }
    }

    private fun sortRow(): LinearLayout {
        sortChips.clear()
        val row = horizontal()
        row.setPadding(0, dp(8), 0, 0)
        row.addView(
            text("排序", 11f, Palette.FAINT, true).apply {
                setPadding(0, 0, dp(8), 0)
            },
        )
        for (item in AppSort.entries) {
            val chip = pill(item.label, item == appSort) { setSort(item) }
            chip.textSize = 11f
            chip.setPadding(dp(10), dp(5), dp(10), dp(5))
            chip.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(6) }
            sortChips[item] = chip
            row.addView(chip)
        }
        return row
    }

    private fun refreshSortChips() {
        for ((item, view) in sortChips) {
            val selected = item == appSort
            view.setTextColor(if (selected) Palette.BG else Palette.MUTED)
            view.background = ripple(
                roundedBackground(
                    if (selected) Palette.ACCENT else Palette.SURFACE_2,
                    999,
                    if (selected) null else Palette.BORDER,
                ),
            )
        }
    }

    private fun setSort(value: AppSort) {
        if (appSort == value) return
        appSort = value
        getSharedPreferences("settings", MODE_PRIVATE).edit()
            .putString("app_sort", value.name)
            .apply()
        refreshSortChips()
        renderCommonList()
    }

    private fun sortApps(apps: List<CachedApp>): List<CachedApp> = when (appSort) {
        AppSort.NAME -> apps.sortedBy { it.label.lowercase() }
        AppSort.INSTALLED -> apps.sortedWith(
            compareByDescending<CachedApp> { it.firstInstallTime }
                .thenBy { it.label.lowercase() },
        )
        AppSort.UPDATED -> apps.sortedWith(
            compareByDescending<CachedApp> { it.lastUpdateTime }
                .thenBy { it.label.lowercase() },
        )
    }

    private fun renderCommonList() {
        val container = commonListContainer ?: return
        container.removeAllViews()
        val query = searchQuery.trim().lowercase()
        val filtered = commonApps.filter { app ->
            val matchesQuery = query.isEmpty() ||
                app.label.lowercase().contains(query) ||
                app.packageName.lowercase().contains(query)
            matchesQuery && matchesFilter(app)
        }.let(::sortApps)

        val activeCommon = commonApps.count { !config.isExcluded(it.packageName) }
        val excludedCount = commonApps.size - activeCommon
        val total = if (sourceFilter == SourceFilter.EXCLUDED) commonApps.size else activeCommon
        commonCountLine?.text = if (commonApps.isEmpty()) {
            "还没有共有应用"
        } else {
            buildString {
                append("显示 ${filtered.size} / $total")
                if (excludedCount > 0) append(" · 排除 $excludedCount")
            }
        }

        if (commonApps.isEmpty()) {
            container.addView(
                emptyState(
                    "还没有检测数据",
                    "先点「开始检测」查找同时存在于 Play 和 ${config.officialStore.label} 的应用。",
                ),
            )
            return
        }
        if (filtered.isEmpty()) {
            container.addView(emptyState("没有匹配的应用", "换个关键词或筛选条件试试。"))
            return
        }
        for (app in filtered) {
            container.addView(appCard(app))
            container.addView(space(8))
        }
    }

    private fun matchesFilter(app: CachedApp): Boolean {
        val excluded = config.isExcluded(app.packageName)
        if (sourceFilter == SourceFilter.EXCLUDED) return excluded
        if (excluded) return false
        val source = config.sourceFor(app.packageName)
        return when (sourceFilter) {
            SourceFilter.ALL -> true
            SourceFilter.UNSET -> source == UpdateSource.NONE
            SourceFilter.PLAY -> source == UpdateSource.PLAY
            SourceFilter.OFFICIAL -> source == UpdateSource.OFFICIAL
            SourceFilter.BOTH -> source == UpdateSource.BOTH
            SourceFilter.EXCLUDED -> false
        }
    }

    private fun appCard(app: CachedApp): LinearLayout {
        val card = card(17)
        val source = config.sourceFor(app.packageName)
        val header = horizontal()
        header.addView(appIcon(app.packageName, app.label))
        val nameCol = vertical().apply { setPadding(dp(10), 0, dp(8), 0) }
        nameCol.addView(text(app.label, 15f, Palette.TEXT, true))
        nameCol.addView(text(app.packageName, 9.5f, Palette.FAINT).apply {
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(weighted(nameCol, 1f))
        if (app.system) {
            header.addView(pill("系统", false).apply {
                textSize = 10f
                setPadding(dp(8), dp(4), dp(8), dp(4))
            })
        }
        if (config.isExcluded(app.packageName)) {
            header.addView(
                pill("已排除", true, Palette.WARN).apply {
                    textSize = 10f
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                },
            )
        } else if (source != UpdateSource.NONE) {
            header.addView(
                pill(hideLabel(source), true, sourceColor(source)).apply {
                    textSize = 10f
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                },
            )
        }
        card.addView(header)

        val versions = horizontal()
        versions.setPadding(0, dp(2), 0, 0)
        versions.addView(versionCell("已装", app.installedVersion, Palette.TEXT))
        versions.addView(versionCell("Play", app.playVersion.ifBlank { "未公开" }, Palette.PLAY))
        versions.addView(
            versionCell(
                config.officialStore.shortLabel,
                app.officialVersion,
                Palette.OFFICIAL,
            ),
        )
        card.addView(versions)

        val installRow = horizontal().apply { setPadding(0, dp(9), 0, 0) }
        installRow.addView(text("安装来源  ", 10f, Palette.MUTED))
        installRow.addView(
            text(OfficialStore.labelForInstaller(app.installer), 10f, Palette.TEXT, true),
        )
        val sortTime = if (appSort == AppSort.INSTALLED) app.firstInstallTime else app.lastUpdateTime
        if (sortTime > 0L) {
            installRow.addView(
                text(
                    "  ·  ${if (appSort == AppSort.INSTALLED) "安装" else "更新"} ${formatDate(sortTime)}",
                    10f,
                    Palette.FAINT,
                ),
            )
        }
        card.addView(installRow)

        val sourceBlock = vertical().apply { setPadding(0, dp(9), 0, 0) }
        if (config.isExcluded(app.packageName)) {
            sourceBlock.addView(text("已排除，不参与更新来源设置", 11f, Palette.WARN, true))
        } else {
            val sourceRow = horizontal().apply { setPadding(0, dp(5), 0, 0) }
            sourceRow.addView(
                text("更新来源：", 10f, Palette.MUTED, true).apply {
                    setPadding(0, 0, dp(6), 0)
                },
            )
            sourceRow.addView(sourcePill("Play", source == UpdateSource.PLAY, Palette.PLAY) {
                updateSource(app, UpdateSource.PLAY)
            })
            sourceRow.addView(sourcePill("官方", source == UpdateSource.OFFICIAL, Palette.OFFICIAL) {
                updateSource(app, UpdateSource.OFFICIAL)
            }.margin(dp(6), 0, 0, 0))
            sourceRow.addView(sourcePill("停更", source == UpdateSource.BOTH, Palette.WARN) {
                updateSource(app, UpdateSource.BOTH)
            }.margin(dp(6), 0, 0, 0))
            sourceRow.addView(sourcePill("不设", source == UpdateSource.NONE, Palette.MUTED) {
                updateSource(app, UpdateSource.NONE)
            }.margin(dp(6), 0, 0, 0))
            sourceBlock.addView(
                HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(
                        sourceRow,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                        ),
                    )
                },
            )
        }
        card.addView(sourceBlock)

        val actionRow = horizontal().apply { setPadding(0, dp(10), 0, 0) }
        actionRow.addView(
            text("跳转商店：", 10f, Palette.FAINT, true).apply {
                setPadding(0, 0, dp(6), 0)
            },
        )
        actionRow.addView(compactButton("Play 商店") { openPlay(app.packageName) })
        actionRow.addView(
            compactButton("${config.officialStore.shortLabel} 商店") {
                openOfficial(app.packageName, app.label, config.officialStore)
            }.margin(dp(6), 0, 0, 0),
        )
        actionRow.addView(
            compactButton(if (config.isExcluded(app.packageName)) "恢复" else "排除") {
                updateExcluded(app.packageName, !config.isExcluded(app.packageName))
            }.margin(dp(20), 0, 0, 0),
        )
        card.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(
                    actionRow,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            },
        )
        return card
    }

    private fun sourcePill(value: String, selected: Boolean, color: Int, onClick: () -> Unit): TextView =
        pill(value, selected, color, onClick).apply {
            textSize = 11f
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }

    private fun compactButton(value: String, onClick: () -> Unit): TextView =
        ghostButton(value, onClick).apply {
            textSize = 11f
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }

    private fun detectionButton(value: String, primary: Boolean, onClick: () -> Unit): TextView {
        val button = if (primary) primaryButton(value, onClick) else ghostButton(value, onClick)
        button.textSize = 13f
        button.setPadding(dp(12), dp(7), dp(12), dp(7))
        button.layoutParams = LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f,
        )
        return button
    }

    private fun appIcon(packageName: String, label: String, sizeDp: Int = 38): View {
        val icon = if (appIconCache.containsKey(packageName)) {
            appIconCache[packageName]
        } else {
            runCatching { packageManager.getApplicationIcon(packageName) }
                .getOrNull()
                .also { appIconCache[packageName] = it }
        }
        if (icon == null) return letterAvatar(label, packageName, sizeDp)
        return ImageView(this).apply {
            setImageDrawable(icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = label
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }
    }

    private fun versionCell(label: String, value: String, color: Int): LinearLayout = vertical().apply {
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        setPadding(0, dp(9), 0, 0)
        addView(text(label, 10f, Palette.MUTED, true))
        addView(text(value.ifBlank { "—" }, 12f, color, true).apply {
            setPadding(0, dp(2), 0, 0)
        })
    }

    private fun hideLabel(source: UpdateSource): String = when (source) {
        UpdateSource.PLAY -> "对 ${config.officialStore.shortLabel} 隐藏"
        UpdateSource.OFFICIAL -> "对 Play 隐藏"
        UpdateSource.BOTH -> "停更"
        UpdateSource.NONE -> "不隐藏"
    }

    private fun sourceColor(source: UpdateSource): Int = when (source) {
        UpdateSource.PLAY -> Palette.PLAY
        UpdateSource.OFFICIAL -> Palette.OFFICIAL
        UpdateSource.BOTH -> Palette.WARN
        UpdateSource.NONE -> Palette.MUTED
    }

    private fun updateSource(app: CachedApp, source: UpdateSource) {
        if (busy) return
        config = config.withSource(app.packageName, source)
        dirty = true
        refreshSaveButton()
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun updateExcluded(packageName: String, exclude: Boolean) {
        if (busy) return
        config = config.withExcluded(packageName, exclude)
        dirty = true
        refreshSaveButton()
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun renderLists() {
        content.addView(
            listSection(
                HideList.PLAY,
                "对 Play 隐藏",
                "选了「官方」的应用会自动出现在这里。红框为非共有 App，为手动添加。",
            ),
        )
        content.addView(space(12))
        content.addView(
            listSection(
                HideList.DOMESTIC,
                "对 ${config.officialStore.shortLabel} 隐藏",
                "选了「Play」的应用会自动出现在这里。红框为非共有 App，为手动添加。",
            ),
        )
        content.addView(space(12))
        content.addView(cleanupCard())
        content.addView(space(12))
        content.addView(listsInfoCard())
    }

    private fun cleanupCard(): LinearLayout = card(19).apply {
        addView(
            text(
                "卸载 App 不会自动删除规则，这里只清理已不存在的包名。",
                12f,
                Palette.MUTED,
            ),
        )
        val actionRow = horizontal().apply { setPadding(0, dp(12), 0, 0) }
        actionRow.addView(pill("清理已卸载应用规则", false) { cleanupUninstalledRules() })
        addView(actionRow)
    }

    private fun listsInfoCard(): LinearLayout = card(19).apply {
        addView(
            text(
                "这两份名单就是模块实际使用的配置。在共有应用里选「Play」会自动加入对国内商店隐藏，选「官方」会自动加入对 Play 隐藏；也可以在这里手动补充其他 App。两边都加 = 停更。",
                12f,
                Palette.MUTED,
            ),
        )
    }

    private fun cleanupUninstalledRules() {
        if (busy) return
        val installed = InstalledApps.load(this, includeSystem = true)
            .mapTo(HashSet()) { it.packageName }
        val removed = listOf(
            config.hiddenFromPlay,
            config.hiddenFromDomestic,
            config.excluded,
        ).sumOf { packages -> packages.count { it !in installed } }
        if (removed == 0) {
            Toast.makeText(this, "没有残留规则", Toast.LENGTH_SHORT).show()
            return
        }
        config = config.removeUninstalled(installed)
        dirty = true
        refreshSaveButton()
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
        Toast.makeText(
            this,
            "已清理 $removed 条残留规则，点右上角保存修改",
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun listSection(list: HideList, title: String, subtitle: String): LinearLayout {
        val card = card(19)
        val header = horizontal()
        val titleCol = vertical()
        titleCol.addView(text(title, 16f, Palette.TEXT, true))
        titleCol.addView(text(subtitle, 11f, Palette.MUTED).apply {
            setPadding(0, dp(4), 0, 0)
        })
        header.addView(weighted(titleCol, 1f))
        val entries = config.hiddenIn(list)
        header.addView(
            text(entries.size.toString(), 13f, Palette.ACCENT, true).apply {
                setPadding(dp(10), dp(2), dp(10), dp(2))
                background = roundedBackground(Palette.ACCENT_DARK, 999)
            },
        )
        card.addView(header)

        val actionRow = horizontal().apply { setPadding(0, dp(14), 0, 0) }
        actionRow.addView(
            pill("添加应用", false) { showAddDialog(list) },
        )
        card.addView(actionRow)

        if (entries.isEmpty()) {
            card.addView(text("名单为空", 12f, Palette.FAINT).apply {
                setPadding(0, dp(14), 0, 0)
            })
            return card
        }

        val ordered = entries.sortedWith(
            compareBy({ if (isCommon(it)) 1 else 0 }, { labelFor(it).lowercase() }),
        )
        for (packageName in ordered) {
            val common = isCommon(packageName)
            val row = horizontal().apply {
                if (common) {
                    setPadding(0, dp(12), 0, 0)
                } else {
                    setPadding(dp(10), dp(9), dp(10), dp(9))
                    background = roundedBackground(Palette.SURFACE_2, 12, Palette.WARN)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(10) }
                }
            }
            val info = vertical()
            info.addView(text(labelFor(packageName), 14f, Palette.TEXT, true))
            info.addView(text(packageName, 10f, Palette.FAINT).apply {
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(
                appIcon(packageName, labelFor(packageName), 30)
                    .margin(0, 0, dp(9), 0),
            )
            row.addView(weighted(info, 1f))
            row.addView(
                pill("移除", false) {
                    config = config.withHidden(list, packageName, false)
                    dirty = true
                    refreshSaveButton()
                    render()
                },
            )
            card.addView(row)
        }
        return card
    }

    private fun isCommon(packageName: String): Boolean =
        commonApps.any { it.packageName == packageName }

    private fun labelFor(packageName: String): String =
        commonApps.firstOrNull { it.packageName == packageName }?.label
            ?: installedCache?.firstOrNull { it.packageName == packageName }?.label
            ?: resolvedLabels.getOrPut(packageName) { resolveLabel(packageName) }
            ?: packageName

    private fun resolveLabel(packageName: String): String? = runCatching {
        packageManager.getApplicationLabel(
            packageManager.getApplicationInfo(packageName, 0),
        ).toString()
    }.getOrNull()

    private fun showAddDialog(list: HideList) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val outer = vertical().apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val sheet = card(24).apply {
            setPadding(dp(20), dp(18), dp(20), dp(20))
        }
        val header = horizontal()
        header.addView(
            weighted(
                text(
                    if (list == HideList.PLAY) "添加到「对 Play 隐藏」" else "添加到「对 ${config.officialStore.shortLabel} 隐藏」",
                    17f,
                    Palette.TEXT,
                    true,
                ),
                1f,
            ),
        )
        header.addView(pill("关闭", false) { dialog.dismiss() })
        sheet.addView(header)

        val search = EditText(this).apply {
            hint = "搜索应用名或包名"
            textSize = 13f
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.FAINT)
            setSingleLine(true)
            background = roundedBackground(Palette.SURFACE_2, 14, Palette.BORDER)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        sheet.addView(search, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(12) })

        var showSelected = false
        val check = CheckBox(this).apply {
            text = getString(R.string.show_selected_apps)
            textSize = 12f
            setTextColor(Palette.MUTED)
            buttonTintList = ColorStateList.valueOf(Palette.ACCENT)
            setPadding(0, dp(4), 0, 0)
        }
        sheet.addView(check)

        val status = text("", 11f, Palette.MUTED).apply {
            setPadding(0, dp(8), 0, dp(4))
        }
        sheet.addView(status)
        val candidateList = vertical()
        val listScroll = ScrollView(this).apply {
            addView(candidateList)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(300),
            )
        }
        sheet.addView(listScroll)

        val selected = LinkedHashSet<String>()
        val addButton = primaryButton("添加选中") {
            if (selected.isEmpty()) return@primaryButton
            selected.forEach { packageName ->
                config = config.withHidden(list, packageName, true)
            }
            dirty = true
            refreshSaveButton()
            dialog.dismiss()
            render()
        }
        sheet.addView(
            addButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) },
        )
        fun refreshAddButton() {
            addButton.text = if (selected.isEmpty()) "添加选中" else "添加选中 (${selected.size})"
            addButton.alpha = if (selected.isEmpty()) 0.5f else 1f
        }
        refreshAddButton()

        fun renderCandidates() {
            candidateList.removeAllViews()
            val installed = installedCache
            if (installed == null) {
                status.text = "正在读取已安装应用…"
                return
            }
            val query = search.text?.toString()?.trim()?.lowercase().orEmpty()
            val existing = config.hiddenIn(list)
            val candidates = installed.asMap().values
                .filter { app ->
                    app.packageName !in existing &&
                        app.packageName != this.packageName &&
                        (showSelected || (
                            config.sourceFor(app.packageName) == UpdateSource.NONE &&
                                !config.isExcluded(app.packageName)
                            )) &&
                        (query.isEmpty() ||
                            app.label.lowercase().contains(query) ||
                            app.packageName.lowercase().contains(query))
                }
                .sortedBy { it.label.lowercase() }
            status.text = if (candidates.isEmpty()) {
                "没有可添加的应用"
            } else {
                "${candidates.size} 个可添加"
            }
            for (app in candidates) {
                val row = horizontal().apply { setPadding(0, dp(8), 0, 0) }
                val info = vertical()
                info.addView(text(app.label, 13f, Palette.TEXT, true))
                info.addView(text(app.packageName, 10f, Palette.FAINT).apply {
                    setPadding(0, dp(2), 0, 0)
                })
                row.addView(
                    appIcon(app.packageName, app.label, 30)
                        .margin(0, 0, dp(8), 0),
                )
                row.addView(weighted(info, 1f))
                val checkbox = CheckBox(this).apply {
                    isChecked = app.packageName in selected
                    buttonTintList = ColorStateList.valueOf(Palette.ACCENT)
                    setPadding(0, 0, 0, 0)
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) {
                            selected.add(app.packageName)
                        } else {
                            selected.remove(app.packageName)
                        }
                        refreshAddButton()
                    }
                }
                row.addView(checkbox)
                candidateList.addView(row)
            }
        }

        check.setOnCheckedChangeListener { _, checked ->
            showSelected = checked
            renderCandidates()
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderCandidates()
            }

            override fun afterTextChanged(s: Editable?) {}
        })

        outer.addView(sheet)
        dialog.setContentView(outer)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.setOnShowListener {
            dialog.window?.setGravity(Gravity.BOTTOM)
            renderCandidates()
        }
        dialog.show()
        renderCandidates()
        Thread {
            val loaded = runCatching {
                InstalledApps.load(this, includeSystemApps)
            }.getOrNull()
            onUi {
                installedCache = loaded
                renderCandidates()
            }
        }.start()
    }

    private fun List<InstalledApp>.asMap(): Map<String, InstalledApp> =
        associateBy { it.packageName }

    @SuppressLint("ApplySharedPref")
    private fun renderSettings() {
        content.addView(text("设置", 20f, Palette.TEXT, true).apply {
            setPadding(dp(4), dp(4), 0, dp(2))
        })
        content.addView(text("只选一个国内商店；隐藏名单对所有应用生效。", 12f, Palette.MUTED).apply {
            setPadding(dp(4), 0, 0, dp(8))
        })

        content.addView(sectionLabel("官方商店"))
        val storeCard = card(19)
        for ((index, item) in OfficialStore.entries.withIndex()) {
            if (index > 0) {
                storeCard.addView(View(this).apply {
                    setBackgroundColor(Palette.BORDER)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(1),
                    ).apply { topMargin = dp(12); bottomMargin = dp(12) }
                })
            }
            val row = horizontal()
            val info = vertical()
            info.addView(text(item.label, 15f, Palette.TEXT, true))
            info.addView(text(item.storePackages.joinToString(" · "), 10f, Palette.FAINT).apply {
                setPadding(0, dp(4), 0, 0)
            })
            row.addView(weighted(info, 1f))
            row.addView(
                pill(
                    if (config.officialStore == item) "当前" else "切换",
                    config.officialStore == item,
                ) {
                    if (!busy && config.officialStore != item) {
                        config = config.withOfficialStore(item)
                        dirty = true
                        refreshSaveButton()
                        loadCache()
                        render()
                    }
                },
            )
            storeCard.addView(row)
        }
        content.addView(storeCard)

        content.addView(sectionLabel("Google Play 区域"))
        val regionCard = card(19)
        val regionRow = horizontal()
        val regionInfo = vertical()
        regionInfo.addView(text(playRegion.label, 15f, Palette.TEXT, true))
        regionInfo.addView(
            text(
                "只影响查询 Google Play 时使用的国家/地区，不会修改系统区域或语言。",
                12f,
                Palette.MUTED,
            ).apply { setPadding(0, dp(6), 0, 0) },
        )
        regionInfo.addView(
            text(
                "查询语言跟随系统；切换后点「完整检测」重新获取版本。",
                12f,
                Palette.MUTED,
            ).apply { setPadding(0, dp(2), 0, 0) },
        )
        regionRow.addView(weighted(regionInfo, 1f))
        regionRow.addView(pill("选择", true) { showRegionPicker() })
        regionCard.addView(regionRow)
        content.addView(regionCard)

        content.addView(sectionLabel("检测范围"))
        val scopeCard = card(19)
        val systemToggle = CheckBox(this).apply {
            text = "包含系统应用"
            textSize = 14f
            setTextColor(Palette.TEXT)
            buttonTintList = ColorStateList.valueOf(Palette.ACCENT)
            setPadding(0, 0, 0, 0)
            isChecked = includeSystemApps
        }
        systemToggle.setOnCheckedChangeListener { _, checked ->
            includeSystemApps = checked
            getSharedPreferences("settings", MODE_PRIVATE).edit()
                .putBoolean("include_system", checked)
                .commit()
            installedCache = null
            commonApps = visibleApps(cache)
            render()
        }
        scopeCard.addView(systemToggle)
        scopeCard.addView(
            text(
                "默认排除系统应用；打开后完整检测 / 增量检测才会把系统应用纳入。",
                12f,
                Palette.MUTED,
            ).apply { setPadding(0, dp(6), 0, 0) },
        )
        content.addView(scopeCard)

        content.addView(sectionLabel("LSPosed 模块"))
        val moduleCard = card(19)
        val moduleHeader = horizontal()
        moduleHeader.addView(text("版本号伪装", 15f, Palette.TEXT, true))
        moduleHeader.addView(weighted(View(this), 1f))
        moduleHeader.addView(pill("已内置", true, Palette.PLAY).apply {
            textSize = 10f
            setPadding(dp(8), dp(4), dp(8), dp(4))
        })
        moduleCard.addView(moduleHeader)
        moduleCard.addView(
            text(
                "只在商店进程里把名单内应用的版本号改为极大值，让商店认为它已是最新；不改安装、包名或签名。",
                12f,
                Palette.MUTED,
            ).apply { setPadding(0, dp(8), 0, 0) },
        )
        val activeScopes = listOf("Play" to Palette.PLAY) +
            (config.officialStore.shortLabel to Palette.OFFICIAL)
        val inactiveStore = OfficialStore.entries.firstOrNull { it != config.officialStore }
        val scopeRow = horizontal().apply { setPadding(0, dp(12), 0, 0) }
        for ((index, scope) in activeScopes.withIndex()) {
            scopeRow.addView(pill(scope.first, true, scope.second).apply {
                textSize = 10f
                setPadding(dp(9), dp(4), dp(9), dp(4))
            }.margin(if (index == 0) 0 else dp(6), 0, 0, 0))
        }
        moduleCard.addView(scopeRow)
        moduleCard.addView(
            text(
                buildString {
                    append("当前作用域仅 Play 和 ")
                    append(config.officialStore.label)
                    append("；保存后请在 LSPosed 勾选这两项，并强行停止对应商店再打开。")
                    inactiveStore?.let {
                        append("\n未选中的 ")
                        append(it.label)
                        append(" 不会生效。")
                    }
                },
                11f,
                Palette.FAINT,
            ).apply { setPadding(0, dp(10), 0, 0) },
        )
        val moduleActions = horizontal().apply { setPadding(0, dp(14), 0, 0) }
        moduleActions.addView(ghostButton("复制作用域") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val names = listOf("com.android.vending") + config.officialStore.storePackages
            clipboard.setPrimaryClip(ClipData.newPlainText("ChooseUpdate scopes", names.joinToString("\n")))
            Toast.makeText(this, "已复制作用域包名", Toast.LENGTH_SHORT).show()
        })
        moduleActions.addView(ghostButton("查看配置") { showJsonDialog() }.margin(dp(8), 0, 0, 0))
        moduleCard.addView(moduleActions)
        content.addView(moduleCard)

        content.addView(sectionLabel("缓存与检测"))
        val dataCard = card(19)
        dataCard.addView(infoRow("共有应用", commonApps.size.toString()))
        dataCard.addView(infoRow("商店识别", (cache?.storeCount ?: 0).toString()))
        dataCard.addView(infoRow("已排除", config.excluded.size.toString()))
        dataCard.addView(infoRow("缓存包数", (cache?.scanned?.size ?: 0).toString()))
        dataCard.addView(infoRow("缓存时间", formatTime(cache?.timestamp ?: 0L)))
        dataCard.addView(infoRow("上次保存", formatTime(config.savedAt)))
        dataCard.addView(infoRow("国内商店", config.officialStore.label))
        dataCard.addView(
            text("增量检测只处理新装/卸载，不刷新已有应用的商店版本；完整检测会刷新商店版本与上架变化。", 11f, Palette.FAINT).apply {
                setPadding(0, dp(10), 0, 0)
            },
        )
        val dataActions = horizontal().apply { setPadding(0, dp(14), 0, 0) }
        dataActions.addView(
            ghostButton(if (cache == null) "开始检测" else "增量检测") {
                startDetection(false)
            },
        )
        if (cache != null) {
            dataActions.addView(
                ghostButton("完整检测") { startDetection(true) }.margin(dp(8), 0, 0, 0),
            )
        }
        dataCard.addView(dataActions)
        content.addView(dataCard)

        content.addView(sectionLabel("备份与还原"))
        content.addView(backupCard())

        content.addView(sectionLabel("关于"))
        val aboutCard = card(19)
        aboutCard.addView(text("ChooseUpdate ${BuildConfig.VERSION_NAME}", 15f, Palette.TEXT, true))
        aboutCard.addView(
            text(
                "检测 Play、OPPO、小米商店的共有应用，并为 LSPosed 模块生成隐藏名单。",
                12f,
                Palette.MUTED,
            ).apply { setPadding(0, dp(6), 0, 0) },
        )
        aboutCard.addView(linkRow("项目主页", "https://github.com/mayziran/ChooseUpdate", "github.com/mayziran/ChooseUpdate"))
        content.addView(aboutCard)

        content.addView(
            text("ChooseUpdate ${BuildConfig.VERSION_NAME} · 名单即配置", 11f, Palette.FAINT).apply {
                setPadding(dp(4), dp(22), 0, 0)
            },
        )
    }

    private fun showRegionPicker() {
        val regions = PlayRegions.all
        val labels = regions.map { it.label }.toTypedArray()
        val current = regions.indexOfFirst { it.code == playRegion.code }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Google Play 区域")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                playRegion = regions[which]
                PlayRegionStore.save(this, playRegion)
                dialog.dismiss()
                render()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun linkRow(label: String, url: String, display: String): LinearLayout = horizontal().apply {
        setPadding(0, dp(12), 0, 0)
        addView(weighted(text(label, 12f, Palette.MUTED), 1f))
        addView(text(display, 12f, Palette.ACCENT, true).apply {
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(label, url))
                    Toast.makeText(this@MainActivity, "已复制链接", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    private fun infoRow(label: String, value: String): LinearLayout = horizontal().apply {
        setPadding(0, dp(10), 0, 0)
        addView(weighted(text(label, 12f, Palette.MUTED), 1f))
        addView(text(value, 12f, Palette.TEXT, true))
    }

    private fun backupCard(): LinearLayout = card(19).apply {
        addView(infoRow("备份目录", backupTreeName ?: "未选择"))
        addView(
            text(
                "把当前隐藏名单、排除列表和国内商店选择写入目录；还原后点右上角保存生效。",
                11f,
                Palette.FAINT,
            ).apply { setPadding(0, dp(8), 0, 0) },
        )
        val actions = horizontal().apply { setPadding(0, dp(14), 0, 0) }
        actions.addView(
            ghostButton(if (backupTreeUri == null) "选择目录" else "更换目录") {
                chooseBackupDirectory()
            },
        )
        if (backupTreeUri != null) {
            actions.addView(ghostButton("备份") { createBackup() }.margin(dp(8), 0, 0, 0))
            actions.addView(ghostButton("还原") { showRestorePicker() }.margin(dp(8), 0, 0, 0))
        }
        addView(actions)
    }

    private fun chooseBackupDirectory() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            )
        }
        runCatching { startActivityForResult(intent, REQ_BACKUP_DIR) }.onFailure {
            Toast.makeText(this, "无法打开目录选择器", Toast.LENGTH_SHORT).show()
        }
    }

    private fun createBackup() {
        if (busy) return
        val tree = backupTreeUri ?: return
        val name = runCatching { ConfigBackup.create(this, tree, config) }.getOrElse {
            Toast.makeText(this, "备份失败：${it.message ?: "无法写入目录"}", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "已备份：$name", Toast.LENGTH_SHORT).show()
    }

    private fun showRestorePicker() {
        val tree = backupTreeUri ?: return
        val files = runCatching { ConfigBackup.list(this, tree) }.getOrElse {
            Toast.makeText(this, "读取备份目录失败：${it.message ?: "无权限"}", Toast.LENGTH_LONG).show()
            return
        }
        if (files.isEmpty()) {
            Toast.makeText(this, "目录里没有 ChooseUpdate 备份", Toast.LENGTH_SHORT).show()
            return
        }
        val deleted = HashSet<String>()
        val entries = files.map { file ->
            BackupEntry(file = file, loading = true)
        }.toMutableList()

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val sheet = card(24).apply { setPadding(dp(20), dp(18), dp(20), dp(20)) }
        sheet.addView(text("选择备份", 17f, Palette.TEXT, true))
        sheet.addView(
            text("点击还原；长按删除备份文件。", 11f, Palette.FAINT).apply {
                setPadding(0, dp(6), 0, 0)
            },
        )
        val list = vertical()
        val listScroll = ScrollView(this).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(360),
            )
        }
        sheet.addView(listScroll)
        val close = primaryButton("关闭") { dialog.dismiss() }
        sheet.addView(
            close,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14) },
        )
        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        }

        fun renderEntries() {
            list.removeAllViews()
            if (entries.isEmpty()) {
                list.addView(text("目录里没有 ChooseUpdate 备份", 12f, Palette.FAINT))
                return
            }
            entries.forEachIndexed { index, entry ->
                val row = vertical().apply {
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = roundedBackground(Palette.SURFACE_2, 12)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { restoreBackup(entry, dialog) }
                    setOnLongClickListener {
                        confirmDeleteBackup(entry) { removed ->
                            if (removed) {
                                deleted += entry.file.uri.toString()
                                entries.remove(entry)
                                renderEntries()
                            }
                        }
                        true
                    }
                }
                row.addView(text(entry.file.name, 12f, Palette.TEXT, true))
                row.addView(
                    text(
                        backupSummary(entry),
                        10f,
                        when {
                            entry.loading -> Palette.FAINT
                            entry.config == null -> Palette.WARN
                            else -> Palette.MUTED
                        },
                    ).apply { setPadding(0, dp(4), 0, 0) },
                )
                list.addView(row.margin(0, if (index == 0) 0 else dp(8), 0, 0))
            }
        }

        renderEntries()
        dialog.show()
        Thread {
            val loaded = files.map { file ->
                val result = runCatching { ConfigStore.parse(ConfigBackup.read(this, file.uri)) }
                BackupEntry(
                    file = file,
                    config = result.getOrNull(),
                    error = result.exceptionOrNull()?.message,
                    loading = false,
                )
            }
            onUi {
                if (!dialog.isShowing) return@onUi
                entries.removeAll { it.loading }
                entries.addAll(loaded.filter { it.file.uri.toString() !in deleted })
                renderEntries()
            }
        }.start()
    }

    private data class BackupEntry(
        val file: BackupFile,
        val config: UpdateConfig? = null,
        val error: String? = null,
        val loading: Boolean = false,
    )

    private fun backupSummary(entry: BackupEntry): String {
        if (entry.loading) return "读取中…"
        val restored = entry.config
            ?: return "无法解析：${entry.error ?: "格式不支持"}"
        return buildString {
            append(formatTime(entry.file.modifiedAt))
            append(" · ")
            append(restored.officialStore.shortLabel)
            append(" · Play ")
            append(restored.hiddenFromPlay.size)
            append(" / 国内 ")
            append(restored.hiddenFromDomestic.size)
            append(" / 排除 ")
            append(restored.excluded.size)
        }
    }

    private fun restoreBackup(entry: BackupEntry, dialog: Dialog) {
        if (entry.loading) {
            Toast.makeText(this, "备份信息仍在读取，请稍候", Toast.LENGTH_SHORT).show()
            return
        }
        val restored = entry.config ?: run {
            Toast.makeText(this, "无法解析：${entry.error ?: "格式不支持"}", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("还原备份")
            .setMessage(
                "${entry.file.name}\n${backupSummary(entry)}\n\n将覆盖当前未保存的配置。",
            )
            .setPositiveButton("还原") { _, _ -> applyRestore(restored, dialog) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun applyRestore(restored: UpdateConfig, dialog: Dialog) {
        config = restored
        dirty = true
        loadCache()
        refreshSaveButton()
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
        dialog.dismiss()
        Toast.makeText(this, "已还原，点右上角保存修改", Toast.LENGTH_SHORT).show()
    }

    private fun confirmDeleteBackup(entry: BackupEntry, onDone: (Boolean) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("删除备份")
            .setMessage(entry.file.name)
            .setPositiveButton("删除") { _, _ ->
                val deleted = runCatching { ConfigBackup.delete(this, entry.file.uri) }
                    .getOrDefault(false)
                if (deleted) {
                    Toast.makeText(this, "已删除备份", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "删除失败：目录不可写或文件已不存在", Toast.LENGTH_LONG).show()
                }
                onDone(deleted)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showJsonDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val sheet = card(24).apply { setPadding(dp(20), dp(18), dp(20), dp(20)) }
        sheet.addView(text("模块配置预览", 17f, Palette.TEXT, true))
        sheet.addView(
            text("当前未保存内容；点右上角保存后模块才会读取。", 11f, Palette.FAINT).apply {
                setPadding(0, dp(6), 0, 0)
            },
        )
        val json = config.toJson().toString(2)
        val jsonText = text(json, 11f, Palette.MUTED).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, 0)
        }
        val jsonScroll = ScrollView(this).apply {
            addView(jsonText)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(360),
            )
        }
        sheet.addView(jsonScroll)
        val actions = horizontal().apply { setPadding(0, dp(14), 0, 0) }
        actions.addView(ghostButton("复制") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("ChooseUpdate config", json))
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
        })
        actions.addView(primaryButton("关闭") { dialog.dismiss() }.margin(dp(8), 0, 0, 0))
        sheet.addView(actions)
        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun persistConfig() {
        config = config.copy(savedAt = System.currentTimeMillis())
        ConfigStore.save(this, config)
        dirty = false
        refreshSaveButton()
    }

    private fun saveConfig() {
        if (busy) return
        persistConfig()
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
        Toast.makeText(this, "已保存，强行停止应用商店后生效", Toast.LENGTH_SHORT).show()
    }

    private fun loadCache() {
        cache = CacheStore.load(this, config.officialStore.prefValue)
        commonApps = visibleApps(cache)
    }

    private fun visibleApps(value: StoreCache?): List<CachedApp> =
        value?.apps.orEmpty().filter { includeSystemApps || !it.system }

    private fun emptyState(title: String, subtitle: String): LinearLayout = card(19).apply {
        addView(text(title, 15f, Palette.TEXT, true))
        addView(text(subtitle, 12f, Palette.MUTED).apply {
            setPadding(0, dp(7), 0, 0)
        })
    }

    private fun startDetection(full: Boolean) {
        if (busy) return
        tab = MainTab.COMMON
        busy = true
        statusMessage = "准备检测…"
        render()
        val activeStore = config.officialStore
        Thread {
            var outcome: ScanOutcome? = null
            var failure: String? = null
            try {
                val existing = CacheStore.load(this, activeStore.prefValue)
                val result = if (full || existing == null) {
                    fullScan(activeStore, existing)
                } else {
                    incrementalScan(activeStore, existing)
                }
                CacheStore.save(this, activeStore.prefValue, result.cache)
                outcome = result
            } catch (error: Throwable) {
                failure = error.message ?: error.javaClass.simpleName
            }
            // UI state is only mutated on the main thread. Saving the cache above stays off it.
            onUi {
                val result = outcome
                if (result != null) {
                    cache = result.cache
                    commonApps = visibleApps(result.cache)
                    statusMessage = result.statusText
                } else {
                    statusMessage = "检测失败：${failure ?: "未知错误"}"
                }
                busy = false
                render()
                if (result != null && result.removedCount > 0) {
                    Toast.makeText(
                        this@MainActivity,
                        "已移除 ${result.removedCount} 个已卸载应用",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }.start()
    }

    private fun fullScan(store: OfficialStore, previous: StoreCache?): ScanOutcome {
        val scanStartedAt = System.currentTimeMillis()
        val installed = InstalledApps.load(this, includeSystemApps)
        setStatus("已安装 ${installed.size} 个，查询 ${store.label}…")
        val storeApps = checkStore(store, installed)
        setStatus("${store.label} 识别 ${storeApps.size} 个，检查 Google Play…")
        setProgress(0, storeApps.size.coerceAtLeast(1))
        val check = checkPlay(installed, storeApps)
        val apps = check.apps.toMutableList()
        if (check.failedPackages.isNotEmpty() && previous != null) {
            val known = apps.mapTo(HashSet()) { it.packageName }
            val cached = previous.apps.associateBy { it.packageName }
            for (packageName in check.failedPackages) {
                if (packageName in known) continue
                cached[packageName]?.let(apps::add)
            }
            apps.sortBy { it.label.lowercase() }
        }
        val cache = StoreCache(
            timestamp = scanStartedAt,
            storeCount = storeApps.size,
            scanned = installed.map { it.packageName }
                .filterNot { it in check.failedPackages }
                .toMutableSet(),
            apps = apps,
        )
        val statusText = buildString {
            append("已安装 ").append(installed.size)
            append(" · ").append(store.label).append(" 识别 ").append(storeApps.size)
            append(" · 两边都有 ").append(apps.size)
            if (check.failures > 0) append(" · Play 失败 ").append(check.failures)
        }
        return ScanOutcome(
            cache = cache,
            statusText = statusText,
        )
    }

    private fun incrementalScan(store: OfficialStore, cache: StoreCache): ScanOutcome {
        val scanStartedAt = System.currentTimeMillis()
        val installed = InstalledApps.load(this, includeSystemApps)
        val installedByPackage = installed.associateBy { it.packageName }
        val currentPackages = installed.map { it.packageName }.toSet()
        val removed = cache.scanned - currentPackages
        cache.scanned.retainAll(currentPackages)

        // Local updates only refresh cached installed metadata; they do not need a store query.
        cache.apps = cache.apps.mapNotNull { cached ->
            val local = installedByPackage[cached.packageName] ?: return@mapNotNull null
            cached.copy(
                label = local.label,
                installedVersion = local.versionName,
                installer = local.installer,
                system = local.isSystem,
                firstInstallTime = local.firstInstallTime,
                lastUpdateTime = local.lastUpdateTime,
            )
        }.toMutableList()

        val newPackages = currentPackages - cache.scanned
        val candidates = newPackages.mapNotNull { installedByPackage[it] }
        cache.apps.removeAll { it.packageName in newPackages }
        cache.timestamp = scanStartedAt

        if (candidates.isEmpty()) {
            val statusText = buildString {
                append("已安装 ").append(installed.size)
                append(" · 共有 ").append(cache.apps.size)
                append(" · 没有新装")
                if (removed.isNotEmpty()) {
                    append(" · 已移除 ").append(removed.size).append(" 个已卸载")
                }
            }
            return ScanOutcome(
                cache = cache,
                statusText = statusText,
                removedCount = removed.size,
            )
        }

        setStatus("发现 ${candidates.size} 个新装应用，查询 ${store.label}…")
        setProgress(0, candidates.size.coerceAtLeast(1))
        val storeApps = checkStore(store, candidates)
        setStatus("${store.label} 识别 ${storeApps.size} 个，检查 Google Play…")
        setProgress(0, storeApps.size.coerceAtLeast(1))
        val check = checkPlay(installed, storeApps)
        // Leave failed packages out of scanned so the next incremental scan retries them.
        cache.scanned.addAll(newPackages - check.failedPackages)
        cache.apps.addAll(check.apps)
        cache.apps.sortBy { it.label.lowercase() }
        cache.timestamp = scanStartedAt
        val statusText = buildString {
            append("已安装 ").append(installed.size)
            append(" · 共有 ").append(cache.apps.size)
            append(" · 新装检查 ").append(candidates.size)
            if (removed.isNotEmpty()) {
                append(" · 已移除 ").append(removed.size).append(" 个已卸载")
            }
            if (check.failures > 0) append(" · Play 失败 ").append(check.failures)
        }
        return ScanOutcome(
            cache = cache,
            statusText = statusText,
            removedCount = removed.size,
        )
    }

    private fun checkStore(store: OfficialStore, apps: List<InstalledApp>): List<StoreApp> =
        when (store) {
            OfficialStore.OPPO -> OppoClient.check(this, apps)
            OfficialStore.XIAOMI -> XiaomiClient.check(this, apps)
        }

    private fun checkPlay(
        installed: List<InstalledApp>,
        storeApps: List<StoreApp>,
    ): PlayCheck {
        val installedByPackage = installed.associateBy { it.packageName }
        val packages = storeApps.map { it.packageName }
        val batch = PlayClient.checkMany(packages, playRegion.locale(), applicationContext) { done ->
            setProgress(done, packages.size.coerceAtLeast(1))
        }
        val apps = storeApps
            .mapNotNull { app ->
                val play = batch.results[app.packageName]
                if (play?.available != true) return@mapNotNull null
                val local = installedByPackage[app.packageName]
                CachedApp(
                    packageName = app.packageName,
                    label = local?.label ?: app.displayName,
                    installedVersion = local?.versionName.orEmpty(),
                    officialVersion = app.versionName,
                    playVersion = play.version,
                    installer = local?.installer.orEmpty(),
                    system = local?.isSystem == true,
                    firstInstallTime = local?.firstInstallTime ?: 0L,
                    lastUpdateTime = local?.lastUpdateTime ?: 0L,
                )
            }
            .sortedBy { it.label.lowercase() }
        return PlayCheck(apps, batch.failures, batch.failedPackages)
    }

    private fun setStatus(message: String) {
        statusMessage = message
        onUi { statusLine?.text = message }
    }

    private fun setProgress(current: Int, max: Int) {
        onUi {
            progressBar?.max = max
            progressBar?.progress = current
        }
    }

    private fun formatDate(timestamp: Long): String =
        if (timestamp <= 0L) {
            "未知"
        } else {
            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(timestamp))
        }

    private fun formatTime(timestamp: Long): String =
        if (timestamp <= 0L) {
            "未知"
        } else {
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
        }

    private fun openPlay(packageName: String) {
        launchFirst(
            listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
                    .setPackage("com.android.vending"),
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$packageName"),
                ),
            ),
            "没有可打开 Play 商店的应用",
        )
    }

    private fun openOfficial(packageName: String, label: String, store: OfficialStore) {
        if (store == OfficialStore.XIAOMI) {
            // Xiaomi's direct detail deeplink requires an appClientId/sign issued to the
            // developer; without it the store shows the retired detail-page message. Search
            // is the only unsigned entry that still works.
            val query = Uri.encode(label.ifBlank { packageName })
            launchFirst(
                listOf(viewIntent("mimarket://search?q=$query", "com.xiaomi.market")),
                "没有可打开小米应用商店的应用",
            )
            return
        }
        val candidates = mutableListOf<Intent>()
        for (storePackage in store.storePackages) {
            candidates += viewIntent("oppomarket://details?packagename=$packageName", storePackage)
            candidates += viewIntent("oppomarket://details?id=$packageName", storePackage)
            candidates += viewIntent("softmarket://details?id=$packageName", storePackage)
            candidates += viewIntent("market://details?id=$packageName", storePackage)
            packageManager.getLaunchIntentForPackage(storePackage)?.let(candidates::add)
        }
        launchFirst(candidates, "没有可打开 ${store.label} 的应用")
    }

    private fun viewIntent(uri: String, packageName: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(packageName)

    private fun launchFirst(candidates: List<Intent>, error: String) {
        for (intent in candidates) {
            val resolved = runCatching { intent.resolveActivity(packageManager) }.getOrNull()
            if (resolved != null && runCatching { startActivity(intent) }.isSuccess) return
        }
        Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
    }

    private fun onUi(block: () -> Unit) = runOnUiThread(block)

    private companion object {
        const val REQ_BACKUP_DIR = 1001
    }
}
