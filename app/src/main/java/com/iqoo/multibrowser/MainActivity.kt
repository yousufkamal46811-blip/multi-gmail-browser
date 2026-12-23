package com.iqoo.multibrowser

import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.iqoo.multibrowser.security.AppLockManager
import com.iqoo.multibrowser.ui.BrowserScreen
import com.iqoo.multibrowser.ui.BrowserViewModel
import com.iqoo.multibrowser.ui.theme.MultiProfileBrowserTheme

class MainActivity : FragmentActivity(), ComponentCallbacks2 {

    private val viewModel: BrowserViewModel by viewModels()

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.handleFileChooserResult(
            if (uris.isNullOrEmpty()) null else uris.toTypedArray()
        )
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val json = viewModel.buildBackupJson()
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            }
            viewModel.emitMessage("Backup exported successfully")
        } catch (e: Throwable) {
            viewModel.emitMessage("Export failed: ${e.localizedMessage ?: "error"}")
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!text.isNullOrBlank()) {
                viewModel.importBackupJson(text)
            }
        } catch (e: Throwable) {
            viewModel.emitMessage("Import failed: ${e.localizedMessage ?: "error"}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        viewModel.onRequestFileChooserUi = { mimeTypes, _ ->
            try {
                fileChooserLauncher.launch(
                    mimeTypes.ifEmpty { arrayOf("*/*") }
                )
            } catch (_: Throwable) {
                viewModel.handleFileChooserResult(null)
            }
        }

        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        viewModel.onAppStop()
                    }
                    Lifecycle.Event.ON_START -> {
                        if (viewModel.uiState.value.isLocked) {
                            triggerBiometricUnlock()
                        }
                    }
                    else -> Unit
                }
            }
        )

        handleIncomingIntent(intent)

        setContent {
            MultiProfileBrowserTheme {
                BackHandler {
                    val handled = viewModel.goBack()
                    if (!handled) {
                        moveTaskToBack(true)
                    }
                }

                BrowserScreen(
                    viewModel = viewModel,
                    canUseBiometric = AppLockManager.canAuthenticate(this),
                    onRequestUnlock = { triggerBiometricUnlock() },
                    onExportBackup = {
                        exportBackupLauncher.launch("multiprofile_browser_backup.json")
                    },
                    onImportBackup = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/*"))
                    }
                )
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        viewModel.onTrimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        viewModel.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("http://") || data.startsWith("https://")) {
            viewModel.navigate(data)
        }
    }

    private fun triggerBiometricUnlock() {
        AppLockManager.promptUnlock(
            activity = this,
            onSuccess = { viewModel.unlockApp() },
            onError = { msg -> viewModel.emitMessage(msg) }
        )
    }
}
