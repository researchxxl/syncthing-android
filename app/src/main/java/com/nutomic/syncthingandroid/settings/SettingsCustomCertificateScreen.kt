package com.nutomic.syncthingandroid.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslCertificate
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import com.nutomic.syncthingandroid.R
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.service.SyncthingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.compose.preference.Preference
import me.zhanghai.compose.preference.PreferenceCategory
import java.io.File
import java.io.IOException
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.text.DateFormat
import java.util.Date

private const val TAG = "SettingsCustomCertificateScreen"

fun EntryProviderScope<SettingsRoute>.settingsCustomCertificateEntry() {
    entry<SettingsRoute.CustomCertificate> {
        SettingsCustomCertificateScreen()
    }
}

@Composable
fun SettingsCustomCertificateScreen() {
    val context = LocalContext.current
    val stService = LocalSyncthingService.current
    val stServiceTick = LocalServiceUpdateTick.current
    val scope = rememberCoroutineScope()

    var certName by rememberSaveable { mutableStateOf<String?>(null) }
    var keyName by rememberSaveable { mutableStateOf<String?>(null) }
    var certBytes by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    var keyBytes by rememberSaveable { mutableStateOf<ByteArray?>(null) }

    var applying by rememberSaveable { mutableStateOf(false) }
    var sawRestart by rememberSaveable { mutableStateOf(false) }
    var currentCertReloadKey by remember { mutableIntStateOf(0) }
    val certInfo by produceState<CertInfo?>(null, stServiceTick, currentCertReloadKey) {
        value = loadCurrentCertInfo(context)
    }

    var showResetDialog by rememberSaveable { mutableStateOf(false) }

    val certPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        readPicked(context, uri)?.let { (name, bytes) ->
            certName = name; certBytes = bytes
        }
    }
    val keyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        readPicked(context, uri)?.let { (name, bytes) ->
            keyName = name; keyBytes = bytes
        }
    }

    LaunchedEffect(stServiceTick) {
        if (!applying) return@LaunchedEffect
        when (stService?.currentState) {
            SyncthingService.State.ACTIVE -> if (sawRestart) {
                applying = false; sawRestart = false
            }
            SyncthingService.State.ERROR -> {
                applying = false; sawRestart = false
            }
            else -> sawRestart = true
        }
    }

    SettingsScaffold(title = stringResource(R.string.webui_custom_cert_title)) {

        item {
            Preference(
                title = { Text(stringResource(R.string.custom_cert_explanation)) }
            )
        }

        item {
            PreferenceCategory(
                title = { Text(stringResource(R.string.custom_cert_current_title)) }
            )
        }
        item {
            Preference(
                title = { Text(certInfo?.issuedTo ?: stringResource(R.string.custom_cert_no_current_cert)) },
                summary = certInfo?.let { info -> {
                    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(info.expires)
                    val expired = info.expires.before(Date())

                    Text(stringResource(R.string.custom_cert_issued_by, info.issuedBy))
                    Text(
                        stringResource(if (expired) R.string.custom_cert_expired else R.string.custom_cert_expires, date),
                        color = if (expired) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                } },
            )
        }

        item {
            PreferenceCategory(
                title = { Text(stringResource(R.string.custom_cert_replace_title)) }
            )
        }
        item {
            Preference(
                title = { Text(stringResource(R.string.custom_cert_select_cert)) },
                summary = { Text(certName ?: stringResource(R.string.custom_cert_not_selected)) },
                enabled = !applying,
                onClick = { certPicker.launch(arrayOf("*/*")) },
            )
        }
        item {
            Preference(
                title = { Text(stringResource(R.string.custom_cert_select_key)) },
                summary = { Text(keyName ?: stringResource(R.string.custom_cert_not_selected)) },
                enabled = !applying,
                onClick = { keyPicker.launch(arrayOf("*/*")) },
            )
        }
        item {
            Preference(title = {
                FilledTonalButton(
                    enabled = certBytes != null && keyBytes != null && !applying,
                    onClick = {
                        applying = true; sawRestart = false
                        val cert = certBytes!!
                        val key = keyBytes!!
                        scope.launch {
                            try {
                                validateAndWrite(context, cert, key)

                                // restart st if it is active
                                if (stService?.currentState == SyncthingService.State.ACTIVE) {
                                    context.startService(Intent(context, SyncthingService::class.java)
                                        .setAction(SyncthingService.ACTION_RESTART))
                                } else { // otherwise show message that cert is saved and will be used on next start
                                    applying = false
                                    toast(context, R.string.custom_cert_saved_next_start)
                                    currentCertReloadKey++
                                }
                                certName = null; certBytes = null
                                keyName = null; keyBytes = null
                            } catch (e: Exception) {
                                Log.e(TAG, "Error applying custom certificate", e)
                                toast(context, R.string.custom_cert_applying_failed)
                                applying = false
                            }
                        }
                    },
                ) {
                    if (applying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current,
                        )
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    }
                    Text(stringResource(
                        if (applying) R.string.custom_cert_applying
                        else R.string.custom_cert_apply
                    ))
                }
            })
        }

        item {
            PreferenceCategory(
                title = { Text(stringResource(R.string.custom_cert_reset_category)) },
            )
        }
        item {
            Preference(
                title = { Text(stringResource(R.string.custom_cert_reset_title)) },
                summary = { Text(stringResource(R.string.custom_cert_reset_summary)) },
                onClick = { showResetDialog = true },
            )
            if (showResetDialog) {
                AlertDialog(
                    onDismissRequest = { showResetDialog = false },
                    title = { Text(stringResource(R.string.custom_cert_reset_title)) },
                    text = { Text(stringResource(R.string.custom_cert_reset_summary)) },
                    confirmButton = {
                        TextButton(onClick = {
                            showResetDialog = false
                            scope.launch {
                                try {
                                    deleteCustomCertificate(context)
                                    // restart st if it is active
                                    if (stService?.currentState == SyncthingService.State.ACTIVE) {
                                        context.startService(Intent(context, SyncthingService::class.java)
                                            .setAction(SyncthingService.ACTION_RESTART))
                                    } else { // otherwise show message that cert is deleted and will generate new on next start
                                        toast(context, R.string.custom_cert_reset_next_start)
                                        currentCertReloadKey++
                                    }
                                } catch (e: Exception) {
                                    toast(context, R.string.custom_cert_reset_failed)
                                    Log.e(TAG, "Error deleting custom certificate", e)
                                }
                            }
                        }) {
                            Text(stringResource(android.R.string.ok))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showResetDialog = false }) {
                            Text(stringResource(android.R.string.cancel))
                        }
                    },
                )
            }
        }
    }
}

private data class CertInfo(
    val issuedTo: String,
    val issuedBy: String,
    val expires: Date,
)

private suspend fun loadCurrentCertInfo(context: Context): CertInfo? = withContext(Dispatchers.IO) {
    val certFile = Constants.getHttpsCertFile(context)
    if (!certFile.exists()) {
        return@withContext null
    }
    try {
        val x509 = certFile.inputStream().use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate?
        } ?: return@withContext null
        val ssl = SslCertificate(x509)
        CertInfo(
            issuedTo = ssl.issuedTo.cName.ifEmpty { ssl.issuedTo.dName },
            issuedBy = ssl.issuedBy.cName.ifEmpty { ssl.issuedBy.dName },
            expires = x509.notAfter,
        )
    } catch (e: Exception) {
        Log.w(TAG, "Error loading current cert info", e)
        null
    }
}

private suspend fun validateAndWrite(context: Context, certBytes: ByteArray, keyBytes: ByteArray)
= withContext(Dispatchers.IO) {
    // check certificate parses
    val cert = CertificateFactory.getInstance("X.509")
        .generateCertificate(certBytes.inputStream()) as X509Certificate?

    if (cert == null) {
        throw CertificateException("Invalid certificate provided")
    }

    // Android cannot connect to the Web GUI with other key types (e.g. Ed25519, EC P-521)
    val publicKey = cert.publicKey
    val supported = publicKey is RSAPublicKey ||
        (publicKey is ECPublicKey && publicKey.params.curve.field.fieldSize in setOf(256, 384))
    if (!supported) {
        throw CertificateException("Unsupported key type: ${publicKey.algorithm}")
    }

    // check proper private key
    val key = keyBytes.toString(Charsets.US_ASCII)
    if ("PRIVATE KEY-----" !in key || "ENCRYPTED" in key) {
        throw CertificateException("Invalid or encrypted key provided")
    }

    // save to temp files
    val tempCertFile = File(context.filesDir, "${Constants.HTTPS_CERT_FILE}.tmp")
    val tempKeyFile = File(context.filesDir, "${Constants.HTTPS_KEY_FILE}.tmp")

    try {
        tempCertFile.writeBytes(certBytes)
        tempKeyFile.writeBytes(keyBytes)

        // atomic rename to actual name
        if (!tempCertFile.renameTo(Constants.getHttpsCertFile(context))
            || !tempKeyFile.renameTo(Constants.getHttpsKeyFile(context))
        ) {
            throw IOException("Certificate or key rename failed")
        }
    } finally {
        tempCertFile.delete()
        tempKeyFile.delete()
    }
}

private const val MAX_PEM_BYTES = 64 * 1024

/**
 * Read name and content from picked uri
 */
private fun readPicked(context: Context, uri: Uri?): Pair<String, ByteArray>? {
    if (uri == null) {
        return null
    }
    return try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (bytes == null) {
            toast(context, R.string.custom_cert_read_failed)
            null
        } else if (bytes.size > MAX_PEM_BYTES) {
            toast(context, R.string.custom_cert_file_too_large)
            null
        } else {
            (queryDisplayName(context, uri)
                ?: uri.lastPathSegment
                ?: context.getString(R.string.custom_cert_selected_file)) to bytes
        }
    } catch (_: Exception) {
        toast(context, R.string.custom_cert_read_failed)
        null
    }
}

/**
 * Get file name from uri
 */
private fun queryDisplayName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else {
                null
            }
        }
}

private suspend fun deleteCustomCertificate(context: Context) = withContext(Dispatchers.IO) {
    for (file in listOf(
        Constants.getHttpsCertFile(context),
        Constants.getHttpsKeyFile(context)
    )) {
        if (file.exists() && !file.delete()) {
            throw IOException("Could not delete ${file.name}")
        }
    }
}

private fun toast(context: Context, resId: Int) {
    Toast.makeText(context.applicationContext, resId, Toast.LENGTH_LONG).show()
}
