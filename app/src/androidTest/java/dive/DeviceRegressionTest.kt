package dive

import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litertlm.ConversationConfig
import io.agents.pokeclaw.ClawApplication
import io.agents.pokeclaw.TaskSessionPhase
import io.agents.pokeclaw.agent.AgentCallback
import io.agents.pokeclaw.agent.llm.EngineHolder
import io.agents.pokeclaw.agent.llm.LocalModelRuntime
import io.agents.pokeclaw.agent.llm.ModelConfigRepository
import io.agents.pokeclaw.channel.Channel
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Explicit opt-in only. Uses real apps and the test device's selected local model. */
class DeviceRegressionTest {
    private val args = InstrumentationRegistry.getArguments()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun requireTestDevice() {
        assumeTrue(args.getString("anddiveDevice") == "yes")
        check(!ClawApplication.appViewModelInstance.isTaskRunning())
    }

    private fun openLease() = LocalModelRuntime.openConversation(
        context, ModelConfigRepository.snapshot().local.modelPath.also { check(it.isNotBlank()) },
        ConversationConfig(), maxRetries = 1
    )

    private fun runCommand(command: String, events: MutableList<String>): String {
        val callback = Proxy.newProxyInstance(
            AgentCallback::class.java.classLoader, arrayOf(AgentCallback::class.java)
        ) { _, method, values ->
            if (method.name == "onToolCall") events.add(values!![2] as String)
            null
        } as AgentCallback
        val stop = AtomicBoolean()
        Flow.start(stop)
        return try { requireNotNull(Guard.begin(command, stop, callback)) }
        finally { Flow.clear() }
    }

    @Test fun switchAppsWithExclusiveNativeSession() {
        val labels = args.getString("labels", "Settings,Calculator").split(',').map { it.trim() }
        require(labels.size == 2 && !labels[0].equals(labels[1], true))
        require(labels.all { Launch.name("Open $it") == it && !Messaging.targeted("Open $it") })
        try {
            repeat(100) { i ->
                val label = labels[i % 2]
                val lease = openLease()
                try {
                    val events = mutableListOf<String>()
                    assertEquals("Opened $label and verified its active window.",
                        runCommand("Open $label", events))
                    assertEquals(1, events.count { it.startsWith("Opening ") })
                } finally { Sessions.close(lease.conversation) }
            }
        } finally { EngineHolder.close() }
    }

    @Test fun stopAcknowledgementOnMainThread() {
        val vm = ClawApplication.appViewModelInstance
        val store = vm.taskSessionStore
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            check(store.tryAcquire("stop-probe", Channel.LOCAL, "Stop probe"))
            try {
                val start = System.nanoTime()
                vm.stopTask()
                assertEquals(TaskSessionPhase.STOPPING, store.snapshot().phase)
                assertTrue(System.nanoTime() - start < 200_000_000L)
            } finally { store.release() }
        }
    }

    @Test fun twentyGpuInitializationsWithoutFallback() {
        EngineHolder.close()
        repeat(20) {
            try {
                val lease = openLease()
                try { assertEquals("GPU", lease.backendLabel) }
                finally { Sessions.close(lease.conversation) }
            } finally { EngineHolder.close() }
        }
    }

    @Test fun youtubePlaybackWithNoRepeatedTap() {
        val queries = requireNotNull(args.getString("queries")).split('|')
        require(queries.size >= 20 && queries.all { it.isNotBlank() })
        var verified = 0
        for (query in queries) {
            val command = "Search YouTube for $query and play the first result"
            require(Video.query(command) == query)
            val events = mutableListOf<String>()
            val result = runCommand(command, events)
            val taps = events.count { it == "Checking playback" }
            assertTrue(taps <= 1)
            if (result.startsWith("Verified playback in ") && result.endsWith("for the selected video.")) {
                assertEquals(1, taps)
                verified++
            }
        }
        assertTrue("$verified of ${queries.size} verified", verified * 100 >= queries.size * 95)
    }
}
