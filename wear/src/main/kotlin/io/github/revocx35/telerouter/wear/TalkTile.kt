package io.github.revocx35.telerouter.wear

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture

/** The "Jarvis" tile: one big mic button that opens the app listening. */
class TalkTile : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        done(TileBuilders.Tile.Builder()
            .setResourcesVersion(RES_VERSION)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout()))
            .build())

    @Deprecated("tiles 1.6 still calls it for the image resources")
    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        done(ResourceBuilders.Resources.Builder()
            .setVersion(RES_VERSION)
            .addIdToImageMapping(MIC, ResourceBuilders.ImageResource.Builder()
                .setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(R.drawable.ic_mic).build())
                .build())
            .build())

    private fun layout(): LayoutElementBuilders.LayoutElement {
        val open = ModifiersBuilders.Clickable.Builder()
            .setId("talk")
            .setOnClick(ActionBuilders.LaunchAction.Builder()
                .setAndroidActivity(ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(MainActivity::class.java.name)
                    .build())
                .build())
            .build()
        val button = LayoutElementBuilders.Box.Builder()
            .setWidth(dp(88f)).setHeight(dp(88f))
            .setModifiers(ModifiersBuilders.Modifiers.Builder()
                .setClickable(open)
                .setBackground(ModifiersBuilders.Background.Builder()
                    .setColor(argb(0xFF8AB4F8.toInt()))
                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(44f)).build())
                    .build())
                .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription("Talk to Jarvis").build())
                .build())
            .addContent(LayoutElementBuilders.Image.Builder()
                .setResourceId(MIC).setWidth(dp(40f)).setHeight(dp(40f))
                .setColorFilter(LayoutElementBuilders.ColorFilter.Builder().setTint(argb(0xFF0B1E3A.toInt())).build())
                .build())
            .build()
        val label = LayoutElementBuilders.Text.Builder()
            .setText("Jarvis")
            .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setColor(argb(0xFFFFFFFF.toInt())).setSize(androidx.wear.protolayout.DimensionBuilders.sp(16f)).build())
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .addContent(LayoutElementBuilders.Column.Builder()
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(label)
                .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(10f)).build())
                .addContent(button)
                .build())
            .build()
    }

    private fun <T> done(value: T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { it.set(value); "tile" }

    private companion object {
        const val RES_VERSION = "1"
        const val MIC = "mic"
    }
}
