package com.iannox.kibo.settings

import com.iannox.kibo.DictionaryEngine
import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.LearningEngine
import com.iannox.kibo.clipboard.ClipFolder
import com.iannox.kibo.clipboard.ClipFolders
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.fonts.FontFace
import com.iannox.kibo.fonts.FontReader
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.keyboard.ToolbarConfig
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.LearnedWord
import com.iannox.kibo.learning.LearnedWords
import com.iannox.kibo.learning.SwipeTrust
import com.iannox.kibo.learning.TrustStore
import com.iannox.kibo.media.writeWhole
import com.iannox.kibo.prefs.BoolSetting
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.themes.OwnTheme
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.words.ImportedDictionaries
import com.iannox.kibo.words.Languages
import com.iannox.kibo.words.PersonalWords
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A whole backup written on one phone and read on another, which may have words and settings of its own. */
class BackupRestoreTest {

    @get:Rule
    val files = TemporaryFolder()

    private lateinit var context: FakeContext
    private val dictionaries = FakeDictionaries()
    private val learning = FakeLearning()

    /** Reads every binary dictionary but the ones that say they are bad. */
    private class FakeDictionaries : DictionaryEngine {
        override fun safeBeginLoad() = Unit
        override fun safeMergeDictionary(dictText: String, langMask: Int) = 1
        override fun safeMergeVocabulary(words: ByteArray, langMask: Int) = 1
        override fun safeMergePairs(pairs: ByteArray, langMask: Int) = 1
        override fun safeMergeNextWords(nextWords: ByteArray, langMask: Int) = 1
        override fun safeMergeBinaryDictionary(dictBytes: ByteArray, langMask: Int) = 1
        override fun safeCountBinaryDictionary(dictBytes: ByteArray) = if ("bad" in String(dictBytes)) -1 else dictBytes.size
    }

    private class FakeLearning : LearningEngine {
        var blocked = emptyList<String>()

        override fun safeLearnableWord(word: String) = word
        override fun safeLearnWord(word: String, boost: Int) = Unit
        override fun safeAddPersonalWord(word: String, langMask: Int) = Unit
        override fun safeIsInDictionary(word: String) = false
        override fun safeUnlearnWord(word: String, boost: Int) = Unit
        override fun safeRecordWordHistory(prevWord: String, word: String, delta: Int) = Unit
        override fun safeSetBlockedWords(words: Collection<String>) {
            blocked = words.toList()
        }
    }

    @Before
    fun setUp() = newPhone()

    private fun newPhone() {
        context = FakeContext(files.newFolder())
        // Parsed once per process: without this it would outlive the phone it was read on.
        LearnedVocabulary.forgetAll(context)
    }

    private fun export() = SettingsBackup.export(context, Part.entries.toSet())

    private fun import(json: String, leftOut: Map<Part, Set<String>> = emptyMap()) =
        SettingsBackup.import(context, json, dictionaries, learning, leftOut = leftOut, keepSticker = ::keepSticker) { "bad" !in String(it) }

    private fun keepSticker(bytes: ByteArray) = "came${bytes.size}.webp".also { File(Stickers.folder(context), it).writeBytes(bytes) }

    private fun locked(backup: String, key: BackupLock.Key) = ByteArrayOutputStream().also { BackupLock.lock(backup, key).writeTo(it) }.toString()

    private fun importDictionary(name: String, content: ByteArray, languages: Set<String> = setOf("IT")) =
        ImportedDictionaries.import(context, content, name, languages, dictionaries)!!

    private fun dictionaryFiles() = ImportedDictionaries.list(context).associate {
        it.displayName to File(ImportedDictionaries.dir(context), it.fileName).readBytes()
    }

    private fun learn(vararg words: String) = words.forEach { LearnedWords.record(context, it, 250, learning) }

    private fun language(code: String) = FakePreferences.edit().putString("active_language_code", code).apply()

    @Test
    fun aBackupBringsEverythingToAnotherPhone() {
        KeyboardSettings.KEY_BORDERS.set(context, true)
        KeyboardSettings.KEY_GAP_DP.set(context, 10)
        SettingsGroup.TYPING.setLocked(context, true)
        KeyboardSettings.setSwipeUpChoice(context, 'e', 'è')
        CustomLayouts.assignLetter(context, "IT", 0, 'p')
        ToolbarConfig.save(context, ToolbarConfig.items(context).onEach { it.enabled = it.tool.id == "undo" })
        PersonalWords.addOrUpdate(context, "Kibo", setOf("IT"), "kb")
        val dict = importDictionary("mine.txt", "ciao\nsole".toByteArray(), setOf("IT", "ES"))
        ImportedDictionaries.toggle(context, dict.id)
        learn("ciao", "ciao")
        val backup = export()

        newPhone()
        ThemeSettings.THEME_MODE.set(context, ThemeSettings.THEME_LIGHT)
        assertEquals(SettingsBackup.Result(6, 1, 1, 1), import(backup))

        assertTrue(KeyboardSettings.KEY_BORDERS.get(context))
        assertEquals(10, KeyboardSettings.KEY_GAP_DP.get(context))
        assertEquals("left out of the backup, so reset", ThemeSettings.THEME_DYNAMIC, ThemeSettings.THEME_MODE.get(context))
        assertTrue(SettingsGroup.TYPING.isLocked(context))
        assertEquals(mapOf('e' to 'è'), KeyboardSettings.getSwipeUpChoices(context))
        assertEquals("pwertyuioq", CustomLayouts.letterRows(context, "IT").first())
        assertEquals(listOf("undo"), ToolbarConfig.visibleTools(context).map { it.id })
        assertEquals("Kibo", PersonalWords.matchShortcut(context, "KB", listOf("EN", "IT"))?.word)
        assertNull(PersonalWords.matchShortcut(context, "kb", listOf("EN")))
        val imported = ImportedDictionaries.list(context).single()
        assertEquals(listOf("mine.txt", 2, false, setOf("IT", "ES")), imported.run { listOf(displayName, wordCount, enabled, languages) })
        assertEquals(LearnedWord(900, setOf("IT")), LearnedWords.words(context)["ciao"])

        assertEquals("nor tells it did", SettingsBackup.Result(6, 0, 0, 1), import(backup))
        assertEquals("importing twice adds nothing", 1, ImportedDictionaries.list(context).size)
        assertEquals(1, PersonalWords.list(context).size)
    }

    private fun file(name: String) = File(context.filesDir, name)

    private fun picture(name: String, content: String) = file(name).apply { parentFile!!.mkdirs() }.writeText(content)

    @Test
    fun picturesComeBackUnderTheirNumbers() {
        OwnThemes.add(context, ThemeSlot.entries.first(), OwnTheme(0, "Mine", 1, 2, 3, 4, photo = 11))
        picture("theme_photos/11.jpg", "a photo")
        picture("theme_photos/12.jpg", "of no theme")
        picture("own_icons/21.png", "an icon")
        picture("own_icons/22.png", "a bad one")
        ScreenSettings.setOwnIcon(context, 21)
        val backup = export()
        assertTrue(Part.PICTURES in SettingsBackup.contentsOf(context, backup)!!.sizes)
        assertFalse(Part.PICTURES in SettingsBackup.contentsOf(context, SettingsBackup.export(context, emptySet()))!!.sizes)

        newPhone()
        picture("own_icons/20.png", "already here")
        assertEquals(2, import(backup)!!.pictures)
        assertEquals("a photo", file("theme_photos/11.jpg").readText())
        assertFalse(file("theme_photos/12.jpg").exists())
        assertEquals(listOf(20L, 21L), OwnIcon.all(context))
        assertEquals(21L, OwnIcon.current(context))
        assertEquals("importing twice adds nothing", 0, import(backup)!!.pictures)
    }

    @Test
    fun anIconCanStillBeChangedOnAnotherPhone() {
        picture("own_icons/21.png", "an icon")
        picture("own_icons/21.original", "its picture")
        picture("own_icons/21.placing", """{"zoom":2,"x":0.1,"y":0,"back":-1}""")
        picture("own_icons/22.png", "without")
        val backup = export()

        newPhone()
        assertEquals(2, import(backup)!!.pictures)
        val (original, placing) = OwnIcon.readDesign(context, 21)!!
        assertEquals("its picture", original.decodeToString())
        assertEquals(listOf(2, -1), listOf(placing.getInt("zoom"), placing.getInt("back")))
        assertNull(OwnIcon.readDesign(context, 22))
        assertEquals("only the icons are listed", listOf(21L, 22L), OwnIcon.all(context))
    }

    @Test
    fun fontsComeBackUnderTheirNumbers() {
        fun font(name: String) = FontFace.read(javaClass.getResourceAsStream("/fonts/$name")!!.readBytes()).single().toFile()
        val folder = file("key_fonts")
        for ((path, bytes) in mapOf("200/500" to font("500.ttf"), "201/variable" to font("variable.ttf"))) {
            File(folder, path).apply { parentFile!!.mkdirs() }.writeBytes(bytes)
        }
        File(folder, "200/name").writeText("Mine")
        File(folder, "201/name").writeText("Moving")
        val backup = export()
        assertTrue(Part.FONTS in SettingsBackup.contentsOf(context, backup)!!.sizes)

        val fonts = JSONObject(backup).getJSONArray(Part.FONTS.key)
        val kept = HashMap<Int, FontReader.Family>()
        assertEquals(2, FontsBackup.import(fonts) { number, font -> kept.put(number, font) == null })
        assertEquals(mapOf(200 to "Mine", 201 to "Moving"), kept.mapValues { it.value.name })
        assertEquals(listOf(false, true), kept.toSortedMap().values.map { it.files.isVariable })
        assertArrayEquals(font("500.ttf"), kept.getValue(200).files.files.single())
        fonts.getJSONObject(0).put("number", 2)
        assertEquals("a number of Android's fonts", 1, FontsBackup.import(fonts) { _, _ -> true })
    }

    @Test
    fun fontsTooLargeTogetherLeaveOutTheLargest() {
        for ((number, megabytes) in mapOf(200 to 10L, 201 to 4L, 202 to 5L)) {
            file("key_fonts/$number").mkdirs()
            RandomAccessFile(file("key_fonts/$number/500"), "rw").use { it.setLength(megabytes * 1024 * 1024) }
            file("key_fonts/$number/name").writeText("Font $number")
        }
        assertEquals(2, FontsBackup.export(context)!!.length())
        assertEquals(listOf("Font 200"), FontsBackup.withoutRoom(context))
    }

    @Test
    fun theSizesOfThePartsAreThoseOfTheFile() {
        assertEquals(0, SettingsBackup.sizeOf(context, Part.PICTURES))
        assertEquals(0, SettingsBackup.sizeOf(context, Part.PERSONAL_WORDS))
        picture("own_icons/21.png", "an icon".repeat(2000))
        PersonalWords.addOrUpdate(context, "Kibo")
        val told = Part.entries.sumOf { SettingsBackup.sizeOf(context, it) }
        assertEquals(export().length.toDouble(), told.toDouble(), 500.0)
    }

    @Test
    fun stickersComeAlongIfWanted() {
        File(Stickers.folder(context), "a.webp").writeText("a cat")
        File(Stickers.folder(context), "b.webp").writeText("a small dog")
        StickerWords.set(context, mapOf("a.webp" to listOf("miao")))
        assertFalse(Part.STICKERS in SettingsBackup.contentsOf(context, SettingsBackup.export(context, DEFAULT_BACKUP_CHOICES))!!.sizes)
        val backup = export()

        newPhone()
        File(Stickers.folder(context), "here.webp").writeText("a small dog")
        assertEquals("the other one was here", 1, import(backup)!!.stickers)
        val cat = Stickers.files(context).single { it.readText() == "a cat" }
        assertEquals(listOf("miao"), StickerWords.of(context, cat.name))
        assertEquals(0, import(backup)!!.stickers)
        val broken = JSONObject(backup).apply { getJSONObject(Part.STICKERS.key).put("zip", "?") }.toString()
        assertEquals("the rest comes in", 0, import(broken)!!.stickers)
    }

    @Test
    fun stickersTooLargeStayOut() {
        assertEquals(0, SettingsBackup.sizeOf(context, Part.STICKERS))
        RandomAccessFile(File(Stickers.folder(context), "a.webp"), "rw").use { it.setLength(17L * 1024 * 1024) }
        assertNull(StickersBackup.export(context))
    }

    @Test
    fun aFileTellsWhatIsInIt() {
        KeyboardSettings.KEY_GAP_DP.set(context, 10)
        PersonalWords.addOrUpdate(context, "Kibo")
        importDictionary("mine.txt", "ciao".toByteArray())
        learn("ciao", "sole")
        picture("own_icons/21.png", "an icon")
        picture("own_icons/22.png", "another")
        File(Stickers.folder(context), "a.webp").writeText("a cat")
        val contents = SettingsBackup.contentsOf(context, export())!!
        assertEquals(SettingsBackup.Result(1, 1, 1, 2, pictures = 2, stickers = 1), contents.counts)
        assertEquals(SettingsBackup.sizeOf(context, Part.PICTURES), contents.sizes[Part.PICTURES])
        assertEquals("all of it is here", SettingsBackup.Result(0), contents.new)
    }

    @Test
    fun aFileTellsWhatIsNotHereYet() {
        KeyboardSettings.KEY_GAP_DP.set(context, 10)
        PersonalWords.addOrUpdate(context, "Kibo")
        PersonalWords.addOrUpdate(context, "Lorem")
        importDictionary("mine.txt", "ciao".toByteArray())
        learn("ciao", "sole")
        pin("a note")
        pin("another")
        picture("own_icons/21.png", "an icon")
        picture("own_icons/22.png", "another")
        File(Stickers.folder(context), "a.webp").writeText("a cat")
        File(Stickers.folder(context), "b.webp").writeText("a dog")
        ClipboardHistory.chooseForBackup(context, ClipboardHistory.entries(context).map { it.id }.toSet())
        val backup = export()

        newPhone()
        assertEquals(SettingsBackup.contentsOf(context, backup)!!.run { counts.copy(settings = 1) }, SettingsBackup.contentsOf(context, backup)!!.new)
        KeyboardSettings.KEY_GAP_DP.set(context, 4)
        KeyboardSettings.KEY_BORDERS.set(context, !KeyboardSettings.KEY_BORDERS.default)
        KeyboardSettings.KEY_HINTS.set(context, KeyboardSettings.KEY_HINTS.default)
        PersonalWords.addOrUpdate(context, "Kibo")
        learn("sole")
        pin("a note")
        picture("own_icons/22.png", "another")
        File(Stickers.folder(context), "mine.webp").writeText("a dog")
        val new = SettingsBackup.contentsOf(context, backup)!!.new
        assertEquals("the borders would go back too", SettingsBackup.Result(2, 1, 1, 1, clips = 1, pictures = 1, stickers = 1), new)
        fun newIn(part: Part) = SettingsBackup.newIn(context, backup, part)
        assertEquals("from the words here", listOf("Lorem"), newIn(Part.PERSONAL_WORDS).map { it.name })
        assertEquals(listOf("mine.txt"), newIn(Part.DICTIONARIES).map { it.name })
        assertEquals(listOf("ciao"), newIn(Part.LEARNED).map { it.name })
        assertEquals(listOf("another"), newIn(Part.CLIPS).map { it.name })
        assertEquals(listOf("an icon"), newIn(Part.PICTURES).map { String(it.picture!!()!!) })
        assertEquals(listOf("a cat"), newIn(Part.STICKERS).map { String(it.picture!!()!!) })
        assertEquals(
            mapOf(KeyboardSettings.KEY_GAP_DP.key to 10, KeyboardSettings.KEY_BORDERS.key to null), SettingsBackup.changesIn(context, backup)
        )
        assertEquals("only looked at", listOf("a dog"), Stickers.files(context).map { it.readText() })
    }

    @Test
    fun whatIsLeftOutStaysAsItIsHere() {
        KeyboardSettings.KEY_GAP_DP.set(context, 10)
        KeyboardSettings.KEY_CORNER_RADIUS_DP.set(context, 2)
        KeyboardSettings.KEY_BORDERS.set(context, !KeyboardSettings.KEY_BORDERS.default)
        for (word in listOf("Kibo", "Lorem")) PersonalWords.addOrUpdate(context, word)
        for (name in listOf("mine.txt", "other.txt")) importDictionary(name, name.toByteArray())
        learn("ciao", "sole")
        for (clip in listOf("a note", "another")) pin(clip)
        ClipboardHistory.chooseForBackup(context, ClipboardHistory.entries(context).map { it.id }.toSet())
        picture("own_icons/21.png", "an icon")
        picture("own_icons/22.png", "another")
        val (cats, dogs) = listOf("🐱", "🐶").map { StickerFolders.add(context, it).id }
        for ((name, folder) in listOf("cat" to cats, "dog" to dogs)) {
            File(Stickers.folder(context), "$name.webp").writeText("a $name!")
            StickerFolders.place(context, mapOf("$name.webp" to StickerFolders.Place(folder, null)))
        }
        val backup = export()

        newPhone()
        KeyboardSettings.KEY_GAP_DP.set(context, 4)
        fun idOf(part: Part, isIt: (BackupItem) -> Boolean) = part to setOf(SettingsBackup.newIn(context, backup, part).single(isIt).id)
        val result = import(backup, mapOf(
            Part.SETTINGS to setOf(KeyboardSettings.KEY_GAP_DP.key, KeyboardSettings.KEY_BORDERS.key),
            idOf(Part.PERSONAL_WORDS) { it.name == "Lorem" },
            idOf(Part.DICTIONARIES) { it.name == "other.txt" },
            idOf(Part.LEARNED) { it.name == "sole" },
            idOf(Part.CLIPS) { it.name == "another" },
            idOf(Part.PICTURES) { String(it.picture!!()!!) == "another" },
            idOf(Part.STICKERS) { String(it.picture!!()!!) == "a dog!" }
        ))
        assertEquals("only the radius came", 1, result!!.settings)
        assertEquals("as it was here", 4, KeyboardSettings.KEY_GAP_DP.get(context))
        assertEquals("never changed here", KeyboardSettings.KEY_BORDERS.default, KeyboardSettings.KEY_BORDERS.get(context))
        assertEquals(2, KeyboardSettings.KEY_CORNER_RADIUS_DP.get(context))
        assertEquals(listOf("Kibo"), PersonalWords.list(context).map { it.word })
        assertEquals(setOf("mine.txt"), dictionaryFiles().keys)
        assertEquals(setOf("ciao"), LearnedWords.words(context).keys)
        assertEquals(listOf("a note"), ClipboardHistory.entries(context).map { it.text })
        assertEquals(1, OwnIcon.all(context).size)
        assertEquals(listOf("a cat!"), Stickers.files(context).map { it.readText() })
        assertEquals("nor the folder of the dog", listOf("🐱"), StickerFolders.all(context).map { it.emoji })
    }

    @Test
    fun singleThingsCanStayOutOfAFile() {
        KeyboardSettings.KEY_GAP_DP.set(context, 10)
        KeyboardSettings.KEY_CORNER_RADIUS_DP.set(context, 2)
        KeyboardSettings.KEY_HINTS.set(context, KeyboardSettings.KEY_HINTS.default)
        assertEquals(mapOf(KeyboardSettings.KEY_GAP_DP.key to 10, KeyboardSettings.KEY_CORNER_RADIUS_DP.key to 2), SettingsBackup.changedHere(context))
        for (word in listOf("Kibo", "Lorem")) PersonalWords.addOrUpdate(context, word)
        for (name in listOf("mine.txt", "other.txt")) importDictionary(name, name.toByteArray())
        learn("ciao", "sole")
        LearnedWords.keep(context, listOf("sole", "ciao"))
        repeat(2) { TrustStore.corrections.onUndone(context, "sole") }
        for (swap in listOf("sole" + SEP + "sale", "mare" + SEP + "sole")) repeat(2) { SwipeTrust.store.onUndone(context, swap) }
        picture("own_icons/21.png", "an icon")
        picture("own_icons/22.png", "another")
        val cats = StickerFolders.add(context, "🐱").id
        for (name in listOf("cat", "dog", "bird")) File(Stickers.folder(context), "$name.webp").writeText("a $name")
        StickerFolders.move(context, listOf("bird.webp"), cats)
        fun here(part: Part, without: Set<Int> = emptySet()) = SettingsBackup.itemsHere(context, part, without)
        assertEquals(setOf("cat.webp", "dog.webp"), here(Part.STICKERS, setOf(cats)).map { it.id }.toSet())
        fun idOf(part: Part, isIt: (BackupItem) -> Boolean) = part to setOf(here(part).single(isIt).id)
        val backup = SettingsBackup.export(context, Part.entries.toSet(), mapOf(
            Part.SETTINGS to setOf(KeyboardSettings.KEY_GAP_DP.key),
            idOf(Part.PERSONAL_WORDS) { it.name == "Lorem" },
            idOf(Part.DICTIONARIES) { it.name == "other.txt" },
            idOf(Part.LEARNED) { it.name == "sole" },
            idOf(Part.PICTURES) { String(it.picture!!()!!) == "another" },
            idOf(Part.STICKERS) { String(it.picture!!()!!) == "a dog" }
        ))
        for (word in listOf("Lorem", "other.txt", "sole")) assertFalse("$word is nowhere in the file", word in backup)

        newPhone()
        KeyboardSettings.KEY_GAP_DP.set(context, 4)
        assertEquals("not told to change", setOf(KeyboardSettings.KEY_CORNER_RADIUS_DP.key), SettingsBackup.changesIn(context, backup).keys)
        import(backup)
        assertEquals("not put back to how Kibo came", 4, KeyboardSettings.KEY_GAP_DP.get(context))
        assertEquals(2, KeyboardSettings.KEY_CORNER_RADIUS_DP.get(context))
        assertEquals(listOf("Kibo"), PersonalWords.list(context).map { it.word })
        assertEquals(setOf("mine.txt"), dictionaryFiles().keys)
        assertEquals(setOf("ciao"), LearnedWords.words(context).keys)
        assertEquals(setOf("ciao"), LearnedWords.kept(context))
        assertEquals(1, OwnIcon.all(context).size)
        assertEquals(setOf("a cat", "a bird"), Stickers.files(context).map { it.readText() }.toSet())
    }

    @Test
    fun aPartWithNothingLeftIsNotInTheFile() {
        learn("ciao")
        LearnedWords.setBlocked(context, listOf("boh"), learning)
        PersonalWords.addOrUpdate(context, "Kibo")
        picture("own_icons/21.png", "an icon")
        File(Stickers.folder(context), "cat.webp").writeText("a cat")
        val all = Part.entries.associateWith { part -> SettingsBackup.itemsHere(context, part).map { it.id }.toSet() }
        val file = SettingsBackup.export(context, Part.entries.toSet(), all)
        assertEquals(setOf(Part.SETTINGS), SettingsBackup.contentsOf(context, file)!!.sizes.keys)
        assertEquals(0, SettingsBackup.sizeOf(context, Part.PICTURES, all.getValue(Part.PICTURES)))
    }

    @Test
    fun aFileWithNoSettingsChangesNone() {
        KeyboardSettings.KEY_GAP_DP.set(context, 10)
        val backup = SettingsBackup.export(context, emptySet(), mapOf(Part.SETTINGS to SettingsBackup.changedHere(context).keys))
        newPhone()
        KeyboardSettings.KEY_CORNER_RADIUS_DP.set(context, 2)
        assertEquals(emptyMap<String, Any?>(), SettingsBackup.changesIn(context, backup))
        import(backup)
        assertEquals("never changed on the other phone", 2, KeyboardSettings.KEY_CORNER_RADIUS_DP.get(context))
    }

    @Test
    fun whatStaysTheSameIsNoChange() {
        ScreenSettings.setAppIcon(context, AppIcon.OLD_GLIDE_K.alias)
        val backup = export()
        ScreenSettings.setAppIcon(context, AppIcon.GLIDE_K.alias)
        KiboPrefs.prefs(context).edit().putBoolean(SettingsGroup.lockKeys.first(), false).apply()
        assertEquals(emptyMap<String, Any?>(), SettingsBackup.changesIn(context, backup))
    }

    @Test
    fun brokenStickersAreNotToldToBeHere() {
        File(Stickers.folder(context), "a.webp").writeText("a cat")
        val backup = JSONObject(export())
        assertFalse(SettingsBackup.contentsOf(context, backup.toString())!!.hasBrokenStickers)
        backup.getJSONObject("stickers").put("zip", "%%%")
        assertTrue(SettingsBackup.contentsOf(context, backup.toString())!!.hasBrokenStickers)
    }

    @Test
    fun foldersOfStickersGoInAnyOrder() {
        val (cat, dog, bird) = listOf("🐱", "🐶", "🐦").map { StickerFolders.add(context, it).id }
        StickerFolders.arrange(context, listOf(dog, cat))
        assertEquals("one made meanwhile goes last", listOf(dog, cat, bird), StickerFolders.all(context).map { it.id })
    }

    @Test
    fun foldersOfStickersCanBeLeftOut() {
        val folders = listOf("🐱", "🐶").map { StickerFolders.add(context, it) }
        for (name in listOf("a", "b", "c")) File(Stickers.folder(context), "$name.webp").writeText("sticker $name")
        StickerFolders.move(context, listOf("a.webp"), folders[0].id)
        StickerFolders.move(context, listOf("b.webp"), folders[1].id)
        assertEquals(listOf(folders[0].id, folders[1].id, StickerFolders.NONE), StickersBackup.sizes(context).groups.map { it.folder })
        StickerFolders.leaveOutOf(context, StickerFolders.Backup.SETTINGS, setOf(folders[0].id, StickerFolders.NONE))
        val backup = export()
        StickerFolders.delete(context, folders[1].id)
        assertEquals(setOf(folders[0].id, StickerFolders.NONE), StickerFolders.leftOutOf(context, StickerFolders.Backup.SETTINGS))
        StickerFolders.delete(context, folders[0].id)
        assertEquals("its number may be given again", setOf(StickerFolders.NONE), StickerFolders.leftOutOf(context, StickerFolders.Backup.SETTINGS))

        newPhone()
        assertEquals(1, import(backup)!!.stickers)
        assertEquals(listOf("🐶"), StickerFolders.all(context).map { it.emoji })
        assertEquals(listOf("sticker b"), Stickers.files(context).map { it.readText() })
    }

    @Test
    fun theSizeOfTheStickersIsNoLessThanInTheFile() {
        for (i in 1..20) File(Stickers.folder(context), "$i.webp").writeBytes(kotlin.random.Random(i).nextBytes(5000))
        val told = StickersBackup.sizes(context).run { StickersBackup.charactersOf(groups.sumOf { it.bytes } + templates) }
        val taken = SettingsBackup.sizeOf(context, Part.STICKERS)
        assertTrue("$told for $taken", told in taken..taken * 5 / 4)
    }

    @Test
    fun ownIconsStayInTheOrderTheyArePut() {
        for (icon in 21..24) picture("own_icons/$icon.png", "icon $icon")
        assertEquals(listOf(21L, 22L, 23L, 24L), OwnIcon.all(context))
        ScreenSettings.setOwnIconOrder(context, listOf(23, 21, 9))
        assertEquals("new ones last", listOf(23L, 21L, 22L, 24L), OwnIcon.all(context))
        val backup = export()
        newPhone()
        import(backup)
        assertEquals(listOf(23L, 21L, 22L, 24L), OwnIcon.all(context))
    }

    @Test
    fun aPictureThatCanNotBeWrittenLeavesNoTrace() {
        KeyboardSettings.KEY_GAP_DP.set(context, 10)
        picture("own_icons/21.png", "an icon")
        val backup = export()
        newPhone()
        picture("own_icons", "in the way of the folder")
        val result = import(backup)!!
        assertEquals(listOf(1, 0), listOf(result.settings, result.pictures))
        assertEquals(10, KeyboardSettings.KEY_GAP_DP.get(context))

        val photo = file("photo.jpg")
        runCatching { photo.writeWhole { it.write(1); throw IOException("no room") } }
        assertTrue(context.filesDir.list()!!.none { it.startsWith("photo") })
    }

    @Test
    fun aBackupWithoutPicturesLeavesNoIconInUse() {
        picture("own_icons/21.png", "an icon")
        ScreenSettings.setOwnIcon(context, 21)
        val backup = SettingsBackup.export(context, emptySet())
        newPhone()
        import(backup)
        assertNull(OwnIcon.current(context))
    }

    @Test
    fun theOnlyIconOfTheFirstVersionIsKept() {
        picture("own_icon.png", "an icon")
        OwnIcon.moveOnlyOne(context)
        val icon = OwnIcon.all(context).single()
        assertEquals(icon, OwnIcon.current(context))
        assertEquals("an icon", OwnIcon.read(context, icon)!!.decodeToString())
        ScreenSettings.setOwnIcon(context, null)
        OwnIcon.moveOnlyOne(context)
        assertNull("done once", OwnIcon.current(context))
    }

    @Test
    fun onlyThePartsWantedAreBroughtBack() {
        KeyboardSettings.KEY_GAP_DP.set(context, 10)
        PersonalWords.addOrUpdate(context, "Kibo")
        learn("ciao")
        val backup = export()
        assertEquals(listOf(Part.SETTINGS, Part.PERSONAL_WORDS, Part.LEARNED), SettingsBackup.contentsOf(context, backup)!!.sizes.keys.toList())
        assertEquals(listOf(Part.SETTINGS), SettingsBackup.contentsOf(context, SettingsBackup.export(context, emptySet()))!!.sizes.keys.toList())
        assertNull(SettingsBackup.contentsOf(context, "{}"))

        newPhone()
        KeyboardSettings.KEY_GAP_DP.set(context, 4)
        val result = SettingsBackup.import(context, backup, dictionaries, learning, setOf(Part.PERSONAL_WORDS))
        assertEquals(SettingsBackup.Result(0, personalWords = 1), result)
        assertEquals("neither replaced nor reset", 4, KeyboardSettings.KEY_GAP_DP.get(context))
        assertEquals("Kibo", PersonalWords.list(context).single().word)
        assertTrue(LearnedWords.words(context).isEmpty())
    }

    @Test
    fun userDataStaysOutOfABackupUnlessAsked() {
        PersonalWords.addOrUpdate(context, "Kibo")
        learn("ciao")
        val backup = SettingsBackup.export(context, emptySet())
        assertFalse(backup.contains("Kibo"))
        assertFalse(backup.contains("ciao"))
    }

    @Test
    fun everySettingComesBackAsItWas() {
        val portable = KiboPrefs.areas.flatMap { it.settings }.filter { it.portable }
        for (setting in portable) {
            when (setting) {
                is BoolSetting -> FakePreferences.edit().putBoolean(setting.key, !setting.default).apply()
                is IntSetting -> {
                    val other = if (setting.default == setting.max) setting.min else setting.max
                    FakePreferences.edit().putInt(setting.key, other).apply()
                }
            }
        }
        for ((key, type) in KiboPrefs.portableSettings()) if (type == 's') FakePreferences.edit().putString(key, "x$key").apply()
        // Read as the layout of every QWERTY language and dropped, so no backup has it.
        FakePreferences.edit().remove("custom_letter_chars_v1").apply()
        for (group in SettingsGroup.entries) group.setLocked(context, true)
        val before = FakePreferences.all
        val backup = export()

        newPhone()
        assertEquals(before.size, import(backup)!!.settings)
        assertEquals(before, FakePreferences.all)
    }

    @Test
    fun everythingLearnedComesBack() {
        learn("zurbolo", "ciao")
        language("EN")
        learn("ciao")
        LearnedWords.recordPair(context, "il", "zurbolo", 3, learning)
        LearnedWords.setBlocked(context, listOf("brutto", "cattivo"), learning)
        LearnedWords.keep(context, listOf("zurbolo"))
        repeat(2) { TrustStore.corrections.onUndone(context, "perché") }
        repeat(2) { SwipeTrust.store.onUndone(context, "sole" + SEP + "sale") }
        val before = LearnedVocabulary.storedIn.associateWith { FakePreferences.getString(it, null) }
        assertFalse("each part has something in it", before.values.any { it.isNullOrEmpty() })
        val backup = export()

        newPhone()
        learning.blocked = emptyList()
        assertEquals(2, import(backup)!!.learnedWords)
        assertEquals(before, LearnedVocabulary.storedIn.associateWith { FakePreferences.getString(it, null) })
        assertEquals(listOf("brutto", "cattivo"), learning.blocked)
        assertEquals(mapOf("zurbolo" to 3), LearnedWords.uses(context))
        assertFalse(TrustStore.corrections.mayWrite(context.also { language("EN") }, "perché"))
        assertEquals(listOf(SwipeTrust.Swap("sole", "sale")), SwipeTrust.held(context))
    }

    @Test
    fun whatThisPhoneLearnedStaysAndIsTheMostRecent() {
        learn("sole", "ciao")
        LearnedWords.recordPair(context, "il", "sole", 5, learning)
        LearnedWords.setBlocked(context, listOf("brutto"), learning)
        val backup = export()

        newPhone()
        language("EN")
        learn("mine", "ciao", "ciao")
        LearnedWords.recordPair(context, "il", "sole", 2, learning)
        LearnedWords.setBlocked(context, listOf("mio"), learning)
        import(backup)
        assertEquals(listOf("sole", "mine", "ciao"), LearnedWords.words(context).keys.toList())
        assertEquals(LearnedWord(900, setOf("EN", "IT")), LearnedWords.words(context)["ciao"])
        assertEquals("counted per language", mapOf("sole" to 7), LearnedWords.uses(context))
        assertEquals(listOf("brutto", "mio"), learning.blocked)

        val once = FakePreferences.all
        import(backup)
        assertEquals("importing twice adds nothing", once, FakePreferences.all)
    }

    @Test
    fun personalWordsJoinTheOnesHere() {
        PersonalWords.addOrUpdate(context, "Kibo", setOf("IT"), "kb")
        PersonalWords.addOrUpdate(context, "New York", Languages.ALL, "ny")
        val backup = export()

        newPhone()
        PersonalWords.addOrUpdate(context, "kibo", setOf("EN"), "k")
        PersonalWords.addOrUpdate(context, "mine")
        assertEquals(2, import(backup)!!.personalWords)
        assertEquals("New York\tny\tALL\nKibo\tkb\tIT\nmine\t\tALL", PersonalWords.exportTsv(context))
    }

    @Test
    fun binaryDictionariesComeBackByteForByte() {
        val everyByte = ByteArray(1024) { it.toByte() }
        importDictionary("main_it.dict", everyByte)
        ImportedDictionaries.toggle(context, importDictionary("list.txt", "ciao\nsole".toByteArray(), setOf("ES", "DE")).id)
        val backup = export()

        newPhone()
        assertEquals(2, import(backup)!!.dictionaries)
        assertArrayEquals(everyByte, dictionaryFiles()["main_it.dict"])
        assertEquals("ciao\nsole\n", dictionaryFiles()["list.txt"]?.decodeToString())
        assertEquals(
            listOf(Triple(1024, true, setOf("IT")), Triple(2, false, setOf("ES", "DE"))),
            ImportedDictionaries.list(context).map { Triple(it.wordCount, it.enabled, it.languages) }
        )
    }

    @Test
    fun dictionariesOfTheSameNameAllComeBackOnce() {
        importDictionary("words.txt", "ciao".toByteArray(), setOf("IT"))
        importDictionary("words.txt", "hello".toByteArray(), setOf("EN"))
        val backup = export()

        newPhone()
        assertEquals(2, import(backup)!!.dictionaries)
        assertEquals(listOf(setOf("IT"), setOf("EN")), ImportedDictionaries.list(context).map { it.languages })
        assertEquals(0, import(backup)!!.dictionaries)
        assertEquals(2, ImportedDictionaries.list(context).size)
    }

    @Test
    fun aDamagedPartCostsOnlyItself() {
        val good = "Y2lhbw=="
        val json = """{"format":"kibo-settings","version":2,"values":{"key_borders":true,"theme_mode":"dark"},""" +
            """"personalWords":[7,{"word":"Kibo"},{"shortcut":"x"}],""" +
            """"dictionaries":["x",{"name":"","data":"$good"},{"name":"no data"},{"name":"broken.txt","data":"%%%"},""" +
            """{"name":"bad.dict","data":"YmFk"},{"name":"good.txt","languages":"IT","data":"$good"}],""" +
            """"learned":{"learned_words_v1":"ciao\u001f900\u001fIT\u001ebroken\u001fmany\u001e7up\u001f900","blocked_words":7}}"""
        ThemeSettings.THEME_MODE.set(context, ThemeSettings.THEME_LIGHT)
        assertEquals(SettingsBackup.Result(1, 1, 1, 1), import(json))
        assertEquals(ThemeSettings.THEME_LIGHT, ThemeSettings.THEME_MODE.get(context))
        assertEquals(listOf("good.txt"), ImportedDictionaries.list(context).map { it.displayName })
        assertEquals(1, ImportedDictionaries.dir(context).list()!!.size)
        assertEquals(setOf("ciao"), LearnedWords.words(context).keys)
    }

    @Test
    fun aFileThatIsNoBackupChangesNothing() {
        KeyboardSettings.KEY_BORDERS.set(context, true)
        learn("ciao")
        val before = FakePreferences.all
        val cut = export().dropLast(20)
        for (json in listOf("", "null", "[]", "{}", cut)) assertNull(json, import(json))
        assertEquals(before, FakePreferences.all)
    }

    @Test
    fun theLetterOrderOfAnOldBackupIsTheOneShown() {
        CustomLayouts.assignLetter(context, "IT", 0, 'm')
        import("""{"format":"kibo-settings","version":1,"values":{"custom_letter_chars_v1":"pwertyuioqasdfghjklzxcvbnm"}}""")
        assertEquals("pwertyuioq", CustomLayouts.letterRows(context, "IT").first())
        assertEquals(KeyboardLayouts.defaultLetterRows("FR"), CustomLayouts.letterRows(context, "FR"))
    }

    @Test
    fun theClipboardAndWhatThisPhoneKeepsForItselfNeverLeave() {
        FakePreferences.edit().putString("clipboard_history_v4", "secret").putInt("glide_misread_words", 42).apply()
        EmojiSettings.recordRecentEmoji(context, "\uD83C\uDF55")
        val backup = export()
        for (private in listOf("clipboard", "secret", "glide_misread_words", "emoji\uD83C")) assertFalse(private, private in backup)
        assertFalse("recent_emoji" in backup)
    }

    private fun pin(text: String, folder: Int = ClipFolders.NONE, name: String = ""): Long {
        ClipboardHistory.keep(context, text, folder)
        val id = ClipboardHistory.textClip(context, text)!!.id
        ClipboardHistory.rename(context, id, name)
        return id
    }

    @Test
    fun onlyThePinnedClipsChosenLeaveWithTheirFolderAndName() {
        val bank = ClipFolders.save(context, ClipFolder(ClipFolders.NONE, "Bank", 7, keepsForever = true)).id
        ClipFolders.save(context, ClipFolder(ClipFolders.NONE, "Private", 8))
        pin("the iban", bank)
        val password = pin("the password", bank, name = "Wi-Fi")
        ClipboardHistory.recordText(context, "just copied")
        val copied = ClipboardHistory.textClip(context, "just copied")!!.id
        ClipboardHistory.chooseForBackup(context, setOf(password, copied))
        assertFalse("not asked for", "the password" in SettingsBackup.export(context, Part.entries.toSet() - Part.CLIPS))
        val backup = export()
        for (left in listOf("the iban", "just copied", "Private")) assertFalse(left, left in backup)

        newPhone()
        assertEquals(1, import(backup)!!.clips)
        val clip = ClipboardHistory.entries(context).single()
        val folder = ClipFolders.all(context).single()
        assertEquals(listOf("the password", "Wi-Fi", folder.id), listOf(clip.text, clip.name, clip.folder))
        assertTrue(clip.pinned && clip.inBackup)
        assertEquals(ClipFolder(folder.id, "Bank", 7, keepsForever = true), folder)
        assertEquals("a second time adds nothing", 0, import(backup)!!.clips)
        assertEquals(1, ClipboardHistory.entries(context).size)
    }

    @Test
    fun aClipKeepsTheDurationItWasGiven() {
        val ids = listOf(ClipboardHistory.FOREVER, 60, ClipboardHistory.LIKE_OTHERS).map { lasts ->
            pin("lasts $lasts").also { ClipboardHistory.keepFor(context, it, lasts) }
        }
        ClipboardHistory.chooseForBackup(context, ids.toSet())
        val before = ClipboardHistory.entries(context).associate { it.text to it.lasts }
        val backup = export()
        newPhone()
        import(backup)
        assertEquals(before, ClipboardHistory.entries(context).associate { it.text to it.lasts })

        newPhone()
        import(backup.replace("\"lasts\": 60", "\"lasts\": 61"))
        assertEquals("not one Kibo gives", ClipboardHistory.LIKE_OTHERS, ClipboardHistory.textClip(context, "lasts 60")!!.lasts)
    }

    @Test
    fun aLockedBackupOnlyOpensWithItsPassword() {
        ClipboardHistory.chooseForBackup(context, setOf(pin("the password")))
        val backup = export()
        assertNull("not locked", BackupLock.of(backup))
        val locked = locked(backup, BackupLock.Key.of("perché no? 🔑"))
        for (left in listOf("the password", "values", "clips")) assertFalse(left, left in locked)
        assertNull("no older Kibo takes it for one of its own", import(locked))
        assertNotEquals("never the same twice", locked, locked(backup, BackupLock.Key.of("perché no? 🔑")))
        val lock = BackupLock.of(locked)!!
        assertNull(lock.open("perche no? 🔑"))
        assertNull(lock.open(""))
        assertEquals("an accent written as a sign of its own", backup, lock.open("perche\u0301 no? 🔑"))

        val json = JSONObject(locked)
        val data = Base64.getDecoder().decode(json.getString("data")).also { it[5] = (it[5] + 1).toByte() }
        assertNull("changed", BackupLock.of(JSONObject(locked).put("data", Base64.getEncoder().encodeToString(data)).toString())!!.open("perché no? 🔑"))
        for (rounds in listOf(0, -1, 50_000_000)) assertNull(BackupLock.of(JSONObject(locked).put("rounds", rounds).toString()))
        assertNull(BackupLock.of(JSONObject(locked).put("salt", "%%").toString()))
        assertNull(BackupLock.of("not json"))
    }

    @Test
    fun clipsFromABackupJoinThoseHere() {
        val here = ClipFolders.save(context, ClipFolder(ClipFolders.NONE, "Work", 1)).id
        ClipboardHistory.chooseForBackup(context, setOf(pin("one", here), pin("two")))
        val backup = export()

        newPhone()
        ClipFolders.save(context, ClipFolder(ClipFolders.NONE, "Home", 2))
        val work = ClipFolders.save(context, ClipFolder(ClipFolders.NONE, "work", 3)).id
        pin("two", work, name = "mine")
        ClipboardHistory.recordText(context, "one")
        assertEquals(1, import(backup)!!.clips)
        assertEquals("no folder twice", listOf("Home", "work"), ClipFolders.all(context).map { it.name })
        assertEquals(
            "what is pinned here stays as it is",
            listOf(Triple("two", work, "mine"), Triple("one", work, null)),
            ClipboardHistory.entries(context).map { Triple(it.text, it.folder, it.name) }
        )
    }

    @Test
    fun aPictureLeavesWholeAndOneThatIsNotStaysOut() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3)
        val fingerprint = "0123456789abcdef01234567"
        val picture = ClipboardHistory.Entry(5, "", "clip_5.png", fingerprint, pinned = true, createdAtMs = System.currentTimeMillis(), inBackup = true)
        ClipboardHistory.restore(context, listOf(picture), mapOf("clip_5.png" to png))
        val backup = export()

        newPhone()
        assertEquals(1, import(backup)!!.clips)
        val fileName = ClipboardHistory.entries(context).single().imageFileName!!
        assertArrayEquals(png, File(KiboClipboardProvider.getImagesDir(context), fileName).readBytes())

        newPhone()
        assertEquals(0, import(backup.replace(fingerprint, "../../x"))!!.clips)
        assertEquals(0, import("""{"format":"kibo-settings","values":{},"clips":{"items":[{"picture":"AAAA","fingerprint":"$fingerprint"},{"text":" "},7]}}""")!!.clips)
        assertEquals(emptyList<Any>(), ClipboardHistory.entries(context))
    }

    @Test
    fun pinsThatStayedForeverStillDo() {
        ClipboardHistory.keepPinnedForever(context, true)
        ClipboardHistory.chooseForBackup(context, setOf(pin("the password")))
        val backup = export()
        newPhone()
        import(backup)
        assertTrue(ClipboardHistory.isForever(context, ClipboardHistory.entries(context).single()))
    }
}
