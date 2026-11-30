package org.ruroa.net

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLDecoder

class MainActivity : AppCompatActivity() {

    private data class ServerNode(
        val rawUri: String,
        val title: String,
        val pingMs: Int
    )

    private lateinit var btnCopyBest: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvBestNode: TextView
    private lateinit var btnCopyAll: TextView
    private lateinit var btnShare: TextView
    private lateinit var btnRefreshList: TextView
    private lateinit var listContainer: LinearLayout

    private var refreshJob: Job? = null
    private var nodes: List<ServerNode> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refreshServers()
    }

    override fun onDestroy() {
        refreshJob?.cancel()
        super.onDestroy()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(dp(20), dp(28), dp(20), dp(20))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val title = TextView(this).apply {
            text = "RUROA"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.15f
        }
        root.addView(title)

        tvStatus = TextView(this).apply {
            text = "Рабочие Reality-ключи"
            setTextColor(Color.parseColor("#8B949E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(6), 0, dp(20))
        }
        root.addView(tvStatus)

        btnCopyBest = TextView(this).apply {
            text = "СКОПИРОВАТЬ ЛУЧШИЙ КЛЮЧ"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundBg("#1F6FEB", 16)
            setPadding(dp(20), dp(16), dp(20), dp(16))
            setOnClickListener { copyBestNode() }
        }
        root.addView(btnCopyBest, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        tvBestNode = TextView(this).apply {
            text = "Загрузка ключей..."
            setTextColor(Color.parseColor("#C9D1D9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(10))
        }
        root.addView(tvBestNode)

        val rowActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        btnCopyAll = TextView(this).apply {
            text = "Копировать все"
            setTextColor(Color.parseColor("#58A6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            background = roundBg("#161B22", 10)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { copyAllNodes() }
        }
        btnShare = TextView(this).apply {
            text = "Поделиться APK"
            setTextColor(Color.parseColor("#C9D1D9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            background = roundBg("#161B22", 10)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { shareApkFile() }
        }
        val lpBtn = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        rowActions.addView(btnCopyAll, LinearLayout.LayoutParams(lpBtn).apply { marginEnd = dp(8) })
        rowActions.addView(btnShare, LinearLayout.LayoutParams(lpBtn).apply { marginStart = dp(8) })
        root.addView(rowActions, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, dp(8))
        }
        val listHeader = TextView(this).apply {
            text = "Нажмите на ключ для копирования (<500 мс)"
            setTextColor(Color.parseColor("#8B949E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        btnRefreshList = TextView(this).apply {
            text = "↻ Обновить"
            setTextColor(Color.parseColor("#58A6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener { refreshServers() }
        }
        headerRow.addView(listHeader, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(btnRefreshList)
        root.addView(headerRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val scroll = ScrollView(this)
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(listContainer)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        setContentView(root)
    }

    private fun copyBestNode() {
        val best = nodes.firstOrNull()
        if (best == null) {
            Toast.makeText(this, "Ключи ещё не загружены", Toast.LENGTH_SHORT).show()
            refreshServers()
            return
        }
        copySingleNode(best)
    }

    private fun copySingleNode(node: ServerNode) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Ruroa VLESS", node.rawUri))
        Toast.makeText(this, "Скопировано: ${node.title}", Toast.LENGTH_SHORT).show()
    }

    private fun copyAllNodes() {
        if (nodes.isEmpty()) {
            Toast.makeText(this, "Нет доступных ключей", Toast.LENGTH_SHORT).show()
            return
        }
        val bundle = nodes.joinToString("\n") { it.rawUri }
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Ruroa VLESS", bundle))
        Toast.makeText(this, "Скопировано ключей: ${nodes.size}", Toast.LENGTH_SHORT).show()
    }

    private fun refreshServers() {
        refreshJob?.cancel()
        tvBestNode.text = "Проверка быстрых Reality-ключей..."
        btnRefreshList.isEnabled = false
        btnRefreshList.text = "Поиск..."

        refreshJob = lifecycleScope.launch(Dispatchers.IO) {
            val rawLines = fetchSubscriptionLines().shuffled()
            val liveNodes = mutableListOf<ServerNode>()
            val chunks = rawLines.take(150).chunked(25)
            for (batch in chunks) {
                val batchRes = batch.map { line ->
                    async {
                        val ms = measureTcpPing(line)
                        if (ms in 1..499) ServerNode(line, parseNodeTitle(line), ms) else null
                    }
                }.awaitAll().filterNotNull()
                liveNodes.addAll(batchRes)
                if (liveNodes.size >= 10) break
            }

            val sorted = liveNodes.sortedBy { it.pingMs }.take(10)
            withContext(Dispatchers.Main) {
                btnRefreshList.isEnabled = true
                btnRefreshList.text = "↻ Обновить"
                nodes = sorted
                renderServerList()
            }
        }
    }

    private fun fetchSubscriptionLines(): List<String> {
        val prefs = getSharedPreferences("ruroa_cache", MODE_PRIVATE)
        val urls = listOf(
            listOf("https://", "raw.githubusercontent.com/", "Skek3k/", "ruroa-core/", "main/", "pool.txt").joinToString(""),
            listOf("https://", "raw.githubusercontent.com/", "Skek3k/", "ruroa-core/", "main/", "sub.txt").joinToString(""),
            listOf("https://", "cdn.jsdelivr.net/", "gh/", "Skek3k/", "ruroa-core@main/", "sub.txt").joinToString("")
        )
        for (u in urls) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().readText().trim()
                    val lines = decodeSubscriptionBody(body)
                    if (lines.isNotEmpty()) {
                        prefs.edit().putString("sub_b64", body).apply()
                        return lines
                    }
                }
            } catch (_: Exception) {
            } finally {
                conn?.disconnect()
            }
        }
        val cached = prefs.getString("sub_b64", null) ?: return emptyList()
        return decodeSubscriptionBody(cached)
    }

    private fun decodeSubscriptionBody(body: String): List<String> {
        if (body.isBlank()) return emptyList()
        if (body.contains("vless://")) {
            return body.lines().map { it.trim() }.filter { isRealityUri(it) }.distinct()
        }
        val cleaned = body.replace("\n", "").replace("\r", "").trim()
        for (flags in listOf(Base64.DEFAULT, Base64.URL_SAFE)) {
            try {
                val decoded = String(Base64.decode(cleaned, flags))
                val lines = decoded.lines().map { it.trim() }.filter { isRealityUri(it) }.distinct()
                if (lines.isNotEmpty()) return lines
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    private fun isRealityUri(uri: String): Boolean {
        if (!uri.startsWith("vless://", ignoreCase = true)) return false
        val query = uri.substringAfter("?", "").substringBefore("#")
        if (query.isEmpty()) return false
        var isReality = false
        var hasPbk = false
        for (part in query.split("&")) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val key = part.substring(0, idx).trim().lowercase()
            val value = part.substring(idx + 1).trim()
            if (key == "security" && value.equals("reality", ignoreCase = true)) {
                isReality = true
            } else if (key == "pbk" && value.length >= 32) {
                hasPbk = true
            }
        }
        return isReality && hasPbk
    }

    private fun extractHostPort(vlessUri: String): Pair<String, Int>? {
        val atPart = vlessUri.substringAfter("@", "").substringBefore("?").substringBefore("#").trim()
        if (atPart.isEmpty()) return null
        return if (atPart.startsWith("[")) {
            val closeIdx = atPart.indexOf(']')
            if (closeIdx <= 1) return null
            val host = atPart.substring(1, closeIdx)
            val portPart = atPart.substring(closeIdx + 1).removePrefix(":")
            host to (portPart.toIntOrNull() ?: 443)
        } else {
            val colonIdx = atPart.lastIndexOf(':')
            if (colonIdx > 0) {
                val host = atPart.substring(0, colonIdx)
                val port = atPart.substring(colonIdx + 1).toIntOrNull() ?: 443
                host to port
            } else {
                atPart to 443
            }
        }
    }

    private fun measureTcpPing(vlessUri: String): Int {
        return try {
            val (host, port) = extractHostPort(vlessUri) ?: return -1
            val start = System.currentTimeMillis()
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 500)
            }
            (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            -1
        }
    }

    private fun parseNodeTitle(vlessUri: String): String {
        val tag = vlessUri.substringAfter("#", "").trim()
        val raw = if (tag.isNotEmpty()) {
            try {
                URLDecoder.decode(tag, "UTF-8")
            } catch (_: Exception) {
                tag
            }
        } else {
            extractHostPort(vlessUri)?.first ?: "RUROA"
        }
        return raw.replace(Regex("""\s*[•|-]?\s*\d+\s*m[sс]\b""", RegexOption.IGNORE_CASE), "").trim()
    }

    private fun showNodeInfoDialog(node: ServerNode) {
        val uri = node.rawUri
        val hostPort = uri.substringAfter("@").substringBefore("?").substringBefore("#")
        val query = uri.substringAfter("?", "").substringBefore("#")
        val params = query.split("&").mapNotNull {
            val idx = it.indexOf('=')
            if (idx > 0) it.substring(0, idx) to it.substring(idx + 1) else null
        }.toMap()
        val type = params["type"] ?: "tcp"
        val sni = params["sni"] ?: params["host"] ?: "не указан"
        val fp = params["fp"] ?: "по умолчанию"
        val pbk = params["pbk"]
        val details = buildString {
            appendLine("Узел: ${node.title}")
            appendLine("Адрес: $hostPort")
            appendLine("Протокол: VLESS + Reality ($type)")
            appendLine("Маскировка (SNI): $sni")
            appendLine("Отпечаток (FP): $fp")
            if (!pbk.isNullOrEmpty()) {
                appendLine("Public Key: ${pbk.take(12)}...")
            }
            append("Пинг с устройства: ${node.pingMs} мс")
        }
        AlertDialog.Builder(this)
            .setTitle("Информация о ключе")
            .setMessage(details)
            .setPositiveButton("Скопировать ключ") { _, _ -> copySingleNode(node) }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun renderServerList() {
        listContainer.removeAllViews()
        val best = nodes.firstOrNull()
        tvBestNode.text = if (best != null) {
            "Лучший: ${best.title} • ${best.pingMs} мс"
        } else {
            "Нет ключей с пингом < 500 мс"
        }
        tvStatus.text = if (nodes.isNotEmpty()) {
            "Найдено рабочих ключей: ${nodes.size}"
        } else {
            "Рабочие Reality-ключи"
        }

        nodes.forEachIndexed { idx, node ->
            val isFirst = idx == 0
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundBg(if (isFirst) "#1B2E4B" else "#161B22", 10)
                setPadding(dp(14), dp(10), dp(10), dp(10))
                setOnClickListener { copySingleNode(node) }
            }
            val tvName = TextView(this).apply {
                text = node.title
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val tvPing = TextView(this).apply {
                text = "${node.pingMs} мс"
                setTextColor(
                    when {
                        node.pingMs < 120 -> Color.parseColor("#3FB950")
                        node.pingMs < 250 -> Color.parseColor("#D29922")
                        else -> Color.parseColor("#F85149")
                    }
                )
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), 0, dp(8), 0)
            }
            val btnInfo = TextView(this).apply {
                text = "ⓘ"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
                background = roundBg("#21262D", 8)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener { showNodeInfoDialog(node) }
            }
            item.addView(tvName, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            item.addView(tvPing)
            item.addView(btnInfo)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            listContainer.addView(item, lp)
        }
    }

    private fun shareApkFile() {
        try {
            val srcPath = applicationInfo.publicSourceDir ?: applicationInfo.sourceDir
            val srcApk = File(srcPath)
            if (!srcApk.exists()) {
                Toast.makeText(this, "Файл установки не найден", Toast.LENGTH_SHORT).show()
                return
            }
            val outApk = File(cacheDir, "Ruroa.apk")
            srcApk.inputStream().use { input ->
                outApk.outputStream().use { output -> input.copyTo(output) }
            }
            val uri: Uri = FileProvider.getUriForFile(this, "${packageName}.cache", outApk)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(sendIntent, "Отправить Ruroa.apk"))
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось отправить APK: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun roundBg(hex: String, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(hex))
            cornerRadius = dp(radiusDp).toFloat()
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
