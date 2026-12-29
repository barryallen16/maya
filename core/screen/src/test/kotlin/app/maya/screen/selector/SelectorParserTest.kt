package app.maya.screen.selector

import app.maya.contracts.WindowType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SelectorParserTest {
    private fun parse(raw: String): Selector = SelectorParser.parse(raw)

    @Test
    fun parsesIdAtomsAndQuotedValues() {
        assertEquals(IdAtom("send", null), (parse("id:send").expr as IdAtom))
        assertEquals(IdAtom("com.app:id/entry", null), parse("id:com.app:id/entry").expr as IdAtom)
        assertEquals(IdAtom("conversation row", null), parse("id:\"conversation row\"").expr as IdAtom)
        val regex = parse("id~:/row_[0-9]+/").expr as IdAtom
        assertNotNull(regex.regex)
        assertTrue(regex.regex!!.matches("ROW_12"))
    }

    @Test
    fun parsesTextAtomsAndQuotedEscapes() {
        val exact = parse("text:\" hello  world \" ").expr as TextAtom
        assertEquals(TextField.TEXT, exact.field)
        assertEquals("hello world", exact.text)
        assertEquals(false, exact.substring)
        val escaped = parse("text:\"say \\\"hi\\\" \\\\ ok\"").expr as TextAtom
        assertEquals("say \"hi\" \\ ok", escaped.text)
        val substring = parse("desc~:fare").expr as TextAtom
        assertEquals(TextField.DESC, substring.field)
        assertEquals(true, substring.substring)
        val label = parse("label:/estimated fare/").expr as TextAtom
        assertEquals(TextField.LABEL, label.field)
        assertTrue(label.regex!!.matches("Estimated Fare"))
    }

    @Test
    fun parsesClassPkgWindowFlagsAndGeometry() {
        assertEquals(ClassAtom("EditText"), parse("class:EditText").expr)
        assertEquals(PkgAtom("com.example"), parse("pkg:com.example").expr)
        assertEquals(WindowAtom(WindowType.APPLICATION), parse("window:application").expr)
        assertEquals(FlagAtom(NodeFlag.CLICKABLE, true), parse("clickable").expr)
        assertEquals(FlagAtom(NodeFlag.EDITABLE, false), parse("editable:false").expr)
        assertEquals(FlagAtom(NodeFlag.VISIBLE, true), parse("visible").expr)
        assertEquals(TopLtAtom(100), parse("top<100").expr)
        assertEquals(BottomGtAtom(400), parse("bottom>400").expr)
        assertEquals(CoversScreenGeAtom(0.8), parse("coversScreen>=0.8").expr)
        assertEquals(CoversScreenGeAtom(0.5), parse("coversScreen\u22650.5").expr)
    }

    @Test
    fun parsesNthReferencesHasAndWithin() {
        assertEquals(NthAtom(0), parse("nth:0").expr)
        assertEquals(NthAtom(2), parse("nth:2").expr)
        assertEquals(NthAtom(null), parse("last").expr)
        assertEquals(RefAtom("row"), parse("@row").expr)
        assertEquals(WithinAtom("timer_row"), parse("within:@timer_row").expr)
        val hasSingle = parse("has:id:close").expr as HasAtom
        assertEquals(IdAtom("close", null), hasSingle.expr)
        val hasMulti = parse("has:(class:View desc~:/fare/)").expr as HasAtom
        val inner = hasMulti.expr as And
        assertEquals(2, inner.terms.size)
    }

    @Test
    fun splitsCombinatorsLeftToRight() {
        val child = parse("id:row > id:close").expr
        assertTrue(child is Child)
        val descendant = parse("id:scroll >> id:row").expr
        assertTrue(descendant is Descendant)
        val and = parse("id:row clickable").expr as And
        assertEquals(2, and.terms.size)
        val chained = parse("id:a > id:b >> id:c").expr as Descendant
        assertTrue(chained.ancestor is Child)
    }

    @Test
    fun rejectsSyntaxErrorsWithSelectorText() {
        listOf(
            "",
            "bogus:value",
            "id:\"unclosed",
            "id~:/unclosed",
            "has:(id:a",
            "text~:/[/",
            "window:NOPE",
            "clickable:maybe",
            "nth:-1",
            "nth:x",
            "coversScreen>=1.5",
            "id:",
        ).forEach { raw ->
            try {
                SelectorParser.parse(raw)
                fail("expected IllegalArgumentException for '$raw'")
            } catch (e: IllegalArgumentException) {
                assertTrue("message should carry selector text", e.message!!.contains(raw))
            }
        }
    }
}
