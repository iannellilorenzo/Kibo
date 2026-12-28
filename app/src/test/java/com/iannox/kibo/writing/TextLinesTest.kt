package com.iannox.kibo.writing

import com.iannox.kibo.writing.TextLines.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class TextLinesTest {
    private fun becomes(expected: String?, text: String, action: Action) = assertEquals(text, expected, TextLines.apply(text, action))

    @Test
    fun sortsAndTurnsAround() {
        becomes("Ape\nèra\nmela\nzoo", "zoo\nmela\nèra\nApe", Action.SORT)
        becomes("zoo\nmela", "mela\nzoo", Action.SORT)
        becomes("2 uova\n10 mele", "10 mele\n2 uova", Action.SORT)
        becomes("a\n\nb\n", "b\n\na\n", Action.SORT)
        becomes("1. latte\n2. uova", "1. uova\n2. latte", Action.SORT)
    }

    @Test
    fun dropsWhatIsThereTwice() {
        becomes("latte\nuova", "latte\nuova\nLatte ", Action.UNIQUE)
        becomes("1. latte\n2. uova\n3. pane", "1. latte\n2. uova\n3. latte\n4. pane", Action.UNIQUE)
        becomes(null, "latte\n\nuova\n", Action.UNIQUE)
    }

    @Test
    fun joinsParagraphsAndLists() {
        becomes("una frase lunga", "una frase\nlunga", Action.JOIN)
        becomes("un esempio", "un esem-\npio", Action.JOIN)
        becomes("uno due\n\ntre quattro", "uno\ndue\n\ntre\nquattro", Action.JOIN)
        becomes("latte, uova, pane", "- latte\n- uova;\n- pane", Action.JOIN)
    }

    @Test
    fun makesAListAndUnmakesIt() {
        becomes("- latte\n- uova", "latte\nuova", Action.LIST)
        becomes("latte\nuova", "- latte\n- uova", Action.LIST)
        becomes("latte\n\nuova", "1. latte\n\n2. uova", Action.LIST)
    }

    @Test
    fun offersOnlyWhatChangesSomething() {
        assertEquals(emptyList<Action>(), TextLines.actionsFor("una riga\n"))
        assertEquals(listOf(Action.SORT, Action.JOIN, Action.LIST), TextLines.actionsFor("latte\nuova"))
        assertEquals(Action.entries, TextLines.actionsFor("latte\nuova\nlatte"))
    }
}
