package com.youn.txtviewer.web

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.fragment.app.Fragment
import com.youn.txtviewer.databinding.FragmentWebReaderBinding
import com.youn.txtviewer.scroll.ScrollEngine

class WebReaderFragment : Fragment() {

    private var _binding: FragmentWebReaderBinding? = null
    private val binding get() = _binding!!

    private var pendingUrl: String = "https://example.com"
    private lateinit var scrollEngine: ScrollEngine

    var onSaveBookmark: ((title: String, url: String) -> Unit)? = null
    var onOpenBookmarks: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentWebReaderBinding.inflate(inflater, container, false)
        return binding.root
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        scrollEngine = ScrollEngine(
            onStepScroll = { dy ->
                binding.webView.scrollBy(0, dy)
            }
        )

        val detector = GestureDetector(requireContext(), object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                scrollEngine.applyFling(velocityY) { impulse ->
                    binding.webView.scrollBy(0, impulse)
                }
                return false
            }
        })

        binding.webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        binding.webView.webChromeClient = WebChromeClient()
        binding.webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val host = request?.url?.host.orEmpty()
                if (host.contains("doubleclick") || host.contains("googlesyndication")) return true
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank()) {
                    pendingUrl = url
                    binding.etUrl.setText(url)
                }
            }
        }

        binding.webView.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                scrollEngine.onUserTouch()
            }
            detector.onTouchEvent(event)
            v.performClick()
            false
        }

        binding.btnGo.setOnClickListener {
            loadUrl(binding.etUrl.text.toString())
        }

        binding.btnSaveMark.setOnClickListener {
            val currentUrl = binding.webView.url?.takeIf { it.isNotBlank() }
                ?: binding.etUrl.text.toString().trim()
            if (currentUrl.isNotEmpty()) {
                val title = binding.webView.title?.takeIf { it.isNotBlank() } ?: currentUrl
                onSaveBookmark?.invoke(title, currentUrl)
            }
        }

        binding.btnListMark.setOnClickListener {
            onOpenBookmarks?.invoke()
        }

        loadUrl(pendingUrl)
    }

    fun loadUrl(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        pendingUrl = normalized
        if (_binding != null) {
            binding.etUrl.setText(normalized)
            binding.webView.loadUrl(normalized)
        }
    }

    fun setAutoScroll(enabled: Boolean, speedPxPerSec: Float, staySeconds: Float) {
        if (!::scrollEngine.isInitialized) return
        scrollEngine.speedPxPerSec = speedPxPerSec
        scrollEngine.staySeconds = staySeconds
        if (enabled) scrollEngine.startAuto() else scrollEngine.stopAuto()
    }

    fun canGoBackInWeb(): Boolean = _binding?.webView?.canGoBack() == true
    fun goBackInWeb() { _binding?.webView?.goBack() }

    override fun onPause() {
        super.onPause()
        if (::scrollEngine.isInitialized) scrollEngine.stopAuto()
    }

    override fun onDestroyView() {
        if (::scrollEngine.isInitialized) scrollEngine.stopAuto()
        _binding = null
        super.onDestroyView()
    }
}
