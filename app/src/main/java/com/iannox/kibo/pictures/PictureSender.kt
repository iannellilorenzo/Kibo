package com.iannox.kibo.pictures

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.words.WordLists
import java.io.File

/** Hands pictures and stickers over to the app written in. False when it takes none: the panel tells on what was tapped. */
internal class PictureSender(private val context: Context, private val field: () -> EditorInfo?) {
    /** The kinds the field takes. */
    val taken: List<String> get() = field()?.contentMimeTypes?.toList().orEmpty()

    fun pasteCopied(ic: InputConnection, fileName: String): Boolean {
        val file = File(KiboClipboardProvider.getImagesDir(context), fileName)
        if (!file.exists()) return false
        return send(ic, KiboClipboardProvider.getUriForFile(context, file), "Kibo Clipboard Image", "image/png")
    }

    fun sendCode(ic: InputConnection, name: String) =
        send(ic, KiboClipboardProvider.getUriForCode(context, File(name)), "QR", "image/png")

    fun sendSticker(ic: InputConnection, name: String): Boolean {
        val accepted = taken
        val sound = Stickers.soundToSend(context, name)
        if (sound != null && !Stickers.takesVideo(accepted) && share(sound)) {
            Stickers.recordUse(context, name)
            return true
        }
        val (file, kind) = Stickers.toSend(context, name, accepted) ?: return false
        return send(ic, KiboClipboardProvider.getUriForSticker(context, file), "Kibo Sticker", kind)
    }

    /**
     * Written only to find the [sticker], the word would be left behind: true once it is gone. In a
     * longer text it is part of it, unless a colon asked for the sticker.
     */
    fun dropCallingWord(ic: InputConnection, sticker: String): Boolean {
        val before = ic.getTextBeforeCursor(WordLists.MAX_LENGTH + 2, 0)?.toString() ?: return false
        val asked = StickerWords.askedAtEnd(context, before)
        if (asked != null) {
            ic.deleteSurroundingText(asked.length + 1, 0)
            return true
        }
        if (!SuggestionSettings.STICKER_REPLACES_WORD.get(context)) return false
        if (!ic.getTextAfterCursor(1, 0).isNullOrEmpty() || !StickerWords.isOnly(context, sticker, before)) return false
        ic.deleteSurroundingText(before.length, 0)
        return true
    }

    /** Most apps take no video from a keyboard, but nearly all do from their sharing screen. */
    private fun share(video: File): Boolean {
        val app = field()?.packageName
        // Kibo itself would make another sticker of it.
        if (app == null || app == context.packageName) return false
        val uri = KiboClipboardProvider.getUriForSticker(context, video)
        val send = Intent(Intent.ACTION_SEND).setType(Stickers.VIDEO).putExtra(Intent.EXTRA_STREAM, uri).setPackage(app)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The right to read it is passed on only for what is in the clip.
        send.clipData = ClipData.newRawUri(null, uri)
        return try {
            context.startActivity(send)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            // Only some may share with it.
            false
        }
    }

    private fun send(ic: InputConnection, picture: Uri, label: String, kind: String): Boolean {
        val info = InputContentInfo(picture, ClipDescription(label, arrayOf(kind)), null)
        return ic.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
    }
}
