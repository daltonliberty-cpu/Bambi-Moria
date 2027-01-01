package com.shieldstream.tv.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiLocalResponderTest {
    private val responder = AiLocalResponder()
    @Test fun searchRequestOffersCatalogAction() {
        val reply = responder.respond("películas de ciencia ficción")
        assertNotNull(reply.searchQuery)
        assertTrue(reply.message.contains("búsqueda"))
    }
    @Test fun continueWatchingExplainsExistingFeature() {
        val reply = responder.respond("quiero continuar viendo")
        assertEquals(null, reply.searchQuery)
        assertTrue(reply.message.contains("Seguir viendo"))
    }
    @Test fun helpRequestGivesPlaybackChecks() {
        assertTrue(responder.respond("no reproduce").message.contains("reproducción"))
    }
    @Test fun iptvRequestReturnsNavigationAction() {
        assertEquals(AiLocalAction.OPEN_IPTV, responder.respond("abre IPTV").action)
    }
    @Test fun settingsRequestReturnsNavigationAction() {
        assertEquals(AiLocalAction.OPEN_SETTINGS, responder.respond("abre ajustes").action)
    }
    @Test fun profileRequestReturnsNavigationAction() {
        assertEquals(AiLocalAction.SWITCH_PROFILE, responder.respond("cambiar perfil").action)
    }
    @Test fun torboxRequestReturnsProviderAction() {
        assertEquals(AiLocalAction.DEBRID_TORBOX, responder.respond("usa TorBox").action)
    }
    @Test fun unknownRequestExplainsCapabilities() {
        assertTrue(responder.respond("hola").message.contains("asistente de D+"))
    }
}