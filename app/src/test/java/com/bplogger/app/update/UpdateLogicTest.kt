package com.bplogger.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {

    @Test
    fun decideCoversEveryCase() {
        assertEquals("no feed", UpdateAction.NONE, UpdateLogic.decide(null, 5, null))
        assertEquals("feed = installed", UpdateAction.NONE, UpdateLogic.decide(5, 5, null))
        assertEquals("feed < installed", UpdateAction.NONE, UpdateLogic.decide(4, 5, 6))
        assertEquals("newer, no file", UpdateAction.OFFER_DOWNLOAD, UpdateLogic.decide(6, 5, null))
        assertEquals("newer, that file on disk", UpdateAction.OFFER_INSTALL, UpdateLogic.decide(6, 5, 6))
        assertEquals("feed > ready > installed", UpdateAction.DISCARD_READY_THEN_OFFER_DOWNLOAD, UpdateLogic.decide(7, 5, 6))
        assertEquals("ready = installed", UpdateAction.OFFER_DOWNLOAD, UpdateLogic.decide(6, 5, 5))
        assertEquals("ready < installed", UpdateAction.OFFER_DOWNLOAD, UpdateLogic.decide(6, 5, 4))
    }

    @Test
    fun resumePlanCoversEveryCase() {
        assertEquals(ResumePlan.RESTART, UpdateLogic.resumePlan(0, 200))
        assertEquals(ResumePlan.APPEND, UpdateLogic.resumePlan(1000, 206))
        assertEquals(ResumePlan.RESTART, UpdateLogic.resumePlan(1000, 200))
        assertEquals(ResumePlan.RESTART_ONCE, UpdateLogic.resumePlan(1000, 416))
        assertEquals(ResumePlan.RESTART_ONCE, UpdateLogic.resumePlan(0, 416))
        assertEquals("206 with nothing on disk is a fresh file", ResumePlan.RESTART, UpdateLogic.resumePlan(0, 206))
    }

    @Test
    fun localTestUrlIsOnlyLoopbackHttp() {
        assertTrue(UpdateLogic.isLocalTestUrl("http", "localhost"))
        assertTrue(UpdateLogic.isLocalTestUrl("http", "127.0.0.1"))
        assertFalse(UpdateLogic.isLocalTestUrl("http", "evil.com"))
        assertFalse(UpdateLogic.isLocalTestUrl("https", "localhost"))
    }

    @Test
    fun percentAndSizeText() {
        assertEquals(50, UpdateLogic.percent(50, 100))
        assertEquals(100, UpdateLogic.percent(200, 100))
        assertEquals(-1, UpdateLogic.percent(10, 0))
        assertEquals("1.5", UpdateLogic.megabytes(1_572_864))
        assertEquals("0.0", UpdateLogic.megabytes(0))
    }

    @Test
    fun trustedApkUrlRules() {
        assertTrue(UpdateLogic.isTrustedApkUrl("https", "github.com", false))
        assertTrue(UpdateLogic.isTrustedApkUrl("https", "objects.githubusercontent.com", false))
        assertFalse("http github", UpdateLogic.isTrustedApkUrl("http", "github.com", false))
        assertFalse("look-alike host", UpdateLogic.isTrustedApkUrl("https", "evilgithub.com", false))
        assertFalse("other host", UpdateLogic.isTrustedApkUrl("https", "example.com", false))
        assertFalse("loopback without test feed", UpdateLogic.isTrustedApkUrl("http", "127.0.0.1", false))
        assertTrue("loopback with test feed", UpdateLogic.isTrustedApkUrl("http", "127.0.0.1", true))
        assertFalse("other http host with test feed", UpdateLogic.isTrustedApkUrl("http", "evil.com", true))
    }
}
