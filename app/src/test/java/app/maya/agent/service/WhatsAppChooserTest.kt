package app.maya.agent.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppChooserTest {
    @Test fun matchesOnlyExactWhatsAppRow() {
        assertTrue(isExactWhatsAppChooserLabel("WhatsApp"))
        assertTrue(isExactWhatsAppChooserLabel("  WhatsApp  "))
        assertTrue(isExactWhatsAppChooserLabel("whatsapp"))
        assertFalse(isExactWhatsAppChooserLabel("WhatsApp (Clone)"))
        assertFalse(isExactWhatsAppChooserLabel("WhatsApp Clone"))
        assertFalse(isExactWhatsAppChooserLabel("WhatsApp Business"))
        assertFalse(isExactWhatsAppChooserLabel(""))
        assertFalse(isExactWhatsAppChooserLabel(null))
    }
}
