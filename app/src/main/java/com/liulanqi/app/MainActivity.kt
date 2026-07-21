package com.liulanqi.app

import android.app.Dialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MainActivity : AppCompatActivity() {

private val tabs = mutableListOf<TabInfo>()
private var currentTabIndex = 0
private var isIncognitoMode = false

private lateinit var container: FrameLayout
private lateinit var etUrl: EditText
private lateinit var btnBack: ImageButton
private lateinit var btnForward: ImageButton
private lateinit var btnRefresh: ImageButton
private lateinit var btnBookmark: ImageButton
private lateinit var btnGo: ImageButton
private lateinit var btnMine: ImageButton
private lateinit var btnTabs: ImageButton
private lateinit var btnIncognito: ImageButton
private lateinit var btnTimer: ImageButton
private lateinit var progressBar: ProgressBar
private var pendingDownloadUrl: String? = null
private var onDownloadComplete: BroadcastReceiver? = null

private var tabBadge: TextView? = null
private var tabsContainer: FrameLayout? = null

private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

override fun onCreate(savedInstanceState: Bundle?) {
super.onCreate(savedInstanceState)
supportActionBar?.hide()

CrashHandler.init(applicationContext)

val crashLogs = CrashHandler.getCrashLogs(this)
if (crashLogs.isNotEmpty()) {
val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
val lastCleanLaunch = prefs.getLong("last_clean_launch_time", 0L)
val latestLogTime = crashLogs.maxOf { it.lastModified() }

if (latestLogTime > lastCleanLaunch) {
startActivity(Intent(this, CrashDisplayActivity::class.java).apply {
flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
})
finish()
return
} else {
CrashHandler.clearAllLogs(this)
}
}

if (!getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("agreed_license", false)) {
setContentView(View(this))
showLicenseDialog()
return
}

initMainContent()
}

override fun onResume() {
super.onResume()
if (::container.isInitialized) {
container.postDelayed({
AdBlocker.autoCheckUpdate(this)
}, 2000)
}
}

private fun initMainContent() {
val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
val nightMode = prefs.getInt("night_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
AppCompatDelegate.setDefaultNightMode(nightMode)

prefs.edit().putLong("last_clean_launch_time", System.currentTimeMillis()).apply()

AdBlocker.init(this)

val adblockNeeds = AdBlocker.needsRulesDownload(this)
val pslNeeds = !PslUpdater.isDownloaded(this)

if (adblockNeeds || pslNeeds) {
val items = mutableListOf<String>()
if (adblockNeeds) items.add("广告拦截规则（约 1-2 MB）")
if (pslNeeds) items.add("域名安全规则（约 300 KB）")
val message = "浏览器需要下载以下规则库以确保功能完整：\n${items.joinToString("\n")}\n\n下载需要联网，可能会产生流量费用，是否继续？"

AlertDialog.Builder(this)
.setTitle("下载规则库")
.setMessage(message)
.setPositiveButton("下载") { _, _ ->
var completed = 0
val total = items.size

val onItemComplete: () -> Unit = {
completed++
if (completed >= total) {
runOnUiThread {
Toast.makeText(this, "规则库下载完成", Toast.LENGTH_SHORT).show()
}
}
}

if (adblockNeeds) {
AdBlocker.updateRulesWithCallback(this, onItemComplete)
}
if (pslNeeds) {
PslUpdater.update(this, onItemComplete)
}
Toast.makeText(this, "正在下载规则...", Toast.LENGTH_SHORT).show()
}
.setNegativeButton("暂不下载", null)
.show()
}

setContentView(R.layout.activity_main)

etUrl = findViewById(R.id.et_url)
btnBack = findViewById(R.id.btn_back)
btnForward = findViewById(R.id.btn_forward)
btnRefresh = findViewById(R.id.btn_refresh)
btnBookmark = findViewById(R.id.btn_bookmark)
btnGo = findViewById(R.id.btn_go)
btnMine = findViewById(R.id.btn_mine)
btnTabs = findViewById(R.id.btn_tabs)
btnIncognito = findViewById(R.id.btn_incognito)
btnTimer = findViewById(R.id.btn_timer)
progressBar = findViewById(R.id.progress_bar)
container = findViewById(R.id.fragment_container)

tabsContainer = btnTabs.parent as? FrameLayout

etUrl.inputType = InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

container.post {
newTab("about:blank", false)
switchTab(0)
registerDownloadReceiver()
handleIntent(intent)
}

btnBack.setOnClickListener {
val tab = tabs.getOrNull(currentTabIndex)
if (tab != null && tab.webView.canGoBack()) tab.webView.goBack()
}
btnForward.setOnClickListener {
val tab = tabs.getOrNull(currentTabIndex)
if (tab != null && tab.webView.canGoForward()) tab.webView.goForward()
}
btnRefresh.setOnClickListener {
val tab = tabs.getOrNull(currentTabIndex) ?: return@setOnClickListener
if (tab.webView.progress < 100) tab.webView.stopLoading()
tab.webView.reload()
}
btnGo.setOnClickListener {
loadUrl(etUrl.text.toString())
}
btnBookmark.setOnClickListener {
val tab = tabs.getOrNull(currentTabIndex) ?: return@setOnClickListener
val url = tab.currentUrl ?: return@setOnClickListener
if (url == "about:blank") return@setOnClickListener
if (BookmarkManager.isBookmarked(this, url)) {
BookmarkManager.removeBookmark(this, url)
Toast.makeText(this, "已取消收藏", Toast.LENGTH_SHORT).show()
} else {
val title = tab.currentTitle ?: url
BookmarkManager.addBookmark(this, title, url)
Toast.makeText(this, "已添加收藏", Toast.LENGTH_SHORT).show()
}
updateBookmarkIcon()
}
btnMine.setOnClickListener {
startActivity(Intent(this, MineActivity::class.java))
}
btnTabs.setOnClickListener {
showTabsPanel()
}
btnIncognito.setOnClickListener {
toggleIncognitoMode()
}
val btnScripts: ImageButton = findViewById(R.id.btn_scripts)
btnScripts.setOnClickListener {
startActivity(Intent(this, ScriptManagerActivity::class.java))
}
btnTimer.setOnClickListener {
startActivity(Intent(this, TimerActivity::class.java))
}

etUrl.onFocusChangeListener = View.OnFocusChangeListener { _, hasFocus ->
if (hasFocus && etUrl.text.toString() == "about:blank") {
etUrl.setText("")
}
}
etUrl.setOnEditorActionListener { _, actionId, event ->
if (actionId == EditorInfo.IME_ACTION_GO ||
(event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
loadUrl(etUrl.text.toString())
true
} else {
false
}
}
}

private fun showTabsPanel() {
val dialog = Dialog(this)
val panelLayout = LinearLayout(this).apply {
orientation = LinearLayout.VERTICAL
setPadding(16, 16, 16, 16)
}

val titleRow = LinearLayout(this).apply {
orientation = LinearLayout.HORIZONTAL
setPadding(0, 0, 0, 16)
gravity = Gravity.CENTER_VERTICAL
}
titleRow.addView(TextView(this).apply {
text = "标签管理 (${tabs.size})"
textSize = 18f
layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
})

val btnNewTab = Button(this).apply {
text = "新建"
textSize = 14f
setOnClickListener {
newTab("about:blank", isIncognitoMode)
switchTab(tabs.size - 1)
dialog.dismiss()
}
}
titleRow.addView(btnNewTab)

val btnClose = Button(this).apply {
text = "关闭"
textSize = 14f
setOnClickListener { dialog.dismiss() }
}
titleRow.addView(btnClose)
panelLayout.addView(titleRow)

val currentList = ArrayList(tabs)
for (i in currentList.indices) {
val tab = currentList[i]
val itemRow = LinearLayout(this).apply {
orientation = LinearLayout.HORIZONTAL
setPadding(8, 12, 8, 12)
gravity = Gravity.CENTER_VERTICAL
if (i == currentTabIndex) {
setBackgroundColor(0x1A1E88E5.toInt())
}
}

val tabInfo = LinearLayout(this).apply {
orientation = LinearLayout.VERTICAL
layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
}

val titleText = tab.currentTitle ?: tab.currentUrl ?: "新标签"
val suffix = if (tab.isIncognito) " (无痕)" else ""
tabInfo.addView(TextView(this).apply {
text = "$titleText$suffix"
textSize = 14f
})
if (tab.currentUrl != null && tab.isTitleSet) {
tabInfo.addView(TextView(this).apply {
text = tab.currentUrl
textSize = 11f
})
}

itemRow.addView(tabInfo)

val btnRemove = Button(this).apply {
text = "×"
textSize = 16f
setPadding(12, 4, 12, 4)
setOnClickListener {
closeTab(i)
dialog.dismiss()
}
}
itemRow.addView(btnRemove)

itemRow.isClickable = true
itemRow.setOnClickListener {
if (i != currentTabIndex) {
switchTab(i)
}
dialog.dismiss()
}

panelLayout.addView(itemRow)
}

dialog.setContentView(panelLayout)
val window = dialog.window
if (window != null) {
window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
window.setGravity(Gravity.BOTTOM)
window.setWindowAnimations(android.R.style.Animation_Dialog)
}
dialog.show()
}

private fun toggleIncognitoMode() {
isIncognitoMode = !isIncognitoMode
val message = if (isIncognitoMode) "已进入无痕模式，浏览记录不会保存。" else "已退出无痕模式。"
Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

private fun newTab(url: String, incognito: Boolean = isIncognitoMode): TabInfo {
val webView = WebView(this).apply {
id = View.generateViewId()
layoutParams = FrameLayout.LayoutParams(
FrameLayout.LayoutParams.MATCH_PARENT,
FrameLayout.LayoutParams.MATCH_PARENT
)
settings.javaScriptEnabled = true
settings.domStorageEnabled = true
settings.databaseEnabled = true

val cookieEnabled = getSharedPreferences("settings", Context.MODE_PRIVATE)
.getBoolean("cookie_enabled", true)
if (cookieEnabled) {
CookieManager.getInstance().setAcceptCookie(true)
} else {
CookieManager.getInstance().setAcceptCookie(false)
CookieManager.getInstance().removeAllCookies(null)
}

settings.loadWithOverviewMode = true
settings.useWideViewPort = true
settings.builtInZoomControls = true
settings.displayZoomControls = false
settings.setSupportZoom(true)

setDownloadListener { downloadUrl, _, _, _, _ ->
handleDownloadWithPermission(downloadUrl)
}

addJavascriptInterface(ClipboardBridge(this@MainActivity), "_clipboardBridge")
}

val tab = TabInfo(webView, url, isIncognito = incognito)
tab.webView.webViewClient = object : WebViewClient() {
override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
super.onPageStarted(view, url, favicon)
tab.isTitleSet = false
tab.hasHistoryRecorded = false
}

override fun onPageFinished(view: WebView?, url: String?) {
super.onPageFinished(view, url)
tab.currentUrl = url
if (view == tabs[currentTabIndex].webView) {
if (url == "about:blank") {
etUrl.setText("")
tab.currentTitle = null
tab.isTitleSet = false
} else if (!tab.isTitleSet && url != null) {
etUrl.setText(url)
} else if (tab.isTitleSet && tab.currentTitle != null) {
etUrl.setText(tab.currentTitle)
}
updateBookmarkIcon()
updateNavButtons()
}
if (url != null && url != "about:blank") {
try {
val uri = Uri.parse(url)
val host = uri.host
if (host != null) {
val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
val domains = prefs.getStringSet("cookie_domains", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
if (domains.add(host)) {
prefs.edit().putStringSet("cookie_domains", domains).apply()
}
}
} catch (_: Exception) {}
}
}

override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
val url = request?.url?.toString() ?: return false
if (url.startsWith("http://") || url.startsWith("https://")) {
if (url.endsWith(".user.js") || url.contains(".user.js?")) {
promptInstallUserScript(url)
return true
}
if (isDownloadUrl(url)) {
handleDownloadWithPermission(url)
return true
}
view?.loadUrl(url)
} else {
showOpenExternalDialog(url)
}
return true
}

override fun shouldInterceptRequest(
view: WebView?,
request: android.webkit.WebResourceRequest?
): WebResourceResponse? {
val url = request?.url?.toString() ?: return null
if (AdBlocker.shouldBlock(url)) {
return WebResourceResponse("text/plain", "UTF-8", null)
}
return null
}

@Suppress("DEPRECATION")
override fun shouldInterceptRequest(
view: WebView?,
url: String?
): WebResourceResponse? {
if (url == null) return null
if (AdBlocker.shouldBlock(url)) {
return WebResourceResponse("text/plain", "UTF-8", null)
}
return null
}
}

tab.webView.webChromeClient = object : WebChromeClient() {
override fun onReceivedTitle(view: WebView?, title: String?) {
super.onReceivedTitle(view, title)
if (title != null && title.isNotEmpty() && view?.url != "about:blank") {
tab.currentTitle = title
tab.isTitleSet = true
if (view == tabs[currentTabIndex].webView) {
etUrl.setText(title)
updateBookmarkIcon()
}
if (!tab.isIncognito && !tab.hasHistoryRecorded) {
HistoryManager.addHistory(this@MainActivity, title, view?.url ?: "")
tab.hasHistoryRecorded = true
}
}
}

override fun onProgressChanged(view: WebView?, newProgress: Int) {
super.onProgressChanged(view, newProgress)
if (view == tabs[currentTabIndex].webView) {
if (newProgress < 100) {
progressBar.visibility = View.VISIBLE
progressBar.progress = newProgress
} else {
progressBar.visibility = View.GONE
}
}
}

override fun onPermissionRequest(request: PermissionRequest?) {
request?.let {
val resources = it.resources
val origin = it.origin
val siteName = origin.host ?: "该网站"
val permNames = resources.joinToString(", ") { res ->
when (res) {
PermissionRequest.RESOURCE_VIDEO_CAPTURE -> "摄像头"
PermissionRequest.RESOURCE_AUDIO_CAPTURE -> "麦克风"
PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> "媒体ID"
PermissionRequest.RESOURCE_MIDI_SYSEX -> "MIDI设备"
else -> res
}
}
AlertDialog.Builder(this@MainActivity)
.setTitle("权限请求")
.setMessage("${siteName} 想要使用以下权限：\n${permNames}")
.setPositiveButton("允许") { _, _ -> it.grant(it.resources) }
.setNegativeButton("禁止") { _, _ -> it.deny() }
.show()
}
}

override fun onGeolocationPermissionsShowPrompt(
origin: String?,
callback: GeolocationPermissions.Callback?
) {
callback?.let { cb ->
AlertDialog.Builder(this@MainActivity)
.setTitle("位置权限请求")
.setMessage("${origin ?: "该网站"} 想要获取您的位置信息")
.setPositiveButton("允许") { _, _ -> cb.invoke(origin, true, false) }
.setNegativeButton("禁止") { _, _ -> cb.invoke(origin, false, false) }
.show()
}
}

override fun onExceededDatabaseQuota(
url: String?,
databaseIdentifier: String?,
quota: Long,
estimatedDatabaseSize: Long,
totalQuota: Long,
quotaUpdater: WebStorage.QuotaUpdater?
) {
val host = try {
Uri.parse(url).host
} catch (_: Exception) {
url
}
AlertDialog.Builder(this@MainActivity)
.setTitle("存储配额请求")
.setMessage("${host ?: "该网站"} 请求扩展本地存储空间")
.setPositiveButton("允许") { _, _ ->
quotaUpdater?.updateQuota(estimatedDatabaseSize * 2)
}
.setNegativeButton("禁止") { _, _ ->
quotaUpdater?.updateQuota(quota)
}
.show()
}

override fun onShowFileChooser(
webView: WebView?,
filePathCallback: ValueCallback<Array<Uri>>?,
fileChooserParams: FileChooserParams?
): Boolean {
val host = try {
Uri.parse(webView?.url).host
} catch (_: Exception) {
webView?.url
}
AlertDialog.Builder(this@MainActivity)
.setTitle("文件访问请求")
.setMessage("${host ?: "该网站"} 想要访问您设备上的文件")
.setPositiveButton("允许") { _, _ ->
fileChooserCallback = filePathCallback
try {
val intent = fileChooserParams?.createIntent()
startActivityForResult(intent, 200)
} catch (_: Exception) {
filePathCallback?.onReceiveValue(null)
fileChooserCallback = null
}
}
.setNegativeButton("禁止") { _, _ ->
filePathCallback?.onReceiveValue(null)
}
.setOnCancelListener {
filePathCallback?.onReceiveValue(null)
}
.show()
return true
}
}

tab.webView.loadUrl(url)
tabs.add(tab)
updateTabsButton()
return tab
}

private fun promptInstallUserScript(url: String) {
val ctx = this
AlertDialog.Builder(ctx)
.setTitle("安装用户脚本")
.setMessage("检测到用户脚本链接，是否下载并安装？\n$url")
.setPositiveButton("安装") { _, _ ->
downloadAndInstallScript(url)
}
.setNegativeButton("取消", null)
.show()
}

private fun downloadAndInstallScript(url: String) {
val ctx = this
Thread {
var content: String? = null
var errorMsg: String? = null
try {
val connection = URL(url).openConnection() as HttpURLConnection
connection.requestMethod = "GET"
connection.connectTimeout = 15000
connection.readTimeout = 15000
val reader = BufferedReader(InputStreamReader(connection.inputStream, "UTF-8"))
content = reader.readText()
reader.close()
connection.disconnect()
} catch (e: Exception) {
errorMsg = e.message ?: "下载失败"
}
runOnUiThread {
if (content != null && content.isNotEmpty()) {
ScriptEngine.installScript(ctx, content)
Toast.makeText(ctx, "脚本安装成功", Toast.LENGTH_SHORT).show()
} else {
Toast.makeText(ctx, errorMsg ?: "下载失败", Toast.LENGTH_LONG).show()
}
}
}.start()
}

private fun showOpenExternalDialog(url: String) {
try {
val uri = Uri.parse(url)
val intent = Intent(Intent.ACTION_VIEW, uri)

val pm = packageManager
val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
} else {
@Suppress("DEPRECATION")
pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
}

val appName = if (resolveInfo != null) {
resolveInfo.loadLabel(pm).toString()
} else {
uri.host ?: uri.scheme ?: "未知应用"
}

AlertDialog.Builder(this)
.setTitle("外部应用跳转")
.setMessage("${appName} 想要打开外部应用")
.setPositiveButton("允许") { _, _ ->
try {
startActivity(intent)
} catch (_: Exception) {
Toast.makeText(this, "无法打开此链接", Toast.LENGTH_SHORT).show()
}
}
.setNegativeButton("禁止", null)
.show()
} catch (_: Exception) {
}
}

override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
super.onActivityResult(requestCode, resultCode, data)
if (requestCode == 200) {
val results = when {
resultCode == RESULT_OK && data != null -> arrayOf(data.data!!)
else -> null
}
fileChooserCallback?.onReceiveValue(results)
fileChooserCallback = null
}
}

private fun switchTab(index: Int) {
if (index < 0 || index >= tabs.size) return
for (i in tabs.indices) {
tabs[i].webView.visibility = View.GONE
}
currentTabIndex = index
val tab = tabs[index]
tab.webView.visibility = View.VISIBLE
if (tab.webView.parent == null) {
container.addView(tab.webView)
} else {
tab.webView.bringToFront()
}
val url = tab.currentUrl ?: tab.webView.url
if (url == "about:blank") {
etUrl.setText("")
} else if (tab.isTitleSet && tab.currentTitle != null) {
etUrl.setText(tab.currentTitle)
} else if (url != null) {
etUrl.setText(url)
}
updateBookmarkIcon()
updateNavButtons()
updateTabsButton()
}

private fun closeTab(index: Int) {
val tab = tabs.removeAt(index)
container.removeView(tab.webView)
tab.webView.stopLoading()
tab.webView.destroy()

if (tabs.isEmpty()) {
newTab("about:blank", isIncognitoMode)
currentTabIndex = 0
switchTab(0)
updateTabsButton()
return
}

if (index <= currentTabIndex) {
if (currentTabIndex > 0) {
currentTabIndex--
}
}
if (currentTabIndex >= tabs.size) {
currentTabIndex = tabs.size - 1
}
switchTab(currentTabIndex)
updateTabsButton()
}

private fun updateTabsButton() {
val tabCount = tabs.size
btnTabs.contentDescription = "标签($tabCount)"

tabBadge?.let { tabsContainer?.removeView(it) }
tabBadge = null

if (tabCount > 1) {
val badge = TextView(this).apply {
text = if (tabCount > 99) "99+" else tabCount.toString()
textSize = 11f
setTextColor(Color.WHITE)
gravity = Gravity.CENTER
setBackgroundColor(Color.RED)
layoutParams = FrameLayout.LayoutParams(
FrameLayout.LayoutParams.WRAP_CONTENT,
FrameLayout.LayoutParams.WRAP_CONTENT
).apply {
gravity = Gravity.TOP or Gravity.END
topMargin = 0
rightMargin = 0
}
setPadding(6, 2, 6, 2)
includeFontPadding = false
}
tabsContainer?.addView(badge)
tabBadge = badge
}
}

private fun updateBookmarkIcon() {
val tab = tabs.getOrNull(currentTabIndex) ?: return
val url = tab.currentUrl
if (url != null && url != "about:blank" && BookmarkManager.isBookmarked(this, url)) {
btnBookmark.setImageResource(R.drawable.ic_bookmark_adaptive)
} else {
btnBookmark.setImageResource(R.drawable.ic_bookmark_border_adaptive)
}
}

private fun updateNavButtons() {
val tab = tabs.getOrNull(currentTabIndex)
btnBack.isEnabled = tab?.webView?.canGoBack() ?: false
btnForward.isEnabled = tab?.webView?.canGoForward() ?: false
}

private fun loadUrl(input: String) {
val engine = getSharedPreferences("settings", Context.MODE_PRIVATE)
.getString("search_engine", "baidu") ?: "baidu"
val url = WebUtils.normalizeUrl(input, engine)
if (url.isNotEmpty()) {
val tab = tabs.getOrNull(currentTabIndex)
if (tab != null) {
tab.webView.loadUrl(url)
etUrl.clearFocus()
}
}
}

private fun showLicenseDialog() {
val scrollView = ScrollView(this)
val textView = TextView(this).apply {
text = LicenseText.fullText + "\n\n" + LicenseText.privacyText
textSize = 13f
setLineSpacing(4f, 1f)
setPadding(32, 16, 32, 16)
}
scrollView.addView(textView)

AlertDialog.Builder(this)
.setTitle("用户协议与隐私政策")
.setView(scrollView)
.setPositiveButton("同意并继续") { _, _ ->
getSharedPreferences("settings", Context.MODE_PRIVATE)
.edit().putBoolean("agreed_license", true).apply()
initMainContent()
}
.setNegativeButton("不同意") { _, _ ->
finishAffinity()
}
.setCancelable(false)
.show()
}

private fun handleIntent(intent: Intent?) {
val url = intent?.getStringExtra("load_url")
if (url != null && url.isNotEmpty()) {
val tab = tabs.getOrNull(currentTabIndex)
if (tab != null) {
etUrl.setText(url)
tab.webView.loadUrl(url)
intent.removeExtra("load_url")
} else {
newTab(url, isIncognitoMode)
switchTab(tabs.size - 1)
}
}
}

override fun onNewIntent(intent: Intent?) {
super.onNewIntent(intent)
intent?.let { handleIntent(it) }
}

override fun onBackPressed() {
val tab = tabs.getOrNull(currentTabIndex)
if (tab != null && tab.webView.canGoBack()) {
tab.webView.goBack()
} else {
super.onBackPressed()
}
}

override fun onDestroy() {
for (tab in tabs) {
tab.webView.stopLoading()
tab.webView.destroy()
}
tabs.clear()
onDownloadComplete?.let { unregisterReceiver(it) }
super.onDestroy()
}

private fun isDownloadUrl(url: String): Boolean {
val lower = url.lowercase()
val extensions = arrayOf(".apk", ".zip", ".rar", ".pdf", ".doc", ".docx", ".xls", ".xlsx",
".ppt", ".pptx", ".mp3", ".mp4", ".avi", ".mkv", ".torrent", ".7z")
for (ext in extensions) {
if (lower.contains(ext)) return true
}
return false
}

private fun handleDownloadWithPermission(url: String) {
if (pendingDownloadUrl == url) return
if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
downloadFile(url)
return
}
if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
downloadFile(url)
} else {
pendingDownloadUrl = url
if (ActivityCompat.shouldShowRequestPermissionRationale(this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
AlertDialog.Builder(this)
.setTitle("需要存储权限")
.setMessage("浏览器需要存储权限来下载文件到您的设备。")
.setPositiveButton("去授权") { _, _ ->
requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 100)
}
.setNegativeButton("取消", null)
.show()
} else {
requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 100)
}
}
}

override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
super.onRequestPermissionsResult(requestCode, permissions, grantResults)
if (requestCode == 100) {
if (grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
pendingDownloadUrl?.let { downloadFile(it) }
pendingDownloadUrl = null
} else {
AlertDialog.Builder(this)
.setTitle("缺少存储权限")
.setMessage("无法下载文件，请在设置中授予存储权限。")
.setPositiveButton("去设置") { _, _ ->
val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
intent.data = Uri.parse("package:$packageName")
startActivity(intent)
}
.setNegativeButton("取消", null)
.show()
pendingDownloadUrl = null
}
}
}

private fun downloadFile(url: String) {
try {
val fileName = URLUtil.guessFileName(url, null, null) ?: "download"
val request = DownloadManager.Request(Uri.parse(url)).apply {
setTitle(fileName)
setDescription("正在下载")
setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
val cookie = CookieManager.getInstance().getCookie(url)
if (cookie != null) {
addRequestHeader("Cookie", cookie)
}
}
val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
dm.enqueue(request)
Toast.makeText(this, "开始下载", Toast.LENGTH_SHORT).show()
} catch (e: Exception) {
Toast.makeText(this, "下载失败: ${e.message}", Toast.LENGTH_LONG).show()
}
}

private fun registerDownloadReceiver() {
onDownloadComplete = object : BroadcastReceiver() {
override fun onReceive(context: Context?, intent: Intent?) {
Toast.makeText(this@MainActivity, "下载完成", Toast.LENGTH_SHORT).show()
}
}
registerReceiver(onDownloadComplete, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
}
}

class ClipboardBridge(private val context: Context) {
@JavascriptInterface
fun onCopy(host: String) {
val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
if (!prefs.getBoolean("clipboard_alert", true)) return
android.os.Handler(android.os.Looper.getMainLooper()).post {
Toast.makeText(context, "${host} 已写入剪切板", Toast.LENGTH_SHORT).show()
}
}
}

data class TabInfo(
val webView: WebView,
var currentUrl: String? = null,
var currentTitle: String? = null,
var isTitleSet: Boolean = false,
val isIncognito: Boolean = false,
var hasHistoryRecorded: Boolean = false
)

object WebUtils {
fun normalizeUrl(input: String, engine: String = "baidu"): String {
if (input.isBlank()) return ""
val trimmed = input.trim()
return when {
trimmed == "about:blank" -> "about:blank"
trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
else -> {
val query = URLEncoder.encode(trimmed, "UTF-8")
when (engine) {
"google" -> "https://www.google.com/search?q=$query"
"bing" -> "https://www.bing.com/search?q=$query"
"duckduckgo" -> "https://duckduckgo.com/?q=$query"
"sogou" -> "https://www.sogou.com/web?query=$query"
"360" -> "https://www.so.com/s?q=$query"
"sm" -> "https://m.sm.cn/s?q=$query"
"yandex" -> "https://yandex.com/search/?text=$query"
"ecosia" -> "https://www.ecosia.org/search?q=$query"
else -> "https://www.baidu.com/s?wd=$query"
}
}
}
}
}