package com.youn.txtviewer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.youn.txtviewer.R
import com.youn.txtviewer.databinding.ActivityMainBinding
import com.youn.txtviewer.scroll.ScrollEngine
import com.youn.txtviewer.web.WebReaderFragment
import java.nio.charset.Charset

class MainActivity : AppCompatActivity() {

    private enum class ViewMode { PAGE, SCROLL, WEB }

    private lateinit var binding: ActivityMainBinding
    private var currentMode = ViewMode.PAGE
    private var isKo = true
    private var isNightTheme = false
    private var isAmberFilter = false
    private var fullText: String = ""
    private var pages: List<String> = listOf("")
    private var pageIndex: Int = 0
    private var webFragment: WebReaderFragment? = null

    private val prefs by lazy { getSharedPreferences("txtviewer_prefs", Context.MODE_PRIVATE) }

    private val scrollEngine = ScrollEngine(
        onStepScroll = { dy ->
            binding.scrollContainer.scrollBy(0, dy)
        }
    )

    private val openTxtLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        loadTxtFile(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding.etSpeed.setText(prefs.getFloat("speed", 260f).toInt().toString())
        binding.etStay.setText(prefs.getFloat("stay", 1.5f).toString())

        val savedText = prefs.getString("last_text", null)
        if (!savedText.isNullOrEmpty()) {
            setDocumentText(savedText, prefs.getInt("last_page", 0))
        }

        setupGestures()
        setupControls()
        setupComfortControls()
        switchMode(ViewMode.PAGE)
    }

    private fun setupGestures() {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (currentMode == ViewMode.PAGE) {
                    val w = binding.root.width
                    when {
                        e.x < w * 0.3f -> turnPage(-1)
                        e.x > w * 0.7f -> turnPage(1)
                        else -> toggleBars()
                    }
                } else {
                    toggleBars()
                }
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (currentMode == ViewMode.SCROLL) {
                    scrollEngine.applyFling(velocityY) { impulse ->
                        binding.scrollContainer.smoothScrollBy(0, impulse)
                    }
                }
                return false
            }
        })

        binding.scrollContainer.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                scrollEngine.onUserTouch()
            }
            detector.onTouchEvent(event)
            v.performClick()
            false
        }
        binding.tvPage.setOnClickListener {
            if (currentMode == ViewMode.PAGE) turnPage(1)
        }
    }

    private fun setupControls() {
        binding.btnOpen.setOnClickListener {
            openTxtLauncher.launch(arrayOf("text/plain", "*/*"))
        }
        binding.btnModePage.setOnClickListener { switchMode(ViewMode.PAGE) }
        binding.btnModeScroll.setOnClickListener { switchMode(ViewMode.SCROLL) }
        binding.btnModeWeb.setOnClickListener { switchMode(ViewMode.WEB) }

        binding.btnCopy.setOnClickListener {
            val textToCopy = if (currentMode == ViewMode.PAGE) {
                pages.getOrElse(pageIndex) { "" }
            } else {
                fullText
            }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("txtviewer", textToCopy))
            Toast.makeText(this, getString(R.string.copied), Toast.LENGTH_SHORT).show()
        }

        binding.btnLang.setOnClickListener {
            isKo = !isKo
            applyLanguageLabels()
        }

        binding.btnAuto.setOnClickListener {
            val speed = binding.etSpeed.text.toString().toFloatOrNull() ?: 260f
            val stay = binding.etStay.text.toString().toFloatOrNull() ?: 1.5f
            prefs.edit().putFloat("speed", speed).putFloat("stay", stay).apply()

            val nextState = !scrollEngine.isAutoEnabled
            scrollEngine.speedPxPerSec = speed
            scrollEngine.staySeconds = stay

            if (currentMode == ViewMode.WEB) {
                webFragment?.setAutoScroll(nextState, speed, stay)
            } else {
                if (nextState) scrollEngine.startAuto() else scrollEngine.stopAuto()
            }
            binding.btnAuto.isSelected = nextState
        }
    }

    private fun setupComfortControls() {
        applyResolutionPadding()
        binding.btnTheme.setOnClickListener {
            isNightTheme = !isNightTheme
            applyComfortTheme()
        }
        binding.btnAmber.setOnClickListener {
            isAmberFilter = !isAmberFilter
            binding.amberOverlay.visibility = if (isAmberFilter) View.VISIBLE else View.GONE
        }
    }

    private fun applyResolutionPadding() {
        val dm = resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val sidePadPx = if (widthDp >= 600f) {
            ((dm.widthPixels - 560f * dm.density) / 2f).toInt().coerceAtLeast((24 * dm.density).toInt())
        } else {
            (20 * dm.density).toInt()
        }
        binding.tvPage.setPadding(sidePadPx, (18 * dm.density).toInt(), sidePadPx, (18 * dm.density).toInt())
        binding.tvScroll.setPadding(sidePadPx, (18 * dm.density).toInt(), sidePadPx, (18 * dm.density).toInt())
        binding.tvPage.letterSpacing = 0.02f
        binding.tvScroll.letterSpacing = 0.02f
    }

    private fun applyComfortTheme() {
        val bgRes = if (isNightTheme) R.color.night_bg else R.color.paper_bg
        val fgRes = if (isNightTheme) R.color.night_fg else R.color.paper_fg
        val bg = getColor(bgRes)
        val fg = getColor(fgRes)
        binding.rootLayout.setBackgroundColor(bg)
        binding.tvPage.setBackgroundColor(bg)
        binding.scrollContainer.setBackgroundColor(bg)
        binding.tvPage.setTextColor(fg)
        binding.tvScroll.setTextColor(fg)
    }

    private fun switchMode(mode: ViewMode) {
        currentMode = mode
        scrollEngine.stopAuto()
        webFragment?.setAutoScroll(false, 260f, 1.5f)
        binding.btnAuto.isSelected = false

        when (mode) {
            ViewMode.PAGE -> {
                binding.webContainer.visibility = View.GONE
                binding.scrollContainer.visibility = View.GONE
                binding.tvPage.visibility = View.VISIBLE
                renderPage()
            }
            ViewMode.SCROLL -> {
                binding.webContainer.visibility = View.GONE
                binding.tvPage.visibility = View.GONE
                binding.scrollContainer.visibility = View.VISIBLE
                binding.tvScroll.text = fullText
            }
            ViewMode.WEB -> {
                binding.tvPage.visibility = View.GONE
                binding.scrollContainer.visibility = View.GONE
                binding.webContainer.visibility = View.VISIBLE
                if (webFragment == null) {
                    val frag = WebReaderFragment()
                    webFragment = frag
                    supportFragmentManager.beginTransaction()
                        .replace(R.id.webContainer, frag)
                        .commit()
                }
            }
        }
    }

    private fun loadTxtFile(uri: Uri) {
        contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
        val decoded = decodeBytes(bytes)
        prefs.edit().putString("last_text", decoded).putInt("last_page", 0).apply()
        setDocumentText(decoded, 0)
        switchMode(ViewMode.PAGE)
    }

    private fun decodeBytes(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        val replacementCount = utf8.count { it == '\uFFFD' }
        return if (replacementCount > 8) {
            runCatching { String(bytes, Charset.forName("EUC-KR")) }.getOrDefault(utf8)
        } else {
            utf8
        }
    }

    private fun setDocumentText(text: String, startPage: Int) {
        fullText = text
        val chunkSize = 1400
        pages = if (text.isEmpty()) {
            listOf("")
        } else {
            text.chunked(chunkSize)
        }
        pageIndex = startPage.coerceIn(0, pages.lastIndex)
        binding.tvScroll.text = fullText
        renderPage()
    }

    private fun turnPage(delta: Int) {
        pageIndex = (pageIndex + delta).coerceIn(0, pages.lastIndex)
        prefs.edit().putInt("last_page", pageIndex).apply()
        renderPage()
    }

    private fun renderPage() {
        val body = pages.getOrElse(pageIndex) { "" }
        binding.tvPage.text = "$body\n\n[${pageIndex + 1} / ${pages.size}]"
    }

    private fun toggleBars() {
        val next = if (binding.topBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        binding.topBar.visibility = next
        binding.bottomBar.visibility = next
    }

    private fun applyLanguageLabels() {
        if (isKo) {
            binding.btnOpen.text = "파일"
            binding.btnModePage.text = "페이지"
            binding.btnModeScroll.text = "스크롤"
            binding.btnModeWeb.text = "웹"
            binding.btnTheme.text = "야간"
            binding.btnAmber.text = "필터"
            binding.btnCopy.text = "복사"
            binding.btnAuto.text = "자동"
        } else {
            binding.btnOpen.text = "Open"
            binding.btnModePage.text = "Page"
            binding.btnModeScroll.text = "Scroll"
            binding.btnModeWeb.text = "Web"
            binding.btnTheme.text = "Night"
            binding.btnAmber.text = "Filter"
            binding.btnCopy.text = "Copy"
            binding.btnAuto.text = "Auto"
        }
    }

    override fun onBackPressed() {
        if (currentMode == ViewMode.WEB && webFragment?.canGoBackInWeb() == true) {
            webFragment?.goBackInWeb()
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        scrollEngine.stopAuto()
        super.onDestroy()
    }
}
