package com.andrerinas.openheadunit.tabruta

import org.junit.Assert.*
import org.junit.Test

class ServerMenuTest {
    private val start = setOf(ServerButton.START)
    private val stop = setOf(ServerButton.STOP)
    private val more = setOf(ServerButton.MORE)

    @Test fun startNeverStopsAndStopNeverStartsAnAlreadyCorrectServer() {
        assertEquals(MenuStep.RUNNING, ServerMenu(ServerAction.START).step(0, stop))
        assertEquals(MenuStep.STOPPED, ServerMenu(ServerAction.STOP).step(0, start))
        val request = ServerMenu(ServerAction.START)
        assertEquals(MenuStep.START, request.step(0, start))
        assertEquals(MenuStep.WAIT, request.step(1, start))
        assertEquals(MenuStep.RUNNING, request.step(600, start))
    }

    @Test fun clearTheBlockedServerOnlyOnceAndWaitForItsMenuToChange() {
        val menu = ServerMenu(ServerAction.RESTART)
        assertEquals(MenuStep.MORE, menu.step(10, more))
        assertEquals(MenuStep.WAIT, menu.step(150, more))
        assertEquals(MenuStep.STOP, menu.step(260, stop))
        assertEquals(MenuStep.WAIT, menu.step(261, stop))
        assertEquals(MenuStep.WAIT, menu.step(850, start))
        assertEquals(MenuStep.MORE, menu.step(1260, more))
        assertEquals(MenuStep.WAIT, menu.step(1500, stop))
        assertEquals(MenuStep.START, menu.step(1600, start))
        assertEquals(MenuStep.RUNNING, menu.step(2050, stop))
    }

    @Test fun shutdownRequiresAnObservedStoppedMenu() {
        val menu = ServerMenu(ServerAction.STOP)
        assertEquals(MenuStep.STOP, menu.step(0, stop))
        assertEquals(MenuStep.WAIT, menu.step(220, start))
        assertEquals(MenuStep.MORE, menu.step(700, more))
        assertEquals(MenuStep.WAIT, menu.step(925, stop))
        assertEquals(MenuStep.STOPPED, menu.step(980, start))
    }

    @Test fun missingOrAmbiguousItemsNeverCauseASelection() {
        for (goal in ServerAction.entries) {
            assertEquals(MenuStep.ABORT, ServerMenu(goal).step(0, start + stop))
            assertEquals(MenuStep.WAIT, ServerMenu(goal).step(0, emptySet()))
        }
    }

    @Test fun matchTheInstalledCommandsOnlyNeverNotificationOrDeveloperConsent() {
        val labels = ServerLabels.fromResources(null)
        for (text in listOf("Iniciar servidor de la unidad principal", "Iniciar servidor unidad princ.",
            "Server für Infotainmentsystem starten", "Start head unit server"))
            assertEquals(ServerButton.START, labels.match(text))
        for (text in listOf("Parar servidor unidad principal", "Detener serv. unidad principal",
            "Server für Infotainmentsystem stoppen", "Stop head unit server"))
            assertEquals(ServerButton.STOP, labels.match(text))
        for (text in listOf("Más opciones", "More options", "Weitere Optionen"))
            assertEquals(ServerButton.MORE, labels.match(text))
        for (text in listOf("Head unit server running", "Sí", "Versión", "Aceptar",
            "Developer settings", "Stop head unit server now", "Start", "More", "", null))
            assertNull(labels.match(text))
    }
}
