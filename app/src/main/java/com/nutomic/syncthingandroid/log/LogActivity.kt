package com.nutomic.syncthingandroid.log

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.nutomic.syncthingandroid.R
import com.nutomic.syncthingandroid.activities.ThemedAppCompatActivity
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.theme.ApplicationTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class LogActivity : ThemedAppCompatActivity() {

    companion object {
        private const val KEY_LOG_TYPE = "log_type"
    }

    private var logType by mutableStateOf(LogType.ANDROID)
    private var logText by mutableStateOf<String?>(null)
    /**
     * Keep job for canceling and rejecting the result if refresh button is pressed repeatedly
     * or log type is switched quickly before fetch is finished
     * Note: Does not interrupt the thread, just doesn't assign stale value
     */
    private var refreshJob: Job? = null


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // TODO: move to ThemedAppCompatActivity when every activity is compose
        enableEdgeToEdge()

        savedInstanceState?.getString(KEY_LOG_TYPE)?.let { value ->
            logType = LogType.entries.find { it.name == value } ?: LogType.ANDROID
        }

        setContent {
            ApplicationTheme {
                LogScreen(
                    logType = logType,
                    logText = logText,
                    onLogTypeChanged = { logType = it; refresh() },
                    onBack = ::finish,
                    onRefresh = ::refresh,
                    onShare = ::shareLog,
                )
            }
        }
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_LOG_TYPE, logType.name)
    }

    private fun refresh() {
        logText = null
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            logText = when (logType) {
                LogType.ANDROID -> getAndroidLog().also {
                    writeLogFile(Constants.getAndroidLogFile(this@LogActivity), it)
                }
                LogType.SYNCTHING -> readLogFile(Constants.getSyncthingLogFile(this@LogActivity))
            }
        }
    }

    private fun shareLog() {
        val logFile = when (logType) {
            LogType.ANDROID -> Constants.getAndroidLogFile(this)
            LogType.SYNCTHING -> Constants.getSyncthingLogFile(this)
        }
        if (!logFile.exists()) {
            Toast.makeText(this, R.string.share_log_file_missing, Toast.LENGTH_SHORT)
                .show()
            return
        }
        val contentUri = FileProvider.getUriForFile(this, "$packageName.provider", logFile)

        ShareCompat.IntentBuilder(this)
            .setType("text/plain")
            .setStream(contentUri)
            .setChooserTitle(R.string.share_log_file)
            .startChooser()
    }
}
