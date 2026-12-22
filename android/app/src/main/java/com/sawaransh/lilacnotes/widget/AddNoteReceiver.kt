package com.sawaransh.lilacnotes.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.sawaransh.lilacnotes.R

class AddNoteReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.widget_add)
            views.setOnClickPendingIntent(R.id.widget_root, context.openEditor(id, 0))
            manager.updateAppWidget(id, views)
        }
    }
}
