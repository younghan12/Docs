package com.youn.txtviewer

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfopackage com.youn.txtviewer

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS_NAME = "txt_viewer_prefs"
        const val KEY_LAST_URI = "last_uri"
        const val BAR_HIDE_DELAY_MS = 3500L
        const val SCREEN_SAVER_DELAY_MS = 5 * 60 * 1000L
        const val CHARS_PER_PAGE = 1400
    }

    private lateinit var rvPages: RecyclerView
    private lateinit var topBar: HorizontalScrollView
    private lateinit var bottomBar: LinearLayout
    private lateinit var tvPageIndicator: TextView
    private lateinit var etJumpPage: EditText
    private lateinit var etStaySec: EditText
    private lateinit var btnTts: Button
    private lateinit var btnAutoScroll: Button
    private lateinit var btnTheme: Button
    private lateinit var screenSaverOverlay: FrameLayout
    private lateinit var tvSaverStatus: TextView

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, MODE_PRIVATE) }
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())

    private val pages = mutableListOf<String>()
    private val bookmarks = mutableListOf<Int>()
    private lateinit var pageAdapter: PageAdapter

    private var currentUri: Uri? = null
    private var currentPageIndex = 0
    private var isNightTheme = true
    private var isAutoScrolling = false
    private var isScreenSaverActive = false
    private var barsVisible = true

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isSpeaking = false

    private val hideBarsRunnable = Runnable { setBarsVisible(false) }
    private val screenSaverRunnable = Runnable { enterScreenSaver() }

    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (!isAutoScrolling) return
            val speedLevel = etStaySec.text.toString().toIntOrNull()?.coerceIn(1, 10) ?: 3
            val dyPx = 12 + speedLevel * 8
            rvPages.scrollBy(0, dyPx)
            uiHandler.postDelayed(this, 30L)
        }
    }

    private val openFileLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri ?: return@registerForActivityResult
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
            prefs.edit().putString(KEY_LAST_URI, uri.toString()).apply()
            loadTxtFromUri(uri, restoreSaved = true)
        }

    private val tapGestureDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isScreenSaverActive) {
                    exitScreenSaver()
                    return true
                }
                val width = rvPages.width.coerceAtLeast(1)
                val ratio = e.x / width
                when {
                    ratio < 0.30f -> {
                        jumpToPage(currentPageIndex - 1, save = true)
                        recordUserActivity(showBars = false)
                    }
                    ratio > 0.70f -> {
                        jumpToPage(currentPageIndex + 1, save = true)
                        recordUserActivity(showBars = false)
                    }
                    else -> {
                        val nextVisible = !barsVisible
                        setBarsVisible(nextVisible)
                        recordUserActivity(showBars = nextVisible)
                    }
                }
                return true
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupRecyclerView()
        setupActions()
        initTts()
        applyTheme()

        val lastUriStr = prefs.getString(KEY_LAST_URI, null)
        if (lastUriStr != null) {
            loadTxtFromUri(Uri.parse(lastUriStr), restoreSaved = true)
        } else {
            updatePageIndicator()
        }

        setBarsVisible(true)
        recordUserActivity(showBars = true)
    }

    private fun bindViews() {
        rvPages = findViewById(R.id.rvPages)
        topBar = findViewById(R.id.topBar)
        bottomBar = findViewById(R.id.bottomBar)
        tvPageIndicator = findViewById(R.id.tvPageIndicator)
        etJumpPage = findViewById(R.id.etJumpPage)
        etStaySec = findViewById(R.id.etStaySec)
        btnTts = findViewById(R.id.btnTts)
        btnAutoScroll = findViewById(R.id.btnAutoScroll)
        btnTheme = findViewById(R.id.btnTheme)
        screenSaverOverlay = findViewById(R.id.screenSaverOverlay)
        tvSaverStatus = findViewById(R.id.tvSaverStatus)
    }

    private fun setupRecyclerView() {
        pageAdapter = PageAdapter(
            items = pages,
            isNight = { isNightTheme }
        )
        rvPages.layoutManager = LinearLayoutManager(this)
        rvPages.adapter = pageAdapter

        rvPages.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                tapGestureDetector.onTouchEvent(e)
                return false
            }
        })

        rvPages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    setBarsVisible(false)
                    recordUserActivity(showBars = false)
                }
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                val pos = lm.findFirstVisibleItemPosition()
                if (pos >= 0 && pos != currentPageIndex) {
                    currentPageIndex = pos
                    saveCurrentPage()
                    updatePageIndicator()
                    recordUserActivity(showBars = false)
                }
            }
        })
    }

    private fun setupActions() {
        findViewById<Button>(R.id.btnOpenFile).setOnClickListener {
            recordUserActivity()
            openFileLauncher.launch(arrayOf("text/plain", "text/*"))
        }

        findViewById<Button>(R.id.btnBookmarks).setOnClickListener {
            recordUserActivity()
            showBookmarkDialog()
        }

        btnTheme.setOnClickListener {
            recordUserActivity(showBars = true)
            isNightTheme = !isNightTheme
            btnTheme.text = if (isNightTheme) "야간 / Night" else "주간 / Day"
            applyTheme()
        }

        btnTts.setOnClickListener {
            recordUserActivity(showBars = true)
            toggleTtsCurrentPage()
        }

        btnAutoScroll.setOnClickListener {
            recordUserActivity(showBars = true)
            if (isAutoScrolling) stopAutoScroll() else startAutoScroll()
        }

        etJumpPage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                val target = (etJumpPage.text.toString().toIntOrNull() ?: 1) - 1
                jumpToPage(target, save = true)
                recordUserActivity(showBars = true)
                true
            } else {
                false
            }
        }

        screenSaverOverlay.setOnClickListener {
            exitScreenSaver()
        }
    }

    private fun detectCharset(uri: Uri): Charset {
        val sample = ByteArray(16384)
        var readTotal = 0
        contentResolver.openInputStream(uri)?.use { raw ->
            val bis = BufferedInputStream(raw)
            while (readTotal < sample.size) {
                val n = bis.read(sample, readTotal, sample.size - readTotal)
                if (n <= 0) break
                readTotal += n
            }
        } ?: return Charsets.UTF_8

        if (readTotal >= 3 &&
            sample[0] == 0xEF.toByte() &&
            sample[1] == 0xBB.toByte() &&
            sample[2] == 0xBF.toByte()
        ) {
            return Charsets.UTF_8
        }

        return try {
            val decoder = Charsets.UTF_8.newDecoder()
            decoder.decode(ByteBuffer.wrap(sample, 0, readTotal))
            Charsets.UTF_8
        } catch (_: CharacterCodingException) {
            Charset.forName("CP949")
        }
    }

    private fun loadTxtFromUri(uri: Uri, restoreSaved: Boolean) {
        currentUri = uri
        ioExecutor.execute {
            val loadedPages = mutableListOf<String>()
            try {
                val charset = detectCharset(uri)
                contentResolver.openInputStream(uri)?.use { input ->
                    BufferedReader(InputStreamReader(input, charset)).use { reader ->
                        val sb = StringBuilder(CHARS_PER_PAGE + 256)
                        val buf = CharArray(4096)
                        var read: Int
                        while (reader.read(buf).also { read = it } != -1) {
                            sb.append(buf, 0, read)
                            while (sb.length >= CHARS_PER_PAGE) {
                                loadedPages.add(sb.substring(0, CHARS_PER_PAGE))
                                sb.delete(0, CHARS_PER_PAGE)
                            }
                        }
                        if (sb.isNotEmpty()) {
                            loadedPages.add(sb.toString())
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "파일 열기 실패: ${e.message}", Toast.LENGTH_SHORT).show()
                }
                return@execute
            }

            val savedPage = if (restoreSaved) {
                prefs.getInt("page_${uri}", 0)
            } else {
                0
            }

            runOnUiThread {
                pages.clear()
                pages.addAll(loadedPages)
                pageAdapter.notifyDataSetChanged()
                val safeIndex = if (pages.isEmpty()) 0 else savedPage.coerceIn(0, pages.size - 1)
                jumpToPage(safeIndex, save = false)
            }
        }
    }

    private fun jumpToPage(index: Int, save: Boolean) {
        if (pages.isEmpty()) {
            currentPageIndex = 0
            updatePageIndicator()
            return
        }
        val safe = index.coerceIn(0, pages.size - 1)
        currentPageIndex = safe
        rvPages.scrollToPosition(safe)
        updatePageIndicator()
        if (save) saveCurrentPage()
    }

    private fun saveCurrentPage() {
        val uriStr = currentUri?.toString() ?: return
        prefs.edit()
            .putString(KEY_LAST_URI, uriStr)
            .putInt("page_$uriStr", currentPageIndex)
            .apply()
    }

    private fun updatePageIndicator() {
        val total = pages.size
        val current = if (total == 0) 0 else currentPageIndex + 1
        tvPageIndicator.text = "$current / $total"
    }

    private fun showBookmarkDialog() {
        val labels = mutableListOf("현재 페이지 책갈피 추가 (${currentPageIndex + 1}p)")
        bookmarks.forEach { p -> labels.add("이동: ${p + 1}p") }
        AlertDialog.Builder(this)
            .setTitle("책갈피 / Marks")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) {
                    if (!bookmarks.contains(currentPageIndex)) {
                        bookmarks.add(currentPageIndex)
                        bookmarks.sort()
                    }
                    Toast.makeText(this, "${currentPageIndex + 1}페이지 저장", Toast.LENGTH_SHORT).show()
                } else {
                    jumpToPage(bookmarks[which - 1], save = true)
                }
            }
            .show()
    }

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.KOREAN)
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    private fun toggleTtsCurrentPage() {
        if (!ttsReady) {
            Toast.makeText(this, "TTS 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show()
            return
        }
        if (isSpeaking) {
            stopTts()
            return
        }
        val text = pages.getOrNull(currentPageIndex)?.take(3800).orEmpty()
        if (text.isBlank()) {
            Toast.makeText(this, "읽을 텍스트가 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        isSpeaking = true
        btnTts.text = "TTS 정지"
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "page_$currentPageIndex")
    }

    private fun stopTts() {
        tts?.stop()
        isSpeaking = false
        btnTts.text = "TTS 재생"
    }

    private fun startAutoScroll() {
        if (pages.isEmpty()) return
        isAutoScrolling = true
        btnAutoScroll.text = "정지 / Stop"
        uiHandler.removeCallbacks(autoScrollRunnable)
        uiHandler.post(autoScrollRunnable)
    }

    private fun stopAutoScroll() {
        isAutoScrolling = false
        btnAutoScroll.text = "자동 / Auto"
        uiHandler.removeCallbacks(autoScrollRunnable)
    }

    private fun applyTheme() {
        val bg = if (isNightTheme) Color.parseColor("#121216") else Color.parseColor("#F5F3EE")
        findViewById<FrameLayout>(R.id.rootLayout).setBackgroundColor(bg)
        pageAdapter.notifyDataSetChanged()
    }

    private fun setBarsVisible(visible: Boolean) {
        barsVisible = visible
        uiHandler.removeCallbacks(hideBarsRunnable)

        topBar.animate().cancel()
        bottomBar.animate().cancel()

        if (visible) {
            topBar.visibility = View.VISIBLE
            bottomBar.visibility = View.VISIBLE
            topBar.alpha = 1f
            bottomBar.alpha = 1f
            if (!isSpeaking) {
                uiHandler.postDelayed(hideBarsRunnable, BAR_HIDE_DELAY_MS)
            }
        } else {
            topBar.animate().alpha(0f).setDuration(150).withEndAction {
                if (!barsVisible) topBar.visibility = View.GONE
            }.start()
            bottomBar.animate().alpha(0f).setDuration(150).withEndAction {
                if (!barsVisible) bottomBar.visibility = View.GONE
            }.start()
        }
    }

    private fun recordUserActivity(showBars: Boolean = false) {
        if (isScreenSaverActive) {
            exitScreenSaver()
            return
        }
        if (showBars) {
            setBarsVisible(true)
        }
        uiHandler.removeCallbacks(screenSaverRunnable)
        uiHandler.postDelayed(screenSaverRunnable, SCREEN_SAVER_DELAY_MS)
    }

    private fun enterScreenSaver() {
        isScreenSaverActive = true
        uiHandler.removeCallbacks(hideBarsRunnable)
        barsVisible = false
        topBar.animate().cancel()
        bottomBar.animate().cancel()
        topBar.visibility = View.GONE
        bottomBar.visibility = View.GONE

        val pageText = if (pages.isEmpty()) "대기 중" else "${currentPageIndex + 1} / ${pages.size}"
        tvSaverStatus.text = if (isSpeaking) "TTS 재생 중 · $pageText" else "화면보호기 · $pageText"

        screenSaverOverlay.animate().cancel()
        screenSaverOverlay.alpha = 0f
        screenSaverOverlay.visibility = View.VISIBLE
        screenSaverOverlay.animate().alpha(1f).setDuration(250).start()

        window.attributes = window.attributes.apply {
            screenBrightness = 0.02f
        }
    }

    private fun exitScreenSaver() {
        isScreenSaverActive = false
        screenSaverOverlay.animate().cancel()
        screenSaverOverlay.animate().alpha(0f).setDuration(180).withEndAction {
            if (!isScreenSaverActive) screenSaverOverlay.visibility = View.GONE
        }.start()

        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        setBarsVisible(true)
        uiHandler.removeCallbacks(screenSaverRunnable)
        uiHandler.postDelayed(screenSaverRunnable, SCREEN_SAVER_DELAY_MS)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            recordUserActivity(showBars = false)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        recordUserActivity(showBars = false)
    }

    override fun onPause() {
        super.onPause()
        saveCurrentPage()
        uiHandler.removeCallbacks(hideBarsRunnable)
        uiHandler.removeCallbacks(screenSaverRunnable)
    }

    override fun onDestroy() {
        stopAutoScroll()
        tts?.stop()
        tts?.shutdown()
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private class PageAdapter(
        private val items: List<String>,
        private val isNight: () -> Boolean
    ) : RecyclerView.Adapter<PageAdapter.PageHolder>() {

        class PageHolder(val tv: TextView) : RecyclerView.ViewHolder(tv)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val tv = TextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding(44, 24, 44, 48)
                textSize = 18f
                setLineSpacing(12f, 1.25f)
            }
            return PageHolder(tv)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val night = isNight()
            holder.tv.setTextColor(
                if (night) Color.parseColor("#E6E6EB") else Color.parseColor("#1D1D22")
            )
            holder.tv.text = items[position]
        }

        override fun getItemCount(): Int = items.size
    }
}
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS_NAME = "txt_viewer_prefs"
        const val KEY_LAST_URI = "last_uri"
        const val BAR_HIDE_DELAY_MS = 3500L
        const val SCREEN_SAVER_DELAY_MS = 5 * 60 * 1000L
        const val CHARS_PER_PAGE = 1400
    }

    private lateinit var rvPages: RecyclerView
    private lateinit var topBar: HorizontalScrollView
    private lateinit var bottomBar: LinearLayout
    private lateinit var tvPageIndicator: TextView
    private lateinit var etJumpPage: EditText
    private lateinit var etStaySec: EditText
    private lateinit var btnTts: Button
    private lateinit var btnAutoScroll: Button
    private lateinit var btnTheme: Button
    private lateinit var screenSaverOverlay: FrameLayout
    private lateinit var tvSaverStatus: TextView

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, MODE_PRIVATE) }
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())

    private val pages = mutableListOf<String>()
    private val bookmarks = mutableListOf<Int>()
    private lateinit var pageAdapter: PageAdapter

    private var currentUri: Uri? = null
    private var currentPageIndex = 0
    private var isNightTheme = true
    private var isAutoScrolling = false
    private var isScreenSaverActive = false

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isSpeaking = false

    private val hideBarsRunnable = Runnable { setBarsVisible(false) }
    private val screenSaverRunnable = Runnable { enterScreenSaver() }

    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (!isAutoScrolling) return
            val speedLevel = etStaySec.text.toString().toIntOrNull()?.coerceIn(1, 10) ?: 3
            val dyPx = 12 + speedLevel * 8
            rvPages.scrollBy(0, dyPx)
            uiHandler.postDelayed(this, 30L)
        }
    }

    private val openFileLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri ?: return@registerForActivityResult
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
            prefs.edit().putString(KEY_LAST_URI, uri.toString()).apply()
            loadTxtFromUri(uri, restoreSaved = true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupRecyclerView()
        setupActions()
        initTts()
        applyTheme()

        val lastUriStr = prefs.getString(KEY_LAST_URI, null)
        if (lastUriStr != null) {
            loadTxtFromUri(Uri.parse(lastUriStr), restoreSaved = true)
        } else {
            updatePageIndicator()
        }

        recordUserActivity(showBars = true)
    }

    private fun bindViews() {
        rvPages = findViewById(R.id.rvPages)
        topBar = findViewById(R.id.topBar)
        bottomBar = findViewById(R.id.bottomBar)
        tvPageIndicator = findViewById(R.id.tvPageIndicator)
        etJumpPage = findViewById(R.id.etJumpPage)
        etStaySec = findViewById(R.id.etStaySec)
        btnTts = findViewById(R.id.btnTts)
        btnAutoScroll = findViewById(R.id.btnAutoScroll)
        btnTheme = findViewById(R.id.btnTheme)
        screenSaverOverlay = findViewById(R.id.screenSaverOverlay)
        tvSaverStatus = findViewById(R.id.tvSaverStatus)
    }

    private fun setupRecyclerView() {
        pageAdapter = PageAdapter(
            items = pages,
            onTapRatio = { ratio ->
                if (isScreenSaverActive) {
                    exitScreenSaver()
                    return@PageAdapter
                }
                when {
                    ratio < 0.30f -> {
                        jumpToPage(currentPageIndex - 1, save = true)
                        recordUserActivity(showBars = false)
                    }
                    ratio > 0.70f -> {
                        jumpToPage(currentPageIndex + 1, save = true)
                        recordUserActivity(showBars = false)
                    }
                    else -> {
                        val nextVisible = topBar.visibility != View.VISIBLE
                        setBarsVisible(nextVisible)
                        recordUserActivity(showBars = nextVisible)
                    }
                }
            },
            isNight = { isNightTheme }
        )
        rvPages.layoutManager = LinearLayoutManager(this)
        rvPages.adapter = pageAdapter

        rvPages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    setBarsVisible(false)
                    recordUserActivity(showBars = false)
                }
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                val pos = lm.findFirstVisibleItemPosition()
                if (pos >= 0 && pos != currentPageIndex) {
                    currentPageIndex = pos
                    saveCurrentPage()
                    updatePageIndicator()
                    recordUserActivity(showBars = false)
                }
            }
        })
    }

    private fun setupActions() {
        findViewById<Button>(R.id.btnOpenFile).setOnClickListener {
            recordUserActivity()
            openFileLauncher.launch(arrayOf("text/plain", "text/*"))
        }

        findViewById<Button>(R.id.btnBookmarks).setOnClickListener {
            recordUserActivity()
            showBookmarkDialog()
        }

        btnTheme.setOnClickListener {
            recordUserActivity(showBars = true)
            isNightTheme = !isNightTheme
            btnTheme.text = if (isNightTheme) "야간 / Night" else "주간 / Day"
            applyTheme()
        }

        btnTts.setOnClickListener {
            recordUserActivity(showBars = true)
            toggleTtsCurrentPage()
        }

        btnAutoScroll.setOnClickListener {
            recordUserActivity(showBars = true)
            if (isAutoScrolling) stopAutoScroll() else startAutoScroll()
        }

        etJumpPage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                val target = (etJumpPage.text.toString().toIntOrNull() ?: 1) - 1
                jumpToPage(target, save = true)
                recordUserActivity(showBars = true)
                true
            } else {
                false
            }
        }

        screenSaverOverlay.setOnClickListener {
            exitScreenSaver()
        }
    }

    private fun detectCharset(uri: Uri): Charset {
        val sample = ByteArray(16384)
        var readTotal = 0
        contentResolver.openInputStream(uri)?.use { raw ->
            val bis = BufferedInputStream(raw)
            while (readTotal < sample.size) {
                val n = bis.read(sample, readTotal, sample.size - readTotal)
                if (n <= 0) break
                readTotal += n
            }
        } ?: return Charsets.UTF_8

        if (readTotal >= 3 &&
            sample[0] == 0xEF.toByte() &&
            sample[1] == 0xBB.toByte() &&
            sample[2] == 0xBF.toByte()
        ) {
            return Charsets.UTF_8
        }

        return try {
            val decoder = Charsets.UTF_8.newDecoder()
            decoder.decode(ByteBuffer.wrap(sample, 0, readTotal))
            Charsets.UTF_8
        } catch (_: CharacterCodingException) {
            Charset.forName("CP949")
        }
    }

    private fun loadTxtFromUri(uri: Uri, restoreSaved: Boolean) {
        currentUri = uri
        ioExecutor.execute {
            val loadedPages = mutableListOf<String>()
            try {
                val charset = detectCharset(uri)
                contentResolver.openInputStream(uri)?.use { input ->
                    BufferedReader(InputStreamReader(input, charset)).use { reader ->
                        val sb = StringBuilder(CHARS_PER_PAGE + 256)
                        val buf = CharArray(4096)
                        var read: Int
                        while (reader.read(buf).also { read = it } != -1) {
                            sb.append(buf, 0, read)
                            while (sb.length >= CHARS_PER_PAGE) {
                                loadedPages.add(sb.substring(0, CHARS_PER_PAGE))
                                sb.delete(0, CHARS_PER_PAGE)
                            }
                        }
                        if (sb.isNotEmpty()) {
                            loadedPages.add(sb.toString())
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "파일 열기 실패: ${e.message}", Toast.LENGTH_SHORT).show()
                }
                return@execute
            }

            val savedPage = if (restoreSaved) {
                prefs.getInt("page_${uri}", 0)
            } else {
                0
            }

            runOnUiThread {
                pages.clear()
                pages.addAll(loadedPages)
                pageAdapter.notifyDataSetChanged()
                val safeIndex = if (pages.isEmpty()) 0 else savedPage.coerceIn(0, pages.size - 1)
                jumpToPage(safeIndex, save = false)
            }
        }
    }

    private fun jumpToPage(index: Int, save: Boolean) {
        if (pages.isEmpty()) {
            currentPageIndex = 0
            updatePageIndicator()
            return
        }
        val safe = index.coerceIn(0, pages.size - 1)
        currentPageIndex = safe
        rvPages.scrollToPosition(safe)
        updatePageIndicator()
        if (save) saveCurrentPage()
    }

    private fun saveCurrentPage() {
        val uriStr = currentUri?.toString() ?: return
        prefs.edit()
            .putString(KEY_LAST_URI, uriStr)
            .putInt("page_$uriStr", currentPageIndex)
            .apply()
    }

    private fun updatePageIndicator() {
        val total = pages.size
        val current = if (total == 0) 0 else currentPageIndex + 1
        tvPageIndicator.text = "$current / $total"
    }

    private fun showBookmarkDialog() {
        val labels = mutableListOf("현재 페이지 책갈피 추가 (${currentPageIndex + 1}p)")
        bookmarks.forEach { p -> labels.add("이동: ${p + 1}p") }
        AlertDialog.Builder(this)
            .setTitle("책갈피 / Marks")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) {
                    if (!bookmarks.contains(currentPageIndex)) {
                        bookmarks.add(currentPageIndex)
                        bookmarks.sort()
                    }
                    Toast.makeText(this, "${currentPageIndex + 1}페이지 저장", Toast.LENGTH_SHORT).show()
                } else {
                    jumpToPage(bookmarks[which - 1], save = true)
                }
            }
            .show()
    }

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.KOREAN)
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    private fun toggleTtsCurrentPage() {
        if (!ttsReady) {
            Toast.makeText(this, "TTS 엔진 준비 중입니다.", Toast.LENGTH_SHORT).show()
            return
        }
        if (isSpeaking) {
            stopTts()
            return
        }
        val text = pages.getOrNull(currentPageIndex)?.take(3800).orEmpty()
        if (text.isBlank()) {
            Toast.makeText(this, "읽을 텍스트가 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        isSpeaking = true
        btnTts.text = "TTS 정지"
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "page_$currentPageIndex")
    }

    private fun stopTts() {
        tts?.stop()
        isSpeaking = false
        btnTts.text = "TTS 재생"
    }

    private fun startAutoScroll() {
        if (pages.isEmpty()) return
        isAutoScrolling = true
        btnAutoScroll.text = "정지 / Stop"
        uiHandler.removeCallbacks(autoScrollRunnable)
        uiHandler.post(autoScrollRunnable)
    }

    private fun stopAutoScroll() {
        isAutoScrolling = false
        btnAutoScroll.text = "자동 / Auto"
        uiHandler.removeCallbacks(autoScrollRunnable)
    }

    private fun applyTheme() {
        val bg = if (isNightTheme) Color.parseColor("#121216") else Color.parseColor("#F5F3EE")
        findViewById<FrameLayout>(R.id.rootLayout).setBackgroundColor(bg)
        pageAdapter.notifyDataSetChanged()
    }

    private fun setBarsVisible(visible: Boolean) {
        uiHandler.removeCallbacks(hideBarsRunnable)
        if (visible) {
            topBar.visibility = View.VISIBLE
            bottomBar.visibility = View.VISIBLE
            topBar.animate().alpha(1f).setDuration(180).start()
            bottomBar.animate().alpha(1f).setDuration(180).start()
            if (!isSpeaking) {
                uiHandler.postDelayed(hideBarsRunnable, BAR_HIDE_DELAY_MS)
            }
        } else {
            topBar.animate().alpha(0f).setDuration(180).withEndAction {
                topBar.visibility = View.GONE
            }.start()
            bottomBar.animate().alpha(0f).setDuration(180).withEndAction {
                bottomBar.visibility = View.GONE
            }.start()
        }
    }

    private fun recordUserActivity(showBars: Boolean = false) {
        if (isScreenSaverActive) {
            exitScreenSaver()
            return
        }
        if (showBars) {
            setBarsVisible(true)
        }
        uiHandler.removeCallbacks(screenSaverRunnable)
        uiHandler.postDelayed(screenSaverRunnable, SCREEN_SAVER_DELAY_MS)
    }

    private fun enterScreenSaver() {
        isScreenSaverActive = true
        uiHandler.removeCallbacks(hideBarsRunnable)
        topBar.visibility = View.GONE
        bottomBar.visibility = View.GONE

        val pageText = if (pages.isEmpty()) "대기 중" else "${currentPageIndex + 1} / ${pages.size}"
        tvSaverStatus.text = if (isSpeaking) "TTS 재생 중 · $pageText" else "화면보호기 · $pageText"

        screenSaverOverlay.alpha = 0f
        screenSaverOverlay.visibility = View.VISIBLE
        screenSaverOverlay.animate().alpha(1f).setDuration(250).start()

        window.attributes = window.attributes.apply {
            screenBrightness = 0.02f
        }
    }

    private fun exitScreenSaver() {
        isScreenSaverActive = false
        screenSaverOverlay.animate().alpha(0f).setDuration(180).withEndAction {
            screenSaverOverlay.visibility = View.GONE
        }.start()

        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        setBarsVisible(true)
        uiHandler.removeCallbacks(screenSaverRunnable)
        uiHandler.postDelayed(screenSaverRunnable, SCREEN_SAVER_DELAY_MS)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            recordUserActivity(showBars = false)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        recordUserActivity(showBars = false)
    }

    override fun onPause() {
        super.onPause()
        saveCurrentPage()
        uiHandler.removeCallbacks(hideBarsRunnable)
        uiHandler.removeCallbacks(screenSaverRunnable)
    }

    override fun onDestroy() {
        stopAutoScroll()
        tts?.stop()
        tts?.shutdown()
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private class PageAdapter(
        private val items: List<String>,
        private val onTapRatio: (Float) -> Unit,
        private val isNight: () -> Boolean
    ) : RecyclerView.Adapter<PageAdapter.PageHolder>() {

        class PageHolder(val tv: TextView) : RecyclerView.ViewHolder(tv)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val tv = TextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding(44, 24, 44, 48)
                textSize = 18f
                setLineSpacing(12f, 1.25f)
            }
            return PageHolder(tv)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val night = isNight()
            holder.tv.setTextColor(
                if (night) Color.parseColor("#E6E6EB") else Color.parseColor("#1D1D22")
            )
            holder.tv.text = items[position]
            holder.tv.setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP) {
                    val ratio = if (v.width > 0) event.x / v.width else 0.5f
                    onTapRatio(ratio)
                }
                false
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
