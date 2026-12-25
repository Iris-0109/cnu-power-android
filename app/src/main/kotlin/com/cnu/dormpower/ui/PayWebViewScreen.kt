package com.cnu.dormpower.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PayWebViewScreen(
  url: String,
  proxyAddress: String?,
  onClose: () -> Unit,
  onLaunchPaymentApp: (String) -> Unit,
) {
  val context = LocalContext.current
  var progress by remember { mutableIntStateOf(0) }
  var proxyReady by remember(proxyAddress) { mutableStateOf(proxyAddress.isNullOrBlank()) }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }

  // Apply app-scoped WebView proxy override when off-campus tunnel is active.
  // Bypass public WeChat/Alipay domains so payment SDK/H5 resources load directly.
  LaunchedEffect(proxyAddress) {
    if (!proxyAddress.isNullOrBlank() && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
      val config = ProxyConfig.Builder()
        .addProxyRule(proxyAddress)
        .addBypassRule("*.qq.com")
        .addBypassRule("*.tenpay.com")
        .addBypassRule("*.alipay.com")
        .addBypassRule("*.alipayobjects.com")
        .addBypassRule("*.wechat.com")
        .addBypassRule("localhost")
        .addBypassRule("127.0.0.1")
        .build()
      ProxyController.getInstance().setProxyOverride(
        config,
        { it.run() },
        { proxyReady = true },
      )
    } else {
      proxyReady = true
    }
  }

  DisposableEffect(proxyAddress) {
    onDispose {
      if (!proxyAddress.isNullOrBlank() && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
        runCatching {
          ProxyController.getInstance().clearProxyOverride({ it.run() }, {})
        }
      }
      runCatching { webViewRef?.destroy() }
    }
  }

  BackHandler {
    val wv = webViewRef
    if (wv != null && wv.canGoBack()) {
      wv.goBack()
    } else {
      onClose()
    }
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      Column {
        TopAppBar(
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
          ),
          title = {
            Column {
              Text(
                text = "校园支付",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
              )
              if (!proxyAddress.isNullOrBlank()) {
                Text(
                  text = "内置通道",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          },
          navigationIcon = {
            IconButton(onClick = onClose) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
              )
            }
          },
          actions = {
            IconButton(onClick = { webViewRef?.reload() }) {
              Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "刷新",
              )
            }
          },
        )
        if (progress in 1..99) {
          LinearProgressIndicator(
            progress = { progress / 100f },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      if (proxyReady) {
        AndroidView(
          modifier = Modifier.fillMaxSize(),
          factory = { ctx ->
            WebView(ctx).apply {
              layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              )
              settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(false)
              }
              CookieManager.getInstance().setAcceptCookie(true)
              CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

              webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                  progress = newProgress
                }
              }

              webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                  progress = 15
                }

                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                  progress = 100
                }

                override fun shouldOverrideUrlLoading(
                  view: WebView?,
                  request: WebResourceRequest?,
                ): Boolean {
                  val target = request?.url?.toString() ?: return false
                  val lower = target.lowercase()

                  // Hand off native payment deep links (WeChat Pay / Alipay / UnionPay)
                  if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                    val launched = runCatching {
                      val intent = if (lower.startsWith("intent://")) {
                        Intent.parseUri(target, Intent.URI_INTENT_SCHEME)
                      } else {
                        Intent(Intent.ACTION_VIEW, Uri.parse(target))
                      }
                      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                      context.startActivity(intent)
                      true
                    }.getOrDefault(false)
                    if (launched) {
                      onLaunchPaymentApp(target)
                    }
                    return true
                  }

                  // WeChat H5 Pay requires valid Referer header from merchant domain
                  if (lower.startsWith("https://wx.tenpay.com/") && view != null) {
                    val headers = mapOf("Referer" to "https://hdgygd.cnu.edu.cn/")
                    view.loadUrl(target, headers)
                    return true
                  }

                  return false
                }
              }

              webViewRef = this
              loadUrl(url)
            }
          },
        )
      }
    }
  }
}
