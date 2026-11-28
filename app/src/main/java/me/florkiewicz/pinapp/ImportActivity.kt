package me.florkiewicz.pinapp

import android.app.Application
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import me.florkiewicz.pinapp.data.Project
import me.florkiewicz.pinapp.data.StagedImport
import me.florkiewicz.pinapp.ui.ImportMessage
import me.florkiewicz.pinapp.ui.ImportPreview
import me.florkiewicz.pinapp.ui.PinTheme
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread

/** Holds the unpacked file across rotation, and throws it away if it is never imported. */
class ImportViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = app.repository

    var staged by mutableStateOf<StagedImport?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var importing by mutableStateOf(false)
        private set
    private var started = false

    fun open(source: Uri) {
        if (started) return
        started = true
        viewModelScope.launch {
            repository.awaitLoaded()
            staged = repository.stageImport(source)
            failed = staged == null
        }
    }

    fun import(onDone: (Project) -> Unit) {
        val ready = staged ?: return
        if (importing) return
        importing = true
        viewModelScope.launch {
            val project = withContext(NonCancellable) { repository.commitImport(ready) }
            staged = null
            onDone(project)
        }
    }

    override fun onCleared() {
        val leftover = staged?.dir ?: return
        thread { leftover.deleteRecursively() }
    }
}

/**
 * Opens a zip file. If it is an exported project, shows its board and offers to import it as a
 * new project; nothing is added until the user says so.
 */
class ImportActivity : ComponentActivity() {
    private val model: ImportViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        super.onCreate(savedInstanceState)

        val source = intent.data
        if (source == null) {
            finish()
            return
        }
        model.open(source)

        setContent {
            PinTheme {
                val staged = model.staged
                if (staged != null) {
                    ImportPreview(
                        project = staged.project,
                        mediaDir = staged.mediaDir,
                        importing = model.importing,
                        onImport = { model.import(::showImported) },
                        onCancel = ::finish,
                    )
                } else {
                    ImportMessage(failed = model.failed, onClose = ::finish)
                }
            }
        }
    }

    private fun showImported(project: Project) {
        Toast.makeText(applicationContext, "Imported ${project.title}", Toast.LENGTH_SHORT).show()
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(ShareTargets.EXTRA_PROJECT_ID, project.id),
        )
        finish()
    }
}
