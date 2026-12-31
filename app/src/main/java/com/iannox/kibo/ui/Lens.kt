package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.content.res.Resources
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
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** A background that the glass over it bends. */
internal interface Bendable {
    /** How it looks through glass this much frosted, placed as in its view; null while there is nothing to bend. */
    fun picture(frostPct: Int): Shader?

    /** Where in that picture the view starts, for one that is larger and moves under it. */
    val pageX: Float get() = 0f
    val pageY: Float get() = 0f
}

/** What [draw] makes in [width] by [height], kept [smaller] times as small. */
internal class SmallPicture(val width: Int, val height: Int, private val smaller: Int, draw: (Canvas) -> Unit) {
    val bitmap: Bitmap = Bitmap.createBitmap(width / smaller + 1, height / smaller + 1, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap).also { it.scale(bitmap.width / width.toFloat(), bitmap.height / height.toFloat()) }

    // Kept, for one that is drawn again at each frame.
    private val pixels by lazy { IntArray(bitmap.width * bitmap.height) }
    private val soft by lazy { Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888) }
    private var frosted: Pair<Int, Shader>? = null

    init {
        draw(canvas)
    }

    /** Has it show something else, which [draw] fills it with. */
    fun redraw(draw: (Canvas) -> Unit) {
        frosted = null
        draw(canvas)
    }

    /** Has it back at its size, blurred as by glass this much frosted. */
    fun shader(frostPct: Int): Shader {
        frosted?.let { (pct, shader) -> if (pct == frostPct) return shader }
        // Low values are where the eye tells one from another.
        val reach = FROST_DP * Resources.getSystem().displayMetrics.density * (frostPct / 100f).pow(1.5f) / smaller
        return shaderOf(blurred(reach.roundToInt())).also { frosted = frostPct to it }
    }

    private fun blurred(reach: Int): Bitmap {
        if (reach == 0) return bitmap
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        blur(pixels, bitmap.width, reach)
        return soft.apply { setPixels(pixels, 0, width, 0, 0, width, height) }
    }

    // What floats over the keyboard may stick out of it, and has to show something there.
    private fun shaderOf(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
        setLocalMatrix(Matrix().apply { setScale(width / bitmap.width.toFloat(), height / bitmap.height.toFloat()) })
        // A lens does not go by what its paint says of it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }

    private companion object {
        const val FROST_DP = 14
    }
}

/** Makes each of the opaque [pixels], in rows of [wide], the mean of those up to [reach] away. Three times, for no squares to show. */
internal fun blur(pixels: IntArray, wide: Int, reach: Int) {
    val tall = pixels.size / wide
    val line = IntArray(maxOf(wide, tall))
    repeat(3) {
        for (y in 0 until tall) blurLine(pixels, from = y * wide, step = 1, line, wide, reach)
        for (x in 0 until wide) blurLine(pixels, from = x, step = wide, line, tall, reach)
    }
}

/** The [count] pixels one [step] apart; [line] has room for them. */
private fun blurLine(pixels: IntArray, from: Int, step: Int, line: IntArray, count: Int, reach: Int) {
    for (i in 0 until count) line[i] = pixels[from + i * step]
    var red = 0
    var green = 0
    var blue = 0
    // Past its ends a line goes on as it ends.
    for (i in -reach..reach) {
        val color = line[i.coerceIn(0, count - 1)]
        red += color shr 16 and 0xFF
        green += color shr 8 and 0xFF
        blue += color and 0xFF
    }
    val size = reach * 2 + 1
    val half = size / 2
    for (i in 0 until count) {
        pixels[from + i * step] = 0xFF shl 24 or ((red + half) / size shl 16) or ((green + half) / size shl 8) or (blue + half) / size
        val next = line[minOf(i + reach + 1, count - 1)]
        val last = line[maxOf(i - reach, 0)]
        red += (next shr 16 and 0xFF) - (last shr 16 and 0xFF)
        green += (next shr 8 and 0xFF) - (last shr 8 and 0xFF)
        blue += (next and 0xFF) - (last and 0xFF)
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
    fun over(picture: Shader, x: Float, y: Float, face: RectF, radius: Float, rim: Float, bend: Float, tint: Int, shine: Float, turn: Float): Shader {
        shader.setInputShader("page", picture)
        shader.setFloatUniform("place", x, y)
        shader.setFloatUniform("middle", face.centerX(), face.centerY())
        shader.setFloatUniform("reach", face.width() / 2, face.height() / 2)
        shader.setFloatUniform("radius", minOf(radius, face.width() / 2, face.height() / 2))
        shader.setFloatUniform("rim", rim)
        shader.setFloatUniform("bend", rim * bend * 1.8f)
        val light = Math.toRadians(LIGHT_FROM + turn)
        shader.setFloatUniform("light", cos(light).toFloat(), sin(light).toFloat())
        shader.setFloatUniform("shine", shine)
        shader.setColorUniform("tint", tint)
        return shader
    }

    /** Down from the top left, a little steeper than halfway. */
    private const val LIGHT_FROM = 53.0

    // Colors are bent each a little more than the other, as by a prism, and the tint is thinner along the edge.
    private const val GLASS = """
        uniform shader page;
        uniform float2 place;
        uniform float2 middle;
        uniform float2 reach;
        uniform float radius;
        uniform float rim;
        uniform float bend;
        uniform float2 light;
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
            float2 off = way * (1.0 - sqrt(1.0 - near * near)) * bend;
            half3 color = half3(page.eval(seen - off * 1.15).r, page.eval(seen - off).g, page.eval(seen - off * 0.85).b);
            half grey = dot(color, half3(0.2126, 0.7152, 0.0722));
            color = clamp(mix(half3(grey), color, 1.0 + 0.5 * near), 0.0, 1.0);
            color = mix(color, tint.rgb, tint.a * (1.0 - 0.6 * near * near));
            // In on one side, and out of the other.
            float lit = dot(way, light);
            return half4(mix(color, half3(1.0), shine * lit * lit * near * near * near), 1.0);
        }
    """
}

/** The view a drawable is in, on its own or with others. */
internal fun holderOf(drawable: Drawable): View? {
    var holder = drawable.callback
    while (holder is Drawable) holder = holder.callback
    return holder as? View
}

/** Where a drawable is over a [Bendable] page. */
internal class PlaceOnPage {
    var x = 0f
        private set
    var y = 0f
        private set
    var floor: View? = null
        private set
    val isFloating get() = floor != null

    /** For what is in a window of its own, at [x], [y] over the [floor] whose background it lets see. */
    fun floatOver(floor: View, x: Float, y: Float) {
        this.floor = floor
        this.x = x
        this.y = y
    }

    /** The page [drawable] is over, or null if there is none. */
    fun find(drawable: Drawable): Bendable? {
        floor?.let { return it.background as? Bendable }
        val holder = holderOf(drawable) ?: return null
        var view = holder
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
