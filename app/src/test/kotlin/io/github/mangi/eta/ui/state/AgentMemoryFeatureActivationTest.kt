package io.github.mangi.eta.ui.state

import android.content.Context
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.repository.AgentMemoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgentMemoryFeatureActivationTest {
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        Prefs.initLocal(context)
        Prefs.localAgentPreferences()?.edit()?.clear()?.commit()
        SettingsDataStore.init(context)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        scope.cancel()
        runBlocking { AgentMemoryRepository.setEnabled(false) }
        Prefs.localAgentPreferences()?.edit()?.clear()?.commit()
    }

    @Test
    fun openingEnabledMemoryRepairsDisabledReadAndWriteTools() = runBlocking {
        assertTrue(Prefs.setToolsEnabled(listOf("memory_get", "memory_write"), enabled = false))
        assertFalse(Prefs.isToolEnabled("memory_get"))
        assertFalse(Prefs.isToolEnabled("memory_write"))
        AgentMemoryRepository.setEnabled(true)

        val memory = AgentMemoryStore(context, scope)
        memory.refreshMemory()

        awaitCondition { !memory.memoryState.isLoading }
        assertTrue(memory.memoryState.enabled)
        assertTrue(memory.memoryState.readToolEnabled)
        assertTrue(memory.memoryState.writeToolEnabled)
        assertTrue(Prefs.isToolEnabled("memory_get"))
        assertTrue(Prefs.isToolEnabled("memory_write"))
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(2)
        }
        assertTrue("Timed out waiting for memory state", condition())
    }
}
