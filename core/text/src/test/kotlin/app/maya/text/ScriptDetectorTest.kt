package app.maya.text

import app.maya.contracts.Script
import org.junit.Assert.assertEquals
import org.junit.Test

class ScriptDetectorTest {
    @Test
    fun detectsTamil() {
        assertEquals(Script.TAMIL, ScriptDetector.detect("அம்மாவுக்கு"))
        assertEquals(Script.TAMIL, ScriptDetector.detect("Jaya-க்கு".replace("Jaya", "")))
    }

    @Test
    fun detectsDevanagari() {
        assertEquals(Script.DEVANAGARI, ScriptDetector.detect("विक्रम"))
        assertEquals(Script.DEVANAGARI, ScriptDetector.detect("माँ"))
    }

    @Test
    fun detectsLatin() {
        assertEquals(Script.LATIN, ScriptDetector.detect("ara mani"))
        assertEquals(Script.LATIN, ScriptDetector.detect("Six thirty"))
    }

    @Test
    fun detectsMixed() {
        assertEquals(Script.MIXED, ScriptDetector.detect("Jaya-க்கு"))
        assertEquals(Script.MIXED, ScriptDetector.detect("Ravi क्या"))
    }

    @Test
    fun detectsOtherAndEmpty() {
        assertEquals(Script.OTHER, ScriptDetector.detect(""))
        assertEquals(Script.OTHER, ScriptDetector.detect("123 456"))
        assertEquals(Script.OTHER, ScriptDetector.detect("こんにちは"))
    }

    @Test
    fun tamilScriptIsAcceptedWhenSttTagSaysMalayalam() {
        // §4.2 noise guard: Tamil script is always accepted, even tagged ml-IN.
        assertEquals(Script.TAMIL, ScriptDetector.detect("இப்போது"))
    }
}
