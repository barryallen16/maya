package app.maya.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CanonicalJsonTest {
    @Test
    fun sortsKeysAndRemovesWhitespace() {
        val input = """
            {
              "b": 1,
              "a": 2,
              "z": { "y": true, "x": null }
            }
        """.trimIndent()
        assertEquals("""{"a":2,"b":1,"z":{"x":null,"y":true}}""", canonical(input))
    }

    @Test
    fun normalisesStringsAndKeysToNfc() {
        val decomposed = "cafe\u0301"
        val composed = "caf\u00e9"
        assertEquals("""{"café":"café"}""", canonical("{\"$decomposed\":\"$decomposed\"}"))
        assertEquals("""{"café":"café"}""", canonical("{\"$composed\":\"$composed\"}"))
        assertEquals("""["résumé"]""", canonical("""["re\u0301sume\u0301"]"""))
    }

    @Test
    fun formatsShortestRoundTripNumbers() {
        val input = """
            {"a":1.0,"b":0.1,"c":1e21,"d":1e-6,"e":1e-7,"f":-0.0,"g":123.4500,"h":-2.5,"i":0.000001,"j":1e+20}
        """.trimIndent()
        assertEquals(
            """{"a":1,"b":0.1,"c":1e+21,"d":0.000001,"e":1e-7,"f":0,"g":123.45,"h":-2.5,"i":0.000001,"j":100000000000000000000}""",
            canonical(input),
        )
        assertEquals("1", canonical("1"))
        assertEquals("1", canonical("1.0"))
        assertEquals("0", canonical("-0"))
        assertEquals("0", canonical("-0.0"))
        assertEquals("-1", canonical("-1.0"))
        assertEquals("123.45", canonical("123.45"))
    }

    @Test
    fun keepsIntegerLiteralsExact() {
        val input = """{"big":123456789012345678901234567890,"neg":-42,"zeroInt":0}"""
        assertEquals(
            """{"big":123456789012345678901234567890,"neg":-42,"zeroInt":0}""",
            canonical(input),
        )
    }

    @Test
    fun escapesStringsAndControlCharacters() {
        val input = """{"s":"a\"b\\c\n\t\u0001/"}"""
        assertEquals("""{"s":"a\"b\\c\n\t\u0001/"}""", canonical(input))
        assertEquals("""{"t":"தமிழ்"}""", canonical("""{"t":"தமிழ்"}"""))
        assertEquals("""{"slash":"a/b"}""", canonical("""{"slash":"a\/b"}"""))
    }

    @Test
    fun preservesArrayOrder() {
        assertEquals("[3,1,2]", canonical("[3,1,2]"))
        assertEquals("""[{"a":2,"b":1},{"c":4,"d":3}]""", canonical("""[{"b":1,"a":2},{"d":3,"c":4}]"""))
    }

    @Test
    fun isDeterministicAndIdempotent() {
        val input = """
            {"z":[1.0,0.10,{"b":"e\u0301","a":-0.0}],"a":{"d":true,"c":null}}
        """.trimIndent()
        val first = canonical(input)
        val second = canonical(input)
        assertEquals(first, second)
        assertEquals(first, canonical(first))
        assertEquals(first, Json.parse(input).canonical())
        assertEquals(first, Json.parse(input).canonical())
    }

    @Test
    fun builderProducesSameCanonicalForm() {
        val value = JsonValue.obj(
            "b" to JsonValue.arr(JsonValue.int(1), JsonValue.num(1.0), JsonValue.bool(true)),
            "a" to JsonValue.Str("e\u0301"),
            "null" to JsonValue.Null,
        )
        assertEquals("""{"a":"é","b":[1,1,true],"null":null}""", value.canonical())
        assertEquals(value.canonical(), value.canonical())
        assertTrue(Json.parse(value.canonical()) is JsonValue.Obj)
    }

    @Test
    fun rejectsMalformedJsonAndDuplicateKeys() {
        for (bad in listOf("", "{", "[1,]", """{"a":1} trailing""", """{"a":1,"a":2}""", "01", "NaN")) {
            try {
                Json.parse(bad)
                fail("expected invalid JSON rejection for '$bad'")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().startsWith("invalid JSON:"))
            }
        }
    }
}
