package com.nutomic.syncthingandroid.webgui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Proxy
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Parcelable
import android.util.ArrayMap
import android.util.Base64
import android.util.Log
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nutomic.syncthingandroid.R
import com.nutomic.syncthingandroid.activities.SyncthingActivity
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.service.SyncthingService
import com.nutomic.syncthingandroid.service.SyncthingServiceBinder
import com.nutomic.syncthingandroid.theme.ApplicationTheme
import com.nutomic.syncthingandroid.util.ConfigXml
import com.nutomic.syncthingandroid.util.Util
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.net.URL
import java.security.GeneralSecurityException
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import androidx.core.net.toUri

/**
 * Holds a WebView that shows the web ui of the local syncthing instance.
 */
class WebGuiActivity : SyncthingActivity(), SyncthingService.OnServiceStateChangeListener {

    private lateinit var config: ConfigXml

    /**
     * Web GUI URL pinned to the loopback interface. The WebView connects to 127.0.0.1 regardless
     * of the configured GUI listen address, which may be 0.0.0.0 when remote access is enabled.
     * The server certificate is authenticated separately by an exact leaf-certificate pin.
     */
    private lateinit var webGuiUrl: URL
    private var pinnedCertificate: X509Certificate? = null
    private var registeredService: SyncthingService? = null
    private var webView: WebView? = null
    private var webGuiLoadStarted = false
    private var serviceActive = false
    private var webGuiLoading by mutableStateOf(true)
    private var webGuiLoadError by mutableStateOf<String?>(null)

    private val webViewClient = object : WebViewClient() {
        override fun onReceivedSslError(
            view: WebView,
            handler: SslErrorHandler,
            error: SslError,
        ) {
            handleSslError(handler, error)
        }

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ): Boolean = shouldOpenOutsideWebView(request.url)

        // The WebResourceRequest overload above is only dispatched on API >= 24; minSdk is 23,
        // so the deprecated String overload is required to intercept links on API 23 devices.
        @Deprecated("Deprecated in Java")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
            shouldOpenOutsideWebView(url.toUri())

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) {
            if (!request.isForMainFrame || !webGuiLoading) {
                return
            }
            Log.w(TAG, "Web GUI load failed: ${error.errorCode} ${error.description}")
            webGuiLoadError = "${error.description} (${error.errorCode})"
        }

        override fun onPageFinished(view: WebView, url: String) {
            webGuiLoading = false
        }
    }

    private val backPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val currentWebView = webView
            if (currentWebView != null && currentWebView.canGoBack()) {
                currentWebView.goBack()
            } else {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        config = loadConfiguration()
        webGuiUrl = toLoopback(config.webGuiUrl)
        if (!loadPinnedCertificate()) {
            return
        }

        setContent {
            ApplicationTheme {
                WebGuiScreen(
                    loading = webGuiLoading,
                    error = webGuiLoadError,
                    onNavigateBack = { finish() },
                    webViewFactory = { context ->
                        createWebView(context).also {
                            webView = it
                            // The WebView is created lazily during composition, which may run
                            // after the service already reported ACTIVE. Attempt the load here so
                            // we don't miss that initial state and stay stuck on the spinner.
                            loadWebGuiIfNeeded()
                        }
                    },
                )
            }
        }

        startSyncthingService()
        onBackPressedDispatcher.addCallback(this, backPressedCallback)
    }

    override fun onServiceConnected(componentName: ComponentName, binder: IBinder) {
        super.onServiceConnected(componentName, binder)
        registerServiceListener((binder as SyncthingServiceBinder).service)
    }

    override fun onServiceDisconnected(componentName: ComponentName) {
        unregisterServiceListener()
        super.onServiceDisconnected(componentName)
    }

    override fun onServiceStateChange(newState: SyncthingService.State) {
        Log.v(TAG, "onServiceStateChange($newState)")
        serviceActive = newState == SyncthingService.State.ACTIVE
        loadWebGuiIfNeeded()
    }

    override fun onPause() {
        webView?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
    }

    override fun onDestroy() {
        unregisterServiceListener()
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // The GUI is served over the network from the local Syncthing instance; it never needs
        // to read local files, so deny file/content access to limit exfiltration if compromised.
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        webViewClient = this@WebGuiActivity.webViewClient
        clearCache(true)
    }

    private fun loadConfiguration(): ConfigXml = ConfigXml(this).apply {
        try {
            loadConfig()
        } catch (e: ConfigXml.OpenConfigException) {
            throw RuntimeException(e.message, e)
        }
    }

    /**
     * Rewrites the host of the given URL to 127.0.0.1, preserving the scheme and port. The port
     * comes from the configured GUI listen address; falls back to the default web GUI port.
     *
     * The app only sets the GUI address to 127.0.0.1 or 0.0.0.0, so the instance is reachable on
     * loopback. Keeping the WebView on loopback also keeps its credentials off routable interfaces.
     */
    private fun toLoopback(url: URL): URL {
        val port = if (url.port != -1) url.port else Constants.DEFAULT_WEBGUI_TCP_PORT
        return URL(url.protocol, "127.0.0.1", port, url.file)
    }

    private fun loadPinnedCertificate(): Boolean {
        val httpsCertFile: File = Constants.getHttpsCertFile(this)
        if (!httpsCertFile.exists()) {
            Toast.makeText(this, R.string.config_file_missing, Toast.LENGTH_LONG).show()
            finish()
            return false
        }

        try {
            FileInputStream(httpsCertFile).use { input: InputStream ->
                val certificateFactory = CertificateFactory.getInstance("X.509")
                pinnedCertificate = certificateFactory.generateCertificate(input) as X509Certificate
            }
            return true
        } catch (e: FileNotFoundException) {
            throw IllegalArgumentException("Untrusted Certificate", e)
        } catch (e: CertificateException) {
            throw IllegalArgumentException("Untrusted Certificate", e)
        }
    }

    private fun startSyncthingService() {
        val serviceIntent = Intent(this, SyncthingService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }

    private fun registerServiceListener(service: SyncthingService) {
        unregisterServiceListener()
        registeredService = service
        service.registerOnServiceStateChangeListener(this)
    }

    private fun unregisterServiceListener() {
        registeredService?.unregisterOnServiceStateChangeListener(this)
        registeredService = null
    }

    private fun loadWebGuiIfNeeded() {
        val currentWebView = webView
        if (currentWebView == null) {
            Log.v(TAG, "loadWebGuiIfNeeded: Skipped event due to webView == null")
            return
        }
        if (!serviceActive || webGuiLoadStarted || currentWebView.url != null) {
            return
        }

        webGuiLoadStarted = true
        currentWebView.stopLoading()
        setWebViewProxy(
            currentWebView.context.applicationContext,
            "",
            0,
            WEB_VIEW_PROXY_EXCLUSIONS,
        )
        currentWebView.loadUrl(webGuiUrl.toString(), createAuthHeaders())
    }

    private fun createAuthHeaders(): Map<String, String> {
        val credentials = "${config.webUIUsername}:${config.webUIPassword}"
        val encodedCredentials = Base64.encodeToString(
            credentials.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP,
        )
        return mapOf("Authorization" to "Basic $encodedCredentials")
    }

    private fun shouldOpenOutsideWebView(uri: Uri): Boolean {
        val host = uri.host
        val webGuiHost = webGuiUrl.host
        if (host != null && host == webGuiHost) {
            return false
        }

        if (!Util.isRunningOnTV(this)) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.no_app_to_open_link, Toast.LENGTH_SHORT).show()
            }
        }
        return true
    }

    private fun handleSslError(handler: SslErrorHandler, error: SslError) {
        // WebView reports certificate errors for the locally pinned HTTPS connection here. A
        // hostname mismatch is acceptable only when the presented leaf exactly matches the pin;
        // untrusted, expired, mismatched, and otherwise invalid certificates are rejected.
        try {
            val certificate = extractCertificate(error.certificate)
            val pinned = pinnedCertificate
            if (certificate == null || pinned == null ||
                !certificate.encoded.contentEquals(pinned.encoded)
            ) {
                Log.w(TAG, "X509Certificate reference invalid")
                handler.cancel()
                return
            }
            handler.proceed()
        } catch (e: ReflectiveOperationException) {
            // Thrown while reflecting the certificate out of SslCertificate.
            Log.w(TAG, e)
            handler.cancel()
        } catch (e: GeneralSecurityException) {
            // Thrown when the presented certificate cannot be encoded for pin comparison.
            Log.w(TAG, e)
            handler.cancel()
        }
    }

    @SuppressLint("PrivateApi")
    private fun extractCertificate(sslCertificate: SslCertificate): X509Certificate? {
        val certificateField = sslCertificate.javaClass.getDeclaredField("mX509Certificate")
        certificateField.isAccessible = true
        return certificateField.get(sslCertificate) as X509Certificate?
    }

    companion object {
        private const val TAG = "WebGuiActivity"
        private const val WEB_VIEW_PROXY_EXCLUSIONS = "localhost|0.0.0.0|127.*|[::1]"

        /**
         * Set WebView proxy and sites that are not retrieved using proxy.
         * Compatible with KitKat or higher android version.
         * Returns boolean if successful.
         * Source: https://stackoverflow.com/a/26781539
         */
        @SuppressLint("PrivateApi")
        private fun setWebViewProxy(
            appContext: Context,
            host: String,
            port: Int,
            exclusionList: String,
        ): Boolean {
            val properties = System.getProperties()
            properties.setProperty("http.proxyHost", host)
            properties.setProperty("http.proxyPort", port.toString())
            properties.setProperty("https.proxyHost", host)
            properties.setProperty("https.proxyPort", port.toString())
            properties.setProperty("http.nonProxyHosts", exclusionList)
            properties.setProperty("https.nonProxyHosts", exclusionList)

            try {
                val applicationClass = Class.forName("android.app.Application")
                val loadedApkField: Field = applicationClass.getDeclaredField("mLoadedApk")
                loadedApkField.isAccessible = true
                val loadedApk = loadedApkField.get(appContext)
                val loadedApkClass = Class.forName("android.app.LoadedApk")
                val receiversField = loadedApkClass.getDeclaredField("mReceivers")
                receiversField.isAccessible = true
                val receivers = receiversField.get(loadedApk) as ArrayMap<*, *>
                for (receiverMap in receivers.values) {
                    for (receiver in (receiverMap as ArrayMap<*, *>).keys) {
                        val clazz = receiver?.javaClass ?: continue
                        if (clazz.name.contains("ProxyChangeListener")) {
                            val onReceiveMethod: Method = clazz.getDeclaredMethod(
                                "onReceive",
                                Context::class.java,
                                Intent::class.java,
                            )
                            val intent = Intent(Proxy.PROXY_CHANGE_ACTION)

                            val proxyInfoClass = Class.forName("android.net.ProxyInfo")
                            val constructor: Constructor<*> = proxyInfoClass.getConstructor(
                                String::class.java,
                                Integer.TYPE,
                                String::class.java,
                            )
                            constructor.isAccessible = true
                            val proxyProperties = constructor.newInstance(
                                host,
                                port,
                                exclusionList,
                            )
                            intent.putExtra("proxy", proxyProperties as Parcelable)

                            onReceiveMethod.invoke(receiver, appContext, intent)
                        }
                    }
                }
                return true
            } catch (e: Exception) {
                Log.w(TAG, "setWebViewProxy exception", e)
            }
            return false
        }
    }
}
