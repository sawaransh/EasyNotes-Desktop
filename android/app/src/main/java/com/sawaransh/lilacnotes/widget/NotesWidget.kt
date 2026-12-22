package com.sawaransh.lilacnotes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.datastore.preferences.core.intPreferencesKey
import com.sawaransh.lilacnotes.App
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.data.repository.SettingsRepositoryImpl
import com.sawaransh.lilacnotes.domain.model.Settings
import com.sawaransh.lilacnotes.domain.usecase.SettingsUseCase
import com.sawaransh.lilacnotes.presentation.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal val Settings.hidePreviews: Boolean
    get() = passcode != null || fingerprint || pattern != null || screenProtection

internal fun Context.openEditor(widgetId: Int, noteId: Int): PendingIntent =
    PendingIntent.getActivity(this, widgetId, Intent(this, MainActivity::class.java).apply {
        putExtra("noteId", noteId)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

object NotesWidget {
    private val lock = Mutex()
    private val task = Regex("""(?m)^([ \t]*)(?:[-+*] )?\[([ xX])] """)
    internal fun preview(text: String) = task.replace(text.take(2048)) {
        it.groupValues[1] + if (it.groupValues[2] == " ") "☐ " else "☑ "
    }

    fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, NotesWidgetReceiver::class.java))

    // Rebind pending intents after Android stops the package or replaces the APK.
    suspend fun rebind(context: Context) = withContext(Dispatchers.IO) {
        val manager = AppWidgetManager.getInstance(context)
        val addIds = manager.getAppWidgetIds(ComponentName(context, AddNoteReceiver::class.java))
        if (addIds.isNotEmpty()) AddNoteReceiver().onUpdate(context, manager, addIds)
        refresh(context)
    }

    suspend fun remove(context: Context, ids: IntArray) {
        SettingsRepositoryImpl(context.applicationContext).updateSettings { prefs ->
            ids.forEach { prefs.remove(intPreferencesKey(NotesWidgetReceiver.WIDGET_PREFERENCE + it)) }
        }
    }

    suspend fun refresh(context: Context, reset: Boolean = false) = withContext(Dispatchers.IO) {
        val app = context.applicationContext as App
        lock.withLock {
            try {
                val ids = ids(app)
                if (ids.isEmpty()) return@withLock
                // A restored database may reuse a local ID for an unrelated note.
                if (reset) remove(app, ids)
                val repository = SettingsRepositoryImpl(app)
                val hidden = SettingsUseCase(repository).loadSettingsFromRepository().hidePreviews
                val selections = repository.getEveryNotesWidget().toMap()
                val manager = AppWidgetManager.getInstance(app)
                for (id in ids) {
                    val selected = selections[id]
                    val note = if (hidden || selected == null) null else app.notes.noteDao().widgetNote(selected)
                    if (!hidden && selected != null && note == null) remove(app, intArrayOf(id))
                    val views = RemoteViews(app.packageName, R.layout.widget_preview)
                    val action = when {
                        hidden -> app.openEditor(id, -1)
                        note != null -> app.openEditor(id, note.id)
                        else -> PendingIntent.getActivity(app, id, Intent(app, NotesWidgetActivity::class.java)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    }
                    views.setTextViewText(R.id.widget_title, when {
                        hidden -> app.getString(R.string.app_name)
                        note == null -> app.getString(R.string.select_note)
                        else -> note.name.take(150).ifBlank { app.getString(R.string.widget_untitled) }
                    })
                    views.setTextViewText(R.id.widget_body, when {
                        hidden -> app.getString(R.string.widget_hidden)
                        note == null -> app.getString(R.string.widget_empty)
                        else -> preview(note.description)
                    })
                    views.setOnClickPendingIntent(R.id.widget_root, action)
                    manager.updateAppWidget(id, views)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Launcher failures must never cause a completed save or sync to retry.
                android.util.Log.w("LilacWidget", "Could not refresh widget", error)
            }
        }
    }
}
