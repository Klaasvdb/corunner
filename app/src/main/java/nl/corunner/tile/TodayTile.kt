package nl.corunner.tile

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders as L
import androidx.wear.protolayout.ModifiersBuilders as M
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import nl.corunner.MainActivity
import nl.corunner.data.PlanCopy
import nl.corunner.data.Today
import java.time.Duration
import java.time.ZonedDateTime

/** Wat er vandaag op het programma staat, een veeg naast je wijzerplaat. Ververst om middernacht, na een training en als het schema verandert. */
class TodayTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onTileRequest(request: RequestBuilders.TileRequest): ListenableFuture<Tile> = scope.future {
        val today = PlanCopy.today(applicationContext)
        val loop = PlanCopy.routeFor(applicationContext, today.session)?.name
        val now = ZonedDateTime.now()
        val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        Tile.Builder().setResourcesVersion("1").setFreshnessIntervalMillis(Duration.between(now, midnight).toMillis() + 60_000)
            .setTileTimeline(Timeline.fromLayoutElement(layout(today, loop))).build()
    }

    override fun onTileResourcesRequest(request: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        scope.future { ResourceBuilders.Resources.Builder().setVersion("1").build() }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = L.Text.Builder().setText(s).setMaxLines(1).setOverflow(L.TEXT_OVERFLOW_ELLIPSIZE_END).setFontStyle(
        L.FontStyle.Builder().setSize(sp(size)).setColor(argb(color)).setWeight(if (bold) L.FONT_WEIGHT_BOLD else L.FONT_WEIGHT_NORMAL).build(),
    ).build()

    private fun open(start: Boolean) = M.Clickable.Builder().setId(if (start) "start" else "open").setOnClick(
        ActionBuilders.LaunchAction.Builder().setAndroidActivity(
            ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(MainActivity::class.java.name)
                .apply { if (start) addKeyToExtraMapping(MainActivity.START, ActionBuilders.stringExtra("ja")) }.build(),
        ).build(),
    ).build()

    private fun layout(today: Today, loop: String?): L.LayoutElement {
        val s = today.session
        val title = s?.title ?: if (!today.planned) "Vrij lopen" else if (today.ran) "Gelopen!" else "Rust"
        val line = if (s != null) s.detail else today.next?.let { "${today.nextDay}: ${it.title}" }
        val rest = s == null && today.planned
        val button = L.Box.Builder().setWidth(dp(if (rest) 130f else 140f)).setHeight(dp(48f)).setModifiers(
            M.Modifiers.Builder().setClickable(open(true)).setSemantics(M.Semantics.Builder().setContentDescription(if (rest) "Toch lopen" else "Start $title").build())
                .setBackground(M.Background.Builder().setColor(argb(if (rest) PLUM else PINK)).setCorner(M.Corner.Builder().setRadius(dp(24f)).build()).build()).build(),
        ).addContent(text(if (rest) "Toch lopen" else "Start", if (rest) 16f else 19f, if (rest) WHITE else ON_PINK, true)).build()
        val column = L.Column.Builder().setWidth(expand()).setHorizontalAlignment(L.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(M.Modifiers.Builder().setPadding(M.Padding.Builder().setStart(dp(22f)).setEnd(dp(22f)).build()).build())
            .addContent(text("Vandaag", 14f, SOFT, true)).addContent(text(title, 23f, WHITE, true))
        if (line != null) column.addContent(text(line, 14f, QUIET))
        if (s != null && loop != null) column.addContent(text(loop, 13f, QUIET))
        column.addContent(L.Spacer.Builder().setHeight(dp(10f)).build()).addContent(button)
        return L.Box.Builder().setWidth(expand()).setHeight(expand())
            .setModifiers(M.Modifiers.Builder().setClickable(open(false)).build()).addContent(column.build()).build()
    }

    companion object {
        private const val PINK = 0xFFFF5FA2.toInt()
        private const val SOFT = 0xFFFF8FBF.toInt()
        private const val ON_PINK = 0xFF2B0014.toInt()
        private const val PLUM = 0xFF38222D.toInt()
        private const val QUIET = 0xFFCDB7C1.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()

        fun refresh(context: Context) = getUpdater(context).requestUpdate(TodayTile::class.java)
    }
}
