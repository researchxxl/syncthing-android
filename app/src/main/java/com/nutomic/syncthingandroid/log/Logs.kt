package com.nutomic.syncthingandroid.log

import android.util.Log
import androidx.annotation.StringRes
import com.nutomic.syncthingandroid.R
import com.nutomic.syncthingandroid.util.Util
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class LogType(@StringRes val titleRes: Int) {
    ANDROID(R.string.android_log_title),
    SYNCTHING(R.string.syncthing_log_title),
}

suspend fun getAndroidLog(): String = withContext(Dispatchers.IO) {
    var output = Util.runShellCommandGetOutput(
        "/system/bin/logcat -t $ANDROID_LOG_FILE_MAX_LINES -v time *:i ps:s art:s"
    )

    output = output.replace("I/SyncthingNativeCode", "")
    output = output.replace("\\(\\s?[0-9]+\\):".toRegex(), "") // Remove PID.

    val dateRegex = "^[0-9]{2}-[0-9]{2}\\s".toRegex()
    val millisecondsRegex = "^([0-9]{2}:[0-9]{2}:[0-9]{2})\\.[0-9]{3}\\s".toRegex()
    val lines = output.split("\n")
        .filterNot { line -> IGNORED_LINE_PATTERNS.any { it in line } }
        .dropLastWhile { it.isEmpty() }
        .map { it.replaceFirst(dateRegex, "").replaceFirst(millisecondsRegex, "$1 ") }
    lines.joinToString("\n")
}

suspend fun readLogFile(file: File): String = withContext(Dispatchers.IO) {
    if (!file.exists()) {
        Log.e(TAG, "readLogFile: File missing '$file'")
        return@withContext ""
    }
    try {
        file.readText()
    } catch (e: IOException) {
        Log.e(TAG, "readLogFile: Failed to read '$file'", e)
        ""
    }
}

suspend fun writeLogFile(file: File, content: String): Unit = withContext(Dispatchers.IO) {
    try {
        file.writeText(content)
    } catch (e: IOException) {
        Log.w(TAG, "writeLogFile: Failed to write '$file'", e)
    }
}

private const val TAG = "Logs"
private const val ANDROID_LOG_FILE_MAX_LINES = 2000
private val IGNORED_LINE_PATTERNS = listOf(
    "--- beginning of ",
    "/AbsListViewStubImpl",
    "W/ActionBarDrawerToggle",
    "/ActivityThread",
    "/Adreno",
    "/AdrenoUtils",
    "/AiRecognition",
    "/androidtc",
    "/AssistStructure",
    "/AudioCapabilities",
    "/BLASTBufferQueue_Java",
    "/BinderMonitor",
    "I/chatty",
    "/CameraExtImplXiaoMi",
    "/CameraManagerGlobal",
    "/Choreographer",
    "W/chmod",
    "/chromium",
    "/ContentCaptureHelper",
    "/ContentCatcher",
    "/cr_AwContents",
    "/cr_base",
    "/cr_BrowserStartup",
    "/cr_CachingUmaRecorder",
    "/cr_ChildProcessConn",
    "/cr_ChildProcLH",
    "/cr_CombinedPProvider",
    "/cr_CrashFileManager",
    "/cr_LibraryLoader",
    "/cr_media",
    "/cr_MediaCodecUtil",
    "/cr_PolicyProvider",
    "/cr_VAUtil",
    "/cr_WVCFactoryProvider",
    "I/ConfigStore",
    "/dalvikvm",
    "/DecorView",
    "/DpmTcmClient",
    "/EditorStubImpl",
    "/EGL",
    "/EpFrameworkFactory",
    "/eglCodecCommon",
    "/FeatureParser",
    "/FenceTime",
    "E/FileUtils err",
    "/FloatingActionMode",
    "/ForceDarkHelperStubImpl",
    "/FrameEvents",
    "/FramePredict",
    "/FrameTracker",
    "/Gralloc",
    "/HandWritingStubImpl",
    "/HWUI",
    "/IInputConnectionWrapper",
    "/ImeTracker",
    "/ImeBackDispatcher",
    "/ImeFocusController",
    "/InputEventReceiver",
    "/InputMethodManager",
    "/InsetsController",
    "/InsetsSourceConsumer",
    "/JavaheapMonitor",
    "E/LB",
    "W/Looper",
    "/libEGL",
    "/libMiGL",
    "E/libc",
    "W/libc",
    "/MessageMonitor",
    "/MIUI",
    "/MiInputConsumer",
    "/Miui",
    "MiuiBoosterUtils",
    "/NativeTurboSchedManager",
    "W/netstat",
    "/ngandroid.debu",
    "/OpenGLRenderer",
    "/PacProxySelector",
    "/Perf",
    "/re-initialized",
    "/RemoteInputConnectionImpl",
    "/RenderInspector",
    "/RenderThread",
    "/ResourceType",
    "W/sh",
    "W/Settings",
    "/SplineOverScroller",
    "/StrictMode",
    "/studio.deploy",
    "/SurfaceComposerClient",
    "/SurfaceSyncGroup",
    "I/System.out",
    "W/TextView",
    "I/Timeline",
    "I/VRI",
    "/VideoCapabilities",
    "/ViewRootImpl",
    "I/WebViewFactory",
    "WindowOnBackDispatcher",
    "I/X509Util",
    "/ziparchive",
    "/zygote",
)
