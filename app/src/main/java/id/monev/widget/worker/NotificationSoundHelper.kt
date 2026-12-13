package id.monev.widget.worker

import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import androidx.annotation.RawRes

/** Shared helpers for attaching bundled OGG notification channel sounds from `res/raw` on Android 8+. */
internal object NotificationSoundHelper {
    val notificationAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun rawSoundUri(context: Context, @RawRes rawResId: Int): Uri =
        Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/$rawResId")
}
