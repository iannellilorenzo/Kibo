package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.View
import android.widget.AbsListView
import android.widget.HorizontalScrollView
import android.widget.ScrollView

/** A background that the glass over it bends. */
internal interface Bendable {
    /** How it looks, placed as in its view; null while there is nothing to bend. */
    val picture: Shader?
}

/** What [draw] makes in [width] by [height], kept [smaller] times as small. */
internal class SmallPicture(width: Int, height: Int, smaller: Int, draw: (Canvas) -> Unit) {
    val bitmap: Bitmap = Bitmap.createBitmap(width / smaller + 1, height / smaller + 1, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.scale(it.width / width.toFloat(), it.height / height.toFloat())
        draw(canvas)
    }

    /** Has it back at its size. */
    val shader: Shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply { setScale(width / bitmap.width.toFloat(), height / bitmap.height.toFloat()) })
        // A lens does not go by what its paint says of it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
}

/**
 * What is behind a box, as seen through thick glass: as it is in the middle, and drawn in from further inside along the edge,
 * where the glass is round and catches the light.
 */
@SuppressLint("NewApi") // Only used from Android 13 on.
internal object Lens {
    // One for all boxes: what is recorded keeps the values it was drawn with. It holds on to the last picture, which is a small one.
    private val shader by lazy { RuntimeShader(GLASS) }

    /** The [picture] through a [face] with these corners, in a view that is [x], [y] from where it starts. To draw with before the next. */
    fun over(picture: Shader, x: Float, y: Float, face: RectF, radius: Float, rim: Float, tint: Int, shine: Float): Shader {
        shader.setInputShader("page", picture)
        shader.setFloatUniform("place", x, y)
        shader.setFloatUniform("middle", face.centerX(), face.centerY())
        shader.setFloatUniform("reach", face.width() / 2, face.height() / 2)
        shader.setFloatUniform("radius", minOf(radius, face.width() / 2, face.height() / 2))
        shader.setFloatUniform("rim", rim)
        shader.setFloatUniform("shine", shine)
        shader.setColorUniform("tint", tint)
        return shader
    }

    // Colors are bent each a little more than the other, as by a prism, and the tint is thinner along the edge.
    private const val GLASS = """
        uniform shader page;
        uniform float2 place;
        uniform float2 middle;
        uniform float2 reach;
        uniform float radius;
        uniform float rim;
        uniform float shine;
        layout(color) uniform half4 tint;

        half4 main(float2 at) {
            float2 from = at - middle;
            float2 corner = abs(from) - reach + radius;
            float2 past = max(corner, 0.0);
            float edge = length(past) + min(max(corner.x, corner.y), 0.0) - radius;
            float near = clamp(1.0 + edge / rim, 0.0, 1.0);
            float2 way = corner.x > 0.0 && corner.y > 0.0 ? past / max(length(past), 0.001)
                : corner.x > corner.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
            way *= sign(from);
            float2 seen = at + place;
            float2 bend = way * (1.0 - sqrt(1.0 - near * near)) * rim * 1.8;
            half3 color = half3(page.eval(seen - bend * 1.15).r, page.eval(seen - bend).g, page.eval(seen - bend * 0.85).b);
            half grey = dot(color, half3(0.2126, 0.7152, 0.0722));
            color = clamp(mix(half3(grey), color, 1.0 + 0.5 * near), 0.0, 1.0);
            color = mix(color, tint.rgb, tint.a * (1.0 - 0.6 * near * near));
            // From the top left, and out of the other side.
            float light = dot(way, float2(0.6, 0.8));
            return half4(mix(color, half3(1.0), shine * light * light * near * near * near), 1.0);
        }
    """
}

/** Where a drawable is over a [Bendable] page. */
internal class PlaceOnPage {
    var x = 0f
        private set
    var y = 0f
        private set

    /** The page [drawable] is over, or null if there is none. */
    fun find(drawable: Drawable): Bendable? {
        var holder = drawable.callback
        while (holder is Drawable) holder = holder.callback
        var view = holder as? View ?: return null
        x = 0f
        y = 0f
        while (true) {
            val background = view.background.let { if (it is LayerDrawable) it.getDrawable(it.numberOfLayers - 1) else it }
            if (background is Bendable) return background
            // Views are not drawn again as they scroll, and would keep what was behind them before.
            if (view !== holder && (view is ScrollView || view is HorizontalScrollView || view is AbsListView)) return null
            x += view.left
            y += view.top
            view = view.parent as? View ?: return null
        }
    }
}
