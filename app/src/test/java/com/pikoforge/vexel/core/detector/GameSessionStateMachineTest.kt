package com.pikoforge.vexel.core.detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameSessionStateMachineTest {

    @Test
    fun initialStateIsIdle() {
        var now = 1000L
        val machine = GameSessionStateMachine(nowMs = { now })
        assertEquals(GameSessionState.IDLE, machine.getState())
        assertNull(machine.getCurrentPackage())
    }

    @Test
    fun debounceThenActiveUsingInjectedClock() {
        var now = 1000L
        val machine = GameSessionStateMachine(debounceMillis = 300L, graceMillis = 2000L, nowMs = { now })
        machine.onForegroundPackageChanged("com.game.example", false)
        assertEquals(GameSessionState.DEBOUNCING, machine.getState())
        assertEquals("com.game.example", machine.getCurrentPackage())

        now += 200L
        assertNull(machine.tick())
        assertEquals(GameSessionState.DEBOUNCING, machine.getState())

        now += 150L
        val transition = machine.tick()
        assertNotNull(transition)
        assertEquals(GameSessionState.ACTIVE, machine.getState())
    }

    @Test
    fun debounceResetsOnPackageChange() {
        var now = 1000L
        val machine = GameSessionStateMachine(debounceMillis = 500L, graceMillis = 2000L, nowMs = { now })
        machine.onForegroundPackageChanged("com.game.one", false)
        now += 300L
        machine.onForegroundPackageChanged("com.game.two", false)
        assertEquals(GameSessionState.DEBOUNCING, machine.getState())
        assertEquals("com.game.two", machine.getCurrentPackage())

        now += 300L
        assertNull(machine.tick())
        assertEquals(GameSessionState.DEBOUNCING, machine.getState())
    }

    @Test
    fun transientSystemIgnoredWhenIdle() {
        var now = 1000L
        val machine = GameSessionStateMachine(debounceMillis = 100L, graceMillis = 2000L, nowMs = { now })
        machine.onForegroundPackageChanged("com.android.systemui", true)
        assertEquals(GameSessionState.IDLE, machine.getState())
    }

    @Test
    fun activeToGraceThenRestoringOnTick() {
        var now = 1000L
        val machine = GameSessionStateMachine(debounceMillis = 100L, graceMillis = 500L, nowMs = { now })
        machine.onForegroundPackageChanged("com.game.example", false)
        now += 150L
        machine.tick()
        assertEquals(GameSessionState.ACTIVE, machine.getState())

        machine.onForegroundPackageChanged(null, false)
        assertEquals(GameSessionState.GRACE, machine.getState())

        now += 600L
        val transition = machine.tick()
        assertNotNull(transition)
        assertEquals(GameSessionState.RESTORING, machine.getState())
    }

    @Test
    fun graceResetsOnSamePackageReturn() {
        var now = 1000L
        val machine = GameSessionStateMachine(debounceMillis = 100L, graceMillis = 2000L, nowMs = { now })
        machine.onForegroundPackageChanged("com.game.example", false)
        now += 150L
        machine.tick()
        assertEquals(GameSessionState.ACTIVE, machine.getState())

        machine.onForegroundPackageChanged(null, false)
        assertEquals(GameSessionState.GRACE, machine.getState())

        now += 500L
        machine.onForegroundPackageChanged("com.game.example", false)
        assertEquals(GameSessionState.ACTIVE, machine.getState())
    }

    @Test
    fun restoreCompleteReturnsIdleAndRecordsTransitions() {
        var now = 1000L
        val machine = GameSessionStateMachine(debounceMillis = 100L, graceMillis = 2000L, nowMs = { now })
        machine.onForegroundPackageChanged("com.game.example", false)
        now += 150L
        machine.tick()
        machine.restoreComplete()
        assertEquals(GameSessionState.IDLE, machine.getState())
        assertTrue(machine.getTransitions().size >= 3)
    }
}
