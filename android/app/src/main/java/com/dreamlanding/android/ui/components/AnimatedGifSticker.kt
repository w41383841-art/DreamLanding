package com.dreamlanding.android.ui.components

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Renders a real multi-frame animated GIF from res/raw/ using Android's native
 * ImageDecoder + AnimatedImageDrawable (zero extra dependencies!).
 */
@Composable
fun AnimatedGifSticker(
    @RawRes gifResId: Int,
    @DrawableRes fallbackDrawableId: Int,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    this.contentDescription = contentDescription
                    tag = gifResId
                    loadAndStartGif(this, gifResId)
                }
            },
            update = { view ->
                if (view.tag != gifResId) {
                    view.tag = gifResId
                    loadAndStartGif(view, gifResId)
                } else {
                    (view.drawable as? AnimatedImageDrawable)?.let {
                        if (!it.isRunning) it.start()
                    }
                }
            }
        )
    } else {
        Image(
            painter = painterResource(id = fallbackDrawableId),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    }
}

private fun loadAndStartGif(view: ImageView, @RawRes gifResId: Int) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        try {
            val source = ImageDecoder.createSource(view.context.resources, gifResId)
            val drawable = ImageDecoder.decodeDrawable(source)
            view.setImageDrawable(drawable)
            if (drawable is AnimatedImageDrawable) {
                drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                drawable.start()
            }
        } catch (_: Exception) {
        }
    }
}
