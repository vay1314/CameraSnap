package io.github.vay1314.camerasnap

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import java.io.File

class DiagnosticsActivity : ComponentActivity() {
    private var text by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var connected by mutableStateOf(false)
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(this)
        if (!AppLog.isEnabled()) { finish(); return }
        enableEdgeToEdge()
        setContent {
            MiuixTheme(colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Scaffold(topBar = { TopAppBar(title = getString(R.string.diagnostics)) }) { padding ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = padding.calculateBottomPadding() + 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                BasicComponent(title = getString(R.string.diagnostics),
                                    summary = getString(R.string.diagnostics_hint))
                                BasicComponent(title = getString(if (busy) R.string.logs_loading else if (connected)
                                    R.string.logs_system_ready else R.string.logs_system_missing))
                                ArrowPreference(title = getString(R.string.logs_refresh), onClick = { if (!busy) load(false, false) })
                                ArrowPreference(title = getString(R.string.logs_share), onClick = { if (!busy) load(false, true) })
                                ArrowPreference(title = getString(R.string.logs_clear), onClick = { if (!busy) load(true, false) })
                            }
                        }
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                SelectionContainer {
                                    Text(text = text, modifier = Modifier.padding(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        load(false, false)
    }

    override fun onResume() {
        super.onResume()
        if (!AppLog.isEnabled()) finish()
    }

    private fun load(clear: Boolean, share: Boolean) {
        if (!AppLog.isEnabled()) { finish(); return }
        busy = true
        val request = ++generation
        var completed = false
        fun finish(success: Boolean) {
            if (completed || isDestroyed || request != generation) return
            completed = true
            connected = success
            if (!clear) AppLog.record("export", "policy_collection_success=$success")
            val appContext = applicationContext
            AppLog.snapshot(appContext, clear) { result, contents ->
                main.post {
                    if (!isDestroyed && request == generation) {
                        busy = false
                        text = if (contents.length > 48 * 1024)
                            contents.substringBefore("\n\n") + "\n\n…\n" + contents.takeLast(48 * 1024)
                        else contents
                        if (result == null) Toast.makeText(this, R.string.logs_failed, Toast.LENGTH_LONG).show()
                        else if (share) shareLogs(result)
                    }
                }
            }
        }
        val reply = object : ResultReceiver(main) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) { finish(resultCode == 1) }
        }
        try {
            sendBroadcast(Intent(PolicyDiagnostics.ACTION).setPackage("android")
                .putExtra("reply", reply).putExtra("clear", clear))
            main.postDelayed({ finish(false) }, 2000)
        } catch (_: RuntimeException) { finish(false) }
    }

    private fun shareLogs(result: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.logs", result)
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = android.content.ClipData.newRawUri("CameraSnap diagnostics", uri) }
            startActivity(Intent.createChooser(intent, getString(R.string.logs_share)))
        } catch (_: RuntimeException) {
            Toast.makeText(this, R.string.logs_failed, Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        generation++
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
