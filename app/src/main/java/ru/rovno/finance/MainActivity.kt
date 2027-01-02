package ru.rovno.finance

import android.animation.ValueAnimator
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.database.sqlite.SQLiteConstraintException
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.*
import java.time.YearMonth
import java.util.concurrent.Executors

enum class Page(val title: String, val icon: Int) {
    HOME("Финансы", R.drawable.ic_finance),
    HISTORY("История", R.drawable.ic_history),
    GOALS("Цели", R.drawable.ic_goal),
    STATS("Аналитика", R.drawable.ic_stats),
    DEBTS("Долги", R.drawable.ic_debts),
    SETTINGS("Настройки", R.drawable.ic_settings)
}

private data class ScreenData(
    val prefs: Preferences, val at: Period, val active: List<YearMonth>,
    val report: Report?, val history: HistoryPage?, val debts: List<Debt>,
    val subcategories: SubcategoryReport?, val points: List<ExpensePoint>?, val goals: List<Goal>, val rules: List<Schedule>,
    val forecast: Forecast?
)

class MainActivity : Activity() {
    internal lateinit var access: AppLock
    internal val privacy by lazy { BalancePrivacy(this) }
    internal val samples by lazy { TrainingPhotos(applicationContext) }
    private var observedDay=java.time.LocalDate.now()
    private fun syncDay() {
        val today=java.time.LocalDate.now()
        if(today==observedDay) return
        val previous=YearMonth.from(observedDay)
        observedDay=today
        if(page==Page.HOME && period.month==previous) period=period.copy(month=YearMonth.from(today))
    }
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) access.protect()
            else if(resumed && !access.blocking) {
                syncDay()
                if(page==Page.HOME) refresh(true)
            }
        }
    }
    internal var tileFocus:TileFocus?=null
    internal var scheduleHint=false
    internal var noticesOpen = false
    internal var noticeDrawer:NoticeDrawer?=null
    internal var settingsSection: SettingsSection? = null
        private set

    internal fun openSettings(section: SettingsSection? = null) {
        noticesOpen = false
        mapOpen = false
        historyFilter = HistoryFilter()
        settingsSection = section
        page = Page.SETTINGS
        refresh()
    }

    internal fun syncNavigation() {
        navigation.visibility = if (access.blocking || (page == Page.SETTINGS && settingsSection != null))
            View.GONE else View.VISIBLE
    }
    private lateinit var ledger: Ledger
    internal val receipts = ReceiptFlow(this)
    internal var locationEditor: ExpenseLocation? = null
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var backgroundRoot: LinearLayout

    private val statusFill = android.graphics.Paint()

    @Suppress("DEPRECATION")
    internal fun syncStatusBar() {
        val color = when {
            page==Page.HOME && noticesOpen -> noticeBackground
            page==Page.HOME && (content.getChildAt(0)?.scrollY ?: 0) < NOTICE_HEIGHT_DP.dp -> noticeTint
            page==Page.HOME || sectionStyle -> FinanceStyle.canvas
            else -> backdrop
        }
        if (Build.VERSION.SDK_INT < 30) {
            if (window.statusBarColor != color) window.statusBarColor = color
        } else if (statusFill.color != color) {
            statusFill.color = color
            backgroundRoot.invalidate()
        }
    }

    internal fun changeRequireWord(enabled: Boolean) {
        preferences = preferences.copy(requireWord = enabled)
        query({ setRequireWord(enabled) }, { refresh(true) }) {}
    }

    internal fun changeExpenseLocations(enabled: Boolean) {
        preferences = preferences.copy(expenseLocations = enabled)
        query({ setExpenseLocations(enabled) }, { refresh(true) }) {}
    }

    internal fun changeStoreIcons(enabled: Boolean) {
        preferences = preferences.copy(storeIcons = enabled)
        query({ setStoreIcons(enabled) }, { refresh(true) }) {}
    }

    @Suppress("DEPRECATION")
    private fun paintChrome() {
        if(Build.VERSION.SDK_INT>=30) window.statusBarColor=android.graphics.Color.TRANSPARENT
        syncStatusBar()
        window.navigationBarColor = backdrop
        window.themeBars()
        backgroundRoot.setBackgroundColor(backdrop)
        navigation.background = null
    }

    internal lateinit var content: FrameLayout
    private lateinit var navigation: LinearLayout
    private var revision = 0
    var page = Page.HOME
        private set
    var period = Period()
        private set
    var preferences = Preferences(emptyList(), 0, true)
        private set
    internal var historyFilter = HistoryFilter()
        private set
    var statsKind = Kind.EXPENSE
    internal var statsProducts = false
    internal var statsBySubcategory = false
    internal var statsCategoryId: Long? = null
    internal var statsSubcategory: String? = null
    internal var mapOpen = false
    internal var resumed = false
        private set
    internal var foregroundMaps = false
    internal var mapCategory: Long? = null
    internal var mapSub: String? = null
    private val source by lazy { TileSource(java.io.File(cacheDir,"streets")) }
    internal var tiles = MapTiles { key -> source.read(key) }
    internal fun reviseHistorySub(id: Long, changes: List<Pair<String,String>>) {
        if (historyFilter.category?.id != id) return
        for ((old, next) in changes) if (historyFilter.subcategory?.subKey() == old.subKey())
            historyFilter = historyFilter.copy(subcategory = next)
    }
    internal var debtFilter = 0
    val collapsed = mutableSetOf<Kind>()
    private var previousPage = Page.HOME

    override fun onCreate(savedInstanceState: Bundle?) {
        Appearance.dark = true
        setTheme(if(darkTheme) R.style.AppTheme else R.style.LightAppTheme)
        super.onCreate(savedInstanceState)
        ledger = Ledger(applicationContext)
        if (savedInstanceState != null) {
            page = Page.entries[savedInstanceState.getInt("page")]
            if (page == Page.SETTINGS) settingsSection = SettingsSection.entries.firstOrNull {
                it.name == savedInstanceState.getString("settingsSection")
            }
            mapOpen = savedInstanceState.getBoolean("map") && page == Page.STATS
            period = Period(YearMonth.parse(savedInstanceState.getString("period")), savedInstanceState.getBoolean("year"))
        }
        if(savedInstanceState==null && intent?.action==DEBT_LINK) {
            page=Page.DEBTS
            debtFilter=1
        }
        Appearance.apple = getPreferences(MODE_PRIVATE).getBoolean("appleEmoji", false)
        val root = object : LinearLayout(this@MainActivity) {
            init {
                orientation = VERTICAL
                setWillNotDraw(false)
            }

            // Paint the system inset with the root so a scroll cannot detach its fill.
            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas)
                if (paddingTop > 0) canvas.drawRect(0f,0f,width.toFloat(),paddingTop.toFloat(),statusFill)
            }
        }
        backgroundRoot = root
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.isStatusBarContrastEnforced = false
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                syncStatusBar()
                insets
            }
        }
        content = root.put(FrameLayout(this), fill, 0, 1f)
        navigation = root.put(row().apply {
            pad(5, 5)
        })
        (navigation.layoutParams as LinearLayout.LayoutParams).setMargins(12.dp, 4.dp, 12.dp, 10.dp)
        paintChrome()
        setContentView(root)
        access = AppLock(this, root)
        access.open()
        samples.resumeUploads()
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
    }

    @Deprecated("Storage Access Framework callback")
    public override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        access.afterUnlock {
            if (!receipts.onResult(requestCode, resultCode, data)) {
                val uri = data?.data
                if (resultCode != RESULT_OK || uri == null) cancelFolderSelection(requestCode)
                else if (!copyResult(requestCode, uri)) handleCsvFile(requestCode, uri)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page.ordinal)
        outState.putString("settingsSection", settingsSection?.name)
        outState.putBoolean("map", mapOpen)
        outState.putString("period", period.month.toString())
        outState.putBoolean("year", period.yearMode)
    }

    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        if(intent.action==DEBT_LINK) access.afterUnlock {
            debtFilter=1
            go(Page.DEBTS)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        syncDay()
        privacy.resume()
        if (!access.blocking) {
            resumeContent()
            if((page==Page.HOME || page==Page.DEBTS) && content.childCount>0) refresh(true)
        }
    }

    internal fun resumeContent() {
        foregroundMaps = true
        locationEditor?.resume()
    }

    override fun onPause() {
        pageMotion?.end()
        tileFocus?.dismiss()
        resumed = false
        privacy.pause()
        foregroundMaps = false
        locationEditor?.pause()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == DEBT_PERMISSION && !access.blocking) refresh(true)
        if (requestCode == ExpenseLocation.REQUEST) locationEditor?.permissionChanged()
    }

    override fun onStop() {
        access.protect()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(screenOff)
        access.sheets.toList().forEach { it.dispose() }
        locationEditor?.pause()
        locationEditor = null
        receipts.destroy()
        tiles.close()
        super.onDestroy()
        worker.execute { ledger.close() }
        worker.shutdown()
    }

    // One queue orders all reads and transactions. Ignore obsolete page requests on rapid navigation.
    fun <T> query(work: Ledger.() -> T, failed: () -> Unit = {}, result: (T) -> Unit) {
        if (isDestroyed || isFinishing) return
        worker.execute {
            val request = runCatching { ledger.work() }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                request.fold(result) {
                    failed()
                    when (it) {
                        is UserError -> message(it.message.orEmpty())
                        is CsvException -> message(it.message ?: "Проверьте CSV-файл")
                        is java.io.IOException, is SecurityException -> message("Не удалось открыть или записать файл")
                        is SQLiteConstraintException -> message("Такая запись уже есть")
                        else -> {
                            Log.e("Rovno", "Ошибка базы данных", it)
                            message("Не удалось выполнить операцию. Проверьте свободное место.")
                        }
                    }
                }
            }
        }
    }

    fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    internal fun openHistory(filter: HistoryFilter) {
        if (page != Page.HISTORY) previousPage = page
        historyFilter = filter
        page = Page.HISTORY
        refresh()
    }

    // Keep the search field attached while results change. Discard slower earlier requests.
    internal fun filterHistory(filter: HistoryFilter, delay: Long, done: (HistoryPage) -> Unit) {
        if (page != Page.HISTORY) return
        historyFilter = filter
        val token = ++revision
        content.postDelayed({
            if (token == revision) query({ filter.read(this) }) {
                if (token == revision) done(it)
            }
        }, delay)
    }

    fun go(target: Page, category: Category? = null, at: Period = period) {
        noticesOpen = false
        mapOpen = false
        period = at
        settingsSection = null
        if (target == Page.HISTORY) return openHistory(HistoryFilter(category))
        historyFilter = HistoryFilter()
        page = target
        refresh()
    }

    fun selectPeriod(newPeriod: Period) {
        if (newPeriod.month.year !in 1000..9999) return
        period = newPeriod
        refresh()
    }

    private var displayedPage:Page?=null
    private var displayedHidden=false
    private var pageMotion:ValueAnimator?=null

    private fun replacePage(target:Page,view:View) {
        pageMotion?.end()
        val previous=displayedPage
        val old=content.getChildAt(0)
        val animate=previous!=null && previous!=target && displayedHidden==privacy.hidden &&
            resumed && !access.blocking && content.width>0 && ValueAnimator.areAnimatorsEnabled()
        if(previous==target && displayedHidden!=privacy.hidden && ValueAnimator.areAnimatorsEnabled()) {
            fun reveal(v:View) {
                if(v is Figure && (v.text==HIDDEN_AMOUNT || v.text.any(Char::isDigit))) {
                    v.alpha=.35f
                    v.animate().alpha(1f).setDuration(150L).start()
                } else if(v is android.view.ViewGroup) for(i in 0 until v.childCount) reveal(v.getChildAt(i))
            }
            reveal(view)
        }
        displayedPage=target
        displayedHidden=privacy.hidden
        content.removeAllViews()
        content.addView(view,fill,fill)
        if(!animate || old==null) return

        // Only the content moves. The outgoing page is decorative and cannot accept input.
        content.overlay.add(old)
        val shift=content.width * (if(target.ordinal>previous.ordinal) .105f else -.105f)
        fun frame(t:Float) {
            view.alpha=t
            view.translationX=shift*(1f-t)
            old.alpha=1f-t
            old.translationX=-shift*t
        }
        frame(0f)
        pageMotion=ValueAnimator.ofFloat(0f,1f).apply {
            duration=145L
            interpolator=android.view.animation.PathInterpolator(.2f,0f,0f,1f)
            addUpdateListener { frame(it.animatedValue as Float) }
            addListener(object:android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation:android.animation.Animator) {
                    content.overlay.remove(old)
                    pageMotion=null
                }
            })
        }
        pageMotion?.start()
    }

    fun refresh(keepScroll: Boolean = false) {
        val token = ++revision
        val target = page
        val showMap = mapOpen && target == Page.STATS
        val at = period
        val filter = historyFilter
        val y = if (keepScroll) content.getChildAt(0)?.scrollY ?: 0 else 0
        val list = if (keepScroll && target == Page.HISTORY) content.findViewById<ListView>(android.R.id.list) else null
        val firstRow = list?.firstVisiblePosition ?: 0
        val rowTop = list?.getChildAt(0)?.top ?: 0
        query({
            val current=runSchedules()
            val rules=if(target==Page.HOME) orderedPayments(current) else current
            val debts=if(target==Page.HOME || target==Page.DEBTS || target==Page.HISTORY || target==Page.SETTINGS) {
                debts().also { all ->
                    runCatching { DebtReminders.sync(applicationContext,all) }
                        .onFailure { Log.w("Rovno","Could not update debt reminders",it) }
                }
            } else emptyList()
            val active = if (target == Page.STATS) activeMonths() else emptyList()
            val chosen = at.withActivity(active)
            val report=when(target) {
                    Page.HOME -> report(chosen,tileOrder=true)
                    Page.STATS -> report(chosen)
                    else -> null
                }
            val forecast=if(target==Page.HOME) forecast(chosen,report!!,
                forecastPrefs.getString(chosen.budgetKey,null)?.let(::parseAmount),rules=current,loans=debts)?.let { forecastSettings(it) } else null
            ScreenData(preferences(),chosen,active,report,
                if (target == Page.HISTORY) filter.read(this, limit = firstRow + 60) else null,
                debts,
                if (target == Page.STATS && !showMap) subcategoryReport(chosen) else null,
                if (showMap) expensePoints(chosen) else null, if (target == Page.GOALS) goals() else emptyList(),rules,forecast)
        }) { (prefs, chosen, active, report, history, debts, subs, points, goals, rules, forecast) ->
            if (token != revision) return@query
            period = chosen
            preferences = prefs
            tileFocus?.dismiss()
            noticeDrawer=null
            val view = when (target) {
                Page.HOME -> scroll(financePage(report!!,debts,rules,forecast))
                Page.STATS -> if (points != null) mapScreen(report!!, active, points)
                    else scroll(analytics(report!!, active, subs!!))
                Page.HISTORY -> historyScreen(history!!, firstRow, rowTop)
                Page.GOALS -> scroll(goalPage(goals))
                Page.DEBTS -> scroll(debtPage(debts))
                Page.SETTINGS -> scroll(settings())
            }
            replacePage(target,view)
            if(target==Page.HOME) view.setOnScrollChangeListener { _,_,_,_,_ -> syncStatusBar() }
            if(target==Page.HOME && noticesOpen) noticeDrawer?.restore()
            syncStatusBar()
            if (y != 0 && view is ScrollView) {
                view.addOnLayoutChangeListener(object:View.OnLayoutChangeListener {
                    override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int) {
                        v.removeOnLayoutChangeListener(this)
                        v.scrollTo(0,y)
                    }
                })
            }
            renderNav()
        }
    }

    @Suppress("DEPRECATION")
    private fun renderNav() {
        val styled=page==Page.HOME || sectionStyle
        val base=if(styled) FinanceStyle.canvas else backdrop
        backgroundRoot.setBackgroundColor(base)
        window.navigationBarColor=base
        navigation.background=if(styled) shape(FinanceStyle.bar,22,FinanceStyle.border) else null
        syncNavigation()
        navigation.removeAllViews()
        for (item in Page.entries) {
            if (item == Page.HISTORY) continue
            val active = page == item || (page == Page.HISTORY && item == Page.HOME)
            val color = if(styled) { if(active) FinanceStyle.accent else FinanceStyle.secondary } else if (active) blue else muted
            val tab = column().apply {
                gravity = Gravity.CENTER
                isSelected = active
                pad(1, 7)
                put(icon(item.icon, color, 23), 23.dp, 23.dp)
                put(figure(item.title, if (resources.configuration.screenWidthDp < 365) 9 else 10,
                    color, Gravity.CENTER).single().apply { if(styled) financeFont() }, top = 4)
                tap { go(item) }
            }
            navigation.put(tab, 0, wrap, 1f)
        }
    }

    private fun scroll(child: View) = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(child, fill, wrap)
    }

    @Suppress("DEPRECATION")
    @Deprecated("System back callback for API 26+")
    override fun onBackPressed() {
        when {
            access.blocking -> access.back()
            tileFocus!=null -> tileFocus?.dismiss()
            noticeDrawer?.showing==true -> noticeDrawer?.close()
            page == Page.SETTINGS && settingsSection != null -> openSettings()
            page == Page.STATS && mapOpen -> go(Page.STATS)
            page == Page.HISTORY && historyFilter.query.isNotEmpty() -> openHistory(historyFilter.copy(query = ""))
            page == Page.HISTORY && (historyFilter.category != null || historyFilter.subcategory != null) -> go(previousPage)
            page != Page.HOME -> go(Page.HOME)
            else -> super.onBackPressed()
        }
    }
}

@Suppress("DEPRECATION")
internal fun android.view.Window.themeBars() {
    val light=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    decorView.systemUiVisibility = if(darkTheme) decorView.systemUiVisibility and light.inv()
        else decorView.systemUiVisibility or light
}
