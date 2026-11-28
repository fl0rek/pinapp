package io.github.fl0rek.pinapp

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import io.github.fl0rek.pinapp.data.Project
import io.github.fl0rek.pinapp.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class PinApp : Application(), ImageLoaderFactory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var repository: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = Repository(this, scope)
        scope.launch {
            repository.awaitLoaded()
            repository.projects
                .map { list -> list.take(ShareTargets.COUNT).map { it.id to it.title } }
                .distinctUntilChanged()
                .collect { ShareTargets.publish(this@PinApp, repository.projects.value) }
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components {
                add(if (Build.VERSION.SDK_INT >= 28) ImageDecoderDecoder.Factory() else GifDecoder.Factory())
            }
            .build()
}

val Context.repository: Repository get() = (applicationContext as PinApp).repository

/** Publishes the most recently used projects so they appear right in the system share sheet. */
object ShareTargets {
    const val COUNT = 4
    const val EXTRA_PROJECT_ID = "io.github.fl0rek.pinapp.PROJECT_ID"
    private const val CATEGORY = "io.github.fl0rek.pinapp.category.SHARE_TARGET"

    fun publish(context: Context, projects: List<Project>) {
        runCatching {
            val shortcuts = projects.take(COUNT).mapIndexed { rank, project ->
                ShortcutInfoCompat.Builder(context, project.id)
                    .setShortLabel(project.title.take(24).ifBlank { "Untitled" })
                    .setLongLabel(project.title.ifBlank { "Untitled" })
                    .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                    .setCategories(setOf(CATEGORY))
                    .setLongLived(true)
                    .setRank(rank)
                    .setIntent(
                        Intent(context, MainActivity::class.java)
                            .setAction(Intent.ACTION_VIEW)
                            .putExtra(EXTRA_PROJECT_ID, project.id),
                    )
                    .build()
            }
            val stale = ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id } - shortcuts.map { it.id }.toSet()
            if (stale.isNotEmpty()) ShortcutManagerCompat.removeLongLivedShortcuts(context, stale)
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }
    }
}
