package app.maya.agent.core

import app.maya.agent.core.MessageFrame.Kind.DICTATED
import app.maya.agent.core.MessageFrame.Kind.INDIRECT
import app.maya.agent.core.MessageFrame.Kind.MISSING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageFramesTest {
    private val book = listOf("Jaya ❤️", "Jaya Akka", "Vikram", "Amma", "Appa", "Naga", "Ravi Kumar Office")

    private fun check(utterance: String, recipient: String?, content: String?, kind: MessageFrame.Kind) {
        val f = MessageFrames.parse(utterance, book)
        assertEquals("recipient of '$utterance'", recipient, f?.recipient)
        assertEquals("content of '$utterance'", content, f?.content)
        assertEquals("kind of '$utterance'", kind, f?.kind)
    }

    @Test fun dictatedEnglishIsCutVerbatim() {
        check("send a message to Amma saying I will be late", "Amma", "I will be late", DICTATED)
        check("tell Naga I will come at 5", "Naga", "I will come at 5", DICTATED)
        check("message Appa I'll be there by 7:30", "Appa", "I'll be there by 7:30", DICTATED)
        check("can you message Jaya Akka dinner is ready", "Jaya Akka", "dinner is ready", DICTATED)
        check("send Appa a message: dinner at 8", "Appa", "dinner at 8", DICTATED)
        check("drop a message to Vikram that I reached office", "Vikram", "I reached office", DICTATED)
        check("let Vikram know that I reached office", "Vikram", "I reached office", DICTATED)
        check("ping Naga on WhatsApp I reached office", "Naga", "I reached office", DICTATED)
        check("send Naga a WhatsApp saying I reached office", "Naga", "I reached office", DICTATED)
        check("Message Vikram saying ask your mom", "Vikram", "ask your mom", DICTATED)
    }

    @Test fun dictatedTanglishHindiAndScript() {
        check("Naga kitta sollu saapadu ready nu", "Naga", "saapadu ready", DICTATED)
        check("Vikram-kku naan office vandhuten nu message anuppu", "Vikram", "naan office vandhuten", DICTATED)
        check("Appa kitta 6 manikku call pannu nu solli vidu", "Appa", "6 manikku call pannu", DICTATED)
        check("Vikram-kku message pannu, Amma kitta kelu nu", "Vikram", "Amma kitta kelu", DICTATED)
        check("Naga-kku oru message podu, naan office vandhuten", "Naga", "naan office vandhuten", DICTATED)
        check("Amma ko bol do khana tayyar hai", "Amma", "khana tayyar hai", DICTATED)
        check("Naga ko message karo ki main late hoon", "Naga", "main late hoon", DICTATED)
        check("விக்ரமுக்கு மெசேஜ் அனுப்பு நான் வரேன்", "விக்ரமு", "நான் வரேன்", DICTATED)
        check("Jaya-க்கு message பண்ணு, நான் late-ஆ வரேன்", "Jaya", "நான் late-ஆ வரேன்", DICTATED)
    }

    @Test fun wordsInsideTheMessageAreContent() {
        // "call me after 6" is what Appa should read; it is not a call, and 6 is not a number to dial.
        check("text Appa call me after 6", "Appa", "call me after 6", DICTATED)
        assertEquals(" text Appa ".trim(), MessageFrames.withoutContent("text Appa call me after 6",
            MessageFrames.parse("text Appa call me after 6", book)!!).trim())
    }

    @Test fun indirectRequestsAreRephrased() {
        check("ask Vikram if he reached home", "Vikram", "if he reached home", INDIRECT)
        check("tell Appa to call Amma", "Appa", "to call Amma", INDIRECT)
        check("tell Vikram he should come early", "Vikram", "he should come early", INDIRECT)
        check("Amma se poocho khana khaya kya", "Amma", "khana khaya kya", INDIRECT)
        check("Vikram kitta veetuku poitiya nu kelu", "Vikram", "veetuku poitiya", INDIRECT)
    }

    @Test fun misspelledAndPartialNamesKeepTheMessage() {
        check("message Vikraam I'm coming", "Vikraam", "I'm coming", DICTATED)
        check("message Nagah hi", "Nagah", "hi", DICTATED)
        check("message Ravi office hi", "Ravi office", "hi", DICTATED)
        check("message Ravi Kumar hi", "Ravi Kumar", "hi", DICTATED)
    }

    @Test fun nothingToSayIsMissing() {
        check("Vikram-kitta kelu", "Vikram", null, MISSING)
        check("Ask Vikram", "Vikram", null, MISSING)
        check("message Vikram", "Vikram", null, MISSING)
    }

    @Test fun unknownShapesAreLeftToThePlanner() {
        assertNull(MessageFrames.parse("open WhatsApp", book))
        assertNull(MessageFrames.parse("call Amma", book))
        assertNull(MessageFrames.parse("message Suresh hi", book))
    }
}
