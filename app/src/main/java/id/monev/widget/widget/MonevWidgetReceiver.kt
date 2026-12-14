package id.monev.widget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import id.monev.widget.worker.WidgetSyncWorker

/** Broadcast receiver wiring [MonevWidget] into the Android launcher host. */
class MonevWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MonevWidget()

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        runCatching { WidgetSyncWorker.enqueueOneShotSync(context) }
    }
}
