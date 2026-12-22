package com.youn.txtviewer

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.fragment.app.Fragment

class WebReaderFragment : Fragment(R.layout.fragment_web_reader) {

    private var webView: WebView? = null
    private var pendingUrl: String? = null
    var onUserInteract: (() -> Unit)? = null

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val wv = view.findViewById<WebView>(R.id.webView)
        webView = wv

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        wv.webChromeClient = WebChromeClient()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false
        }
        wv.setOnTouchListener { _, _ ->
            onUserInteract?.invoke()
            false
        }

        pendingUrl?.let {
            loadUrl(it)
            pendingUrl = null
        }
    }

    fun loadUrl(rawUrl: String) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val wv = webView
        if (wv != null) {
            wv.loadUrl(normalized)
        } else {
            pendingUrl = normalized
        }
    }

    fun canGoBack(): Boolean = webView?.canGoBack() == true
    fun goBack() {
        webView?.goBack()
    }

    override fun onDestroyView() {
        webView?.destroy()
        webView = null
        super.onDestroyView()
    }
}
