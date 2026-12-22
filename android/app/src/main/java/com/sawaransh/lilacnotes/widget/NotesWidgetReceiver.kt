package com.sawaransh.lilacnotes.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotesWidgetReceiver : AppWidgetProvider() {
    companion object { const val WIDGET_PREFERENCE = "widgetNote_" }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        receive { NotesWidget.refresh(context) }

    override fun onDeleted(context: Context, ids: IntArray) =
        receive { NotesWidget.remove(context, ids) }

    private fun receive(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                block()
            } catch (e: java.io.IOException) {
                android.util.Log.w("LilacWidget", "Widget preferences unavailable", e)
            } finally {
                pending.finish()
            }
        }
    }
}
