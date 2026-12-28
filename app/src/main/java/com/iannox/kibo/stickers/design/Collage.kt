package com.iannox.kibo.stickers.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.net.Uri
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.keyboard.Format
import com.iannox.kibo.stickers.StickerProjects
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/** A few pictures side by side, or one after the other, that a sticker is made of as if they were one. It has a file of its own, to be changed later. */
internal data class Collage(
    val cells: List<Cell>,
    val grid: Grid = Grid.of(cells.size).firstOrNull() ?: Grid(listOf(cells.size)),
    val format: Format = Format.SQUARE,
    /** Between a picture and the next, around them all and of their corners: hundredths of the longer side, but for the last. */
    val gapPct: Int = 2,
    val edgePct: Int = 2,
    /** Of the shorter side of each: at 50 a square one is round. */
    val roundPct: Int = 0,
    /** What is seen between them; 0 for nothing. */
    val color: Int = 0xFFFFFFFF.toInt(),
    /** Of each picture; null for one as large as its place. */
    val shape: StickerCut.FrameShape? = null,
    /** Around each, of the shorter side of its place. */
    val borderPct: Int = 0,
    val borderColor: Int = 0xFFFFFFFF.toInt(),
    /** Whether each has the whole place to itself, for its [Cell.lastsMs], and no [grid]. */
    val inTurn: Boolean = false
) {
    /** How a picture gives its place to the next one. */
    enum class Passage(val label: Int) {
        CUT(R.string.passage_cut),
        FADE(R.string.passage_fade),
        SLIDE(R.string.passage_slide),
        ZOOM(R.string.passage_zoom)
    }

    enum class Format(val label: Int, val width: Int, val height: Int) {
        SQUARE(R.string.collage_square, SIDE_PX, SIDE_PX),
        TALL(R.string.collage_tall, SIDE_PX * 3 / 4, SIDE_PX),
        WIDE(R.string.collage_wide, SIDE_PX, SIDE_PX * 3 / 4)
    }

    /** Where a picture goes, in pixels. */
    data class Place(val left: Float, val top: Float, val width: Float, val height: Float) {
        fun has(x: Float, y: Float) = x >= left && x < left + width && y >= top && y < top + height
    }

    /** Rows of as many pictures as [counts] tells, or columns. The fewer they are in one, the larger. */
    data class Grid(val counts: List<Int>, val areColumns: Boolean = false) {
        fun places(width: Float, height: Float, edge: Float, gap: Float): List<Place> {
            val along = if (areColumns) width else height
            val across = if (areColumns) height else width
            val room = along - 2 * edge - gap * (counts.size - 1)
            val shares = counts.sumOf { 1.0 / it }.toFloat()
            var at = edge
            return counts.flatMap { count ->
                val thick = room / count / shares
                val long = (across - 2 * edge - gap * (count - 1)) / count
                val start = at
                at += thick + gap
                List(count) { i ->
                    val from = edge + i * (long + gap)
                    if (areColumns) Place(start, from, thick, long) else Place(from, start, long, thick)
                }
            }
        }

        companion object {
            private fun rows(vararg counts: Int) = Grid(counts.toList())
            private fun columns(vararg counts: Int) = Grid(counts.toList(), areColumns = true)

            private val ALL = listOf(
                rows(2), columns(2),
                rows(1, 2), columns(1, 2), rows(2, 1), columns(2, 1), rows(3), columns(3),
                rows(2, 2), rows(1, 3), columns(1, 3), rows(3, 1), columns(3, 1), rows(1, 2, 1), rows(4), columns(4),
                rows(2, 3), rows(3, 2), columns(2, 3), columns(3, 2), rows(1, 4), columns(1, 4), rows(1, 2, 2), rows(2, 1, 2),
                rows(3, 3), rows(2, 2, 2), rows(1, 2, 3), columns(1, 2, 3), rows(3, 2, 1), rows(2, 4), rows(1, 5), columns(1, 5)
            )

            /** Those for [pictures] of them. */
            fun of(pictures: Int) = ALL.filter { it.counts.sum() == pictures }
        }
    }

    /** What is seen of [picture], which fills its place: [zoom] times larger than it takes, from one edge, 0, to the other, 1. */
    data class Cell(
        val picture: LayerPicture,
        val x: Float = 0.5f,
        val y: Float = 0.5f,
        val zoom: Float = 1f,
        /** A file with that of the part of a video [picture] is, if it has one. */
        val sound: ByteArray? = null,
        val isHeard: Boolean = false,
        /** Null once it can no longer be read, and another part of it taken. */
        val source: Source? = null,
        /** How long it is there if they are shown in turn, with the [passage] to the next one that ends it. */
        val lastsMs: Int = STILL_MS,
        val passage: Passage = Passage.FADE,
        val passageMs: Int = 400
    ) {
        /** How far the [passage] is, [leftMs] before the next one is alone: from 0, not begun, to 1. */
        fun passedAt(leftMs: Int): Float {
            val length = minOf(passageMs, lastsMs)
            return if (passage == Passage.CUT || leftMs >= length) 0f else 1 - leftMs / length.toFloat()
        }

        class Source(val video: Uri, val clip: StickerClip)

        fun scale(place: Place, width: Int, height: Int) = maxOf(place.width / width, place.height / height) * zoom

        /** Dragged by [dx] and [dy], and made [scale] times larger, in a [place] for a picture of that size. */
        fun moved(place: Place, width: Int, height: Int, dx: Float, dy: Float, scale: Float): Cell {
            val shown = scale(place, width, height)
            fun moved(at: Float, by: Float, hidden: Float) = if (hidden < 1) at else (at - by / hidden).coerceIn(0f, 1f)
            return copy(
                x = moved(x, dx, width * shown - place.width),
                y = moved(y, dy, height * shown - place.height),
                zoom = (zoom * scale).coerceIn(1f, MAX_ZOOM)
            )
        }
    }

    val width get() = format.width
    val height get() = format.height

    /** Side by side, the others start over until the longest one ends; 0 if none moves. */
    val durationMs get() = if (inTurn) ends.last() else cells.maxOf { it.picture.durationMs }

    /** When each is over, if they are shown in turn. */
    private val ends by lazy { cells.runningFold(0) { end, cell -> end + cell.lastsMs }.drop(1) }

    fun sceneAt(ms: Int) = ends.indexOfFirst { ms < it }.let { if (it < 0) cells.lastIndex else it }

    /** The most the [i]th can last for all of them to fit in a sticker. */
    fun longestMs(i: Int) = (StickerClip.MAX_MS - ends.last() + cells[i].lastsMs).coerceAtLeast(MIN_SCENE_MS)

    /** Those that are heard: one at most, unless they are shown in turn. */
    val heard get() = cells.filter { it.isHeard && it.sound != null }

    fun hearing(i: Int) = copy(cells = cells.mapIndexed { at, cell -> cell.copy(isHeard = at == i) })

    /** The same pictures the other way: as many of them are heard as can be. */
    fun shown(inTurn: Boolean): Collage {
        val shown = copy(inTurn = inTurn)
        return if (inTurn) shown.copy(cells = cells.map { it.copy(isHeard = true) }) else shown.hearing(cells.indexOfFirst { it.sound != null })
    }

    private val slots by lazy {
        val edge = SIDE_PX * edgePct / 100f
        if (inTurn) List(cells.size) { Place(edge, edge, width - 2 * edge, height - 2 * edge) }
        else grid.places(width.toFloat(), height.toFloat(), edge, SIDE_PX * gapPct / 100f)
    }

    /** What the pictures fill, inside their borders. */
    val places by lazy {
        slots.map { slot ->
            val border = borderIn(slot)
            val side = minOf(slot.width, slot.height)
            val wide = if (shape == null) slot.width else side
            val tall = if (shape == null) slot.height else side
            Place(slot.left + (slot.width - wide) / 2 + border, slot.top + (slot.height - tall) / 2 + border, wide - 2 * border, tall - 2 * border)
        }
    }

    /** Whether [roundPct] is of any use. */
    val hasCorners get() = shape == null || shape == StickerCut.FrameShape.SQUARE

    private fun borderIn(slot: Place) = minOf(slot.width, slot.height) * borderPct / 100

    /** Which picture is there, of those side by side; -1 for none. */
    fun cellAt(x: Float, y: Float) = slots.indexOfFirst { it.has(x, y) }

    fun moved(i: Int, dx: Float, dy: Float, scale: Float) =
        with(i) { moved(places[i], picture.width, picture.height, dx, dy, scale) }

    fun with(i: Int, change: Cell.() -> Cell) = copy(cells = cells.mapIndexed { at, cell -> if (at == i) cell.change() else cell })

    fun swapped(i: Int, j: Int) = copy(cells = cells.mapIndexed { at, cell ->
        when (at) {
            i -> cells[j]
            j -> cells[i]
            else -> cell
        }
    })

    /** Only the picture of number [alone], if there is one. */
    fun draw(canvas: Canvas, ms: Int, alone: Int = -1) {
        if (color != 0) canvas.drawColor(color)
        when {
            alone >= 0 -> drawCell(canvas, alone, ms)
            inTurn -> drawScene(canvas, ms)
            else -> for (i in cells.indices) drawCell(canvas, i, ms)
        }
    }

    private fun drawScene(canvas: Canvas, ms: Int) {
        val i = sceneAt(ms)
        val cell = cells[i]
        val leftMs = ends[i] - ms
        val passed = cell.passedAt(leftMs)
        fun drawThis() = drawCell(canvas, i, cell.lastsMs - leftMs)
        // Slow at both ends.
        val gone = passed * passed * (3 - 2 * passed)
        fun drawNext() = drawCell(canvas, (i + 1) % cells.size, 0)
        when {
            passed == 0f -> drawThis()
            cell.passage == Passage.SLIDE -> {
                canvas.save()
                canvas.translate(-gone * width, 0f)
                drawThis()
                canvas.translate(width.toFloat(), 0f)
                drawNext()
                canvas.restore()
            }
            else -> {
                // The two add up to a whole one: each over the other, what is behind would show through halfway.
                val whole = canvas.saveLayer(null, null)
                canvas.saveLayerAlpha(null, ((1 - gone) * 255).roundToInt())
                if (cell.passage == Passage.ZOOM) canvas.zoom(1 + 0.4f * gone)
                drawThis()
                canvas.restore()
                canvas.saveLayer(null, Paint().apply {
                    alpha = (gone * 255).roundToInt()
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
                })
                if (cell.passage == Passage.ZOOM) canvas.zoom(0.6f + 0.4f * gone)
                drawNext()
                canvas.restoreToCount(whole)
            }
        }
    }

    private fun Canvas.zoom(scale: Float) = scale(scale, scale, this@Collage.width / 2f, this@Collage.height / 2f)

    private fun drawCell(canvas: Canvas, i: Int, ms: Int) {
        val cell = cells[i]
        val place = places[i]
        val outline = outline(place)
        if (borderPct > 0) canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = 2 * borderIn(slots[i])
            // Square corners stay so, but the points of a star would go far.
            strokeJoin = if (hasCorners) Paint.Join.MITER else Paint.Join.ROUND
        })
        val picture = cell.picture.at(ms)
        val scale = cell.scale(place, picture.width, picture.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(
                    place.left + (place.width - picture.width * scale) * cell.x,
                    place.top + (place.height - picture.height * scale) * cell.y
                )
            })
        }
        canvas.drawPath(outline, paint)
    }

    private fun outline(place: Place): Path {
        if (shape != null && !hasCorners) {
            val side = place.width.toInt().coerceAtLeast(1)
            return StickerCut.Frame(shape).path(side, side).apply { offset(place.left, place.top) }
        }
        val round = minOf(place.width, place.height) * roundPct / 100
        return Path().apply {
            addRoundRect(place.left, place.top, place.left + place.width, place.top + place.height, round, round, Path.Direction.CW)
        }
    }

    /** As one picture. Not for the main thread. */
    fun picture(): MovingPicture {
        if (durationMs > 0) return MovingPicture.of(width, height, durationMs) { canvas, ms -> draw(canvas, ms) }
        return MovingPicture.of(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it), 0) })
    }

    fun write(to: OutputStream) {
        val looks = JSONObject()
            .put("counts", JSONArray(grid.counts)).put("areColumns", grid.areColumns).put("format", format.name)
            .put("gapPct", gapPct).put("edgePct", edgePct).put("roundPct", roundPct).put("color", color)
            .put("shape", shape?.name).put("borderPct", borderPct).put("borderColor", borderColor).put("inTurn", inTurn)
            .put("cells", JSONArray(cells.map {
                JSONObject().put("x", it.x).put("y", it.y).put("zoom", it.zoom).put("hasSound", it.sound != null).put("isHeard", it.isHeard)
                    .put("lastsMs", it.lastsMs).put("passage", it.passage.name).put("passageMs", it.passageMs)
            }))
        DataOutputStream(to).run {
            writeUTF(looks.toString())
            for (cell in cells) for (file in listOfNotNull(cell.picture.file, cell.sound)) {
                writeInt(file.size)
                write(file)
            }
            flush()
        }
    }

    /** Leaves it where a sticker can be made of it. Not for the main thread. */
    fun keep(context: Context): Uri {
        val folder = File(context.cacheDir, FOLDER)
        val old = System.currentTimeMillis() - KEPT_MS
        folder.listFiles { file -> file.lastModified() < old }?.forEach { it.delete() }
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("No folder")
        val file = File(folder, "${System.nanoTime()}.$ENDING")
        file.outputStream().buffered().use(::write)
        return Uri.fromFile(file)
    }

    companion object {
        const val SIDE_PX = 1024
        const val MAX_ZOOM = 5f
        const val ENDING = "collage"
        private const val FOLDER = "collages"
        private const val KEPT_MS = 60 * 60 * 1000L
        /** How many pictures it can be of. */
        val SIZES = 2..6
        /** The same, shown in turn. */
        val SCENES = 2..10
        const val MIN_SCENE_MS = 300
        val PASSAGES_MS = 100..2_000
        /** How long a picture that does not move is there. */
        private const val STILL_MS = 1_500

        /** Each for as long as it lasts, or all shorter for them to fit in a sticker. The last one just ends, for the sticker to stop there when it does not start over. */
        fun timed(cells: List<Cell>): List<Cell> {
            val wanted = cells.map { if (it.picture.durationMs > 0) minOf(it.picture.durationMs, StickerClip.MAX_MS) else STILL_MS }
            val share = minOf(1f, StickerClip.MAX_MS / wanted.sum().toFloat())
            return cells.mapIndexed { i, cell ->
                cell.copy(
                    lastsMs = ((wanted[i] * share).toInt() / 100 * 100).coerceAtLeast(MIN_SCENE_MS),
                    passage = if (i == cells.lastIndex) Passage.CUT else Passage.FADE
                )
            }
        }

        fun read(from: InputStream): Collage = DataInputStream(from).run {
            val looks = JSONObject(readUTF())
            val cells = looks.getJSONArray("cells")
            val counts = looks.getJSONArray("counts")
            fun readFile() = ByteArray(readInt()).also(::readFully)
            Collage(
                List(cells.length()) {
                    val cell = cells.getJSONObject(it)
                    Cell(
                        LayerPicture(readFile()),
                        cell.getDouble("x").toFloat(), cell.getDouble("y").toFloat(), cell.getDouble("zoom").toFloat(),
                        // Neither these nor the shapes were there in 0.69.0.
                        if (cell.optBoolean("hasSound")) readFile() else null, cell.optBoolean("isHeard"),
                        // Until 0.70.0 they were never shown in turn.
                        lastsMs = cell.optInt("lastsMs", STILL_MS), passage = Passage.valueOf(cell.optString("passage", Passage.FADE.name)),
                        passageMs = cell.optInt("passageMs", 400)
                    )
                },
                Grid(List(counts.length(), counts::getInt), looks.getBoolean("areColumns")), Format.valueOf(looks.getString("format")),
                looks.getInt("gapPct"), looks.getInt("edgePct"), looks.getInt("roundPct"), looks.getInt("color"),
                if (looks.has("shape")) StickerCut.FrameShape.valueOf(looks.getString("shape")) else null,
                looks.optInt("borderPct"), looks.optInt("borderColor", 0xFFFFFFFF.toInt()), looks.optBoolean("inTurn")
            )
        }

        /** What [keep] or [StickerProjects] has there; null for any other picture. Not for the main thread. */
        fun open(context: Context, picture: Uri): Collage? {
            if (!isOne(context, picture)) return null
            val file = context.contentResolver.openInputStream(picture) ?: throw IOException("No longer there")
            // A broken picture has to be found here, not as the screen draws it.
            return file.buffered().use(::read).also { one -> one.cells.forEach { it.picture.at(0) } }
        }

        /** Only of Kibo's own files: no other app has a say in what is in one. */
        fun isOne(context: Context, picture: Uri) = picture.lastPathSegment.orEmpty().endsWith(".$ENDING") &&
            (picture.scheme == "file" || KiboClipboardProvider.isFrom(context, picture))
    }
}
