package com.edsolano.tracker.wear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import com.edsolano.tracker.widget.WalletNow
import com.edsolano.tracker.widget.WatchNote
import com.edsolano.tracker.widget.WidgetText

/**
 * The wallet number on his watch face (his ask, 2026-12-26: "around the circular part of my watch"). The face draws it:
 * an edge spot shows the number with an arc for how much of the paycheck's money is left, a small one just the number.
 */
class WalletSpot : ComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        spot(this, type, WatchNote(WalletNow(420.0, null, null), 600.0), null)

    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        fun answer() = listener.onComplicationData(spot(this, request.complicationType, Store.read(this), open(this)))
        if (Store.read(this) != null) answer() else Store.pull(this) { answer() }
        Ask.fromFace(this)
    }

    companion object {
        private fun open(c: Context) = PendingIntent.getActivity(
            c, 1, Intent(c, WalletScreen::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun spot(c: Context, type: ComplicationType, note: WatchNote?, tap: PendingIntent?): ComplicationData? {
            val left = note?.now?.left
            val number = PlainComplicationText.Builder(WatchNote.short(left)).build()
            val said = PlainComplicationText.Builder("Wallet ${WidgetText.money(left)}").build()
            val icon = MonochromaticImage.Builder(Icon.createWithResource(c, R.drawable.ic_stat)).build()
            return when (type) {
                ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(note?.fill ?: 0f, 0f, 1f, said)
                    .setText(number).setMonochromaticImage(icon).setTapAction(tap).build()
                ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(number, said)
                    .setMonochromaticImage(icon).setTapAction(tap).build()
                ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(PlainComplicationText.Builder(WidgetText.money(left)).build(), said)
                    .setTitle(PlainComplicationText.Builder("Wallet").build()).setMonochromaticImage(icon).setTapAction(tap).build()
                else -> null
            }
        }
    }
}
