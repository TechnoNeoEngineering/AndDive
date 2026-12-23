package dive

import android.app.Activity
import android.content.Context
import android.os.Looper
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.Message
import io.agents.pokeclaw.agent.llm.EngineHolder
import io.agents.pokeclaw.agent.llm.LocalConversationLease
import io.agents.pokeclaw.agent.llm.LocalModelRuntime
import java.util.WeakHashMap

/** One live native conversation per engine. Never hold the monitor across native calls. */
object Sessions {
    private const val TIMEOUT_NS = 12_000_000_000L
    private val monitor = Object()
    private val queue = ArrayDeque<Any>()
    private val configs = WeakHashMap<Conversation, ConversationConfig>()
    private val retired = WeakHashMap<Conversation, ConversationConfig>()
    private var owner: Conversation? = null
    private var creator: Thread? = null
    private var sending = false
    private var closing = false
    private var closePending = false
    private var chat = false

    private fun busy(): Nothing = error("Local model session already in use")

    @JvmStatic fun conflict(message: String?): Boolean {
        val text = message?.lowercase() ?: return false
        return "session already exists" in text || "session already in use" in text ||
            "only one session is supported" in text
    }

    fun resumeConfig(c: Conversation?) = synchronized(monitor) {
        Manager.touch()
        retired[c]
    }

    fun skipCompact() = synchronized(monitor) {
        Power.active() || creator != null || closing || sending || closePending ||
            owner != null || Manager.state != "Loaded"
    }

    @JvmStatic fun releaseIdle(stamp: Long): Boolean {
        val idle = synchronized(monitor) {
            if (Power.active() || creator != null || closing || sending || closePending ||
                queue.isNotEmpty() || Manager.last != stamp) return false
            val current = owner
            if (current != null) {
                if (!chat) return false
                retired[current] = configs[current] ?: return false
            }
            owner = null
            chat = false
            creator = Thread.currentThread()
            current
        }
        try {
            try { idle?.close() } finally { EngineHolder.close() }
            return true
        } finally { bind(null, false) }
    }

    private fun await(deadline: Long) {
        val millis = (deadline - System.nanoTime()) / 1_000_000
        if (millis <= 0 || Looper.getMainLooper() == Looper.myLooper()) busy()
        try { monitor.wait(minOf(millis, 150L)) }
        catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            busy()
        }
    }

    fun beforeTask() {
        if (!Power.active() && Flow.local.get() == null) return
        val deadline = System.nanoTime() + TIMEOUT_NS
        val idle = synchronized(monitor) {
            while (chat && owner != null && sending) await(deadline)
            val current = owner ?: return
            if (!chat || closing || closePending) return
            retired[current] = configs[current] ?: return
            closePending = true
            current
        }
        close(idle)
    }

    private fun enter(ui: Boolean) = synchronized(monitor) {
        val ticket = Any()
        val deadline = System.nanoTime() + TIMEOUT_NS
        queue.addLast(ticket)
        try {
            while (true) {
                if (ui && Power.active()) busy()
                if (queue.first() === ticket && creator == null && owner == null && !closing) {
                    creator = Thread.currentThread()
                    break
                }
                await(deadline)
            }
        } finally {
            queue.remove(ticket)
            monitor.notifyAll()
        }
    }

    private fun bind(c: Conversation?, ui: Boolean) = synchronized(monitor) {
        Manager.touch()
        creator = null
        owner = c
        chat = ui && c != null
        monitor.notifyAll()
    }

    fun open(runtime: LocalModelRuntime, context: Context, path: String, config: ConversationConfig,
             cpu: Boolean, retries: Int): LocalConversationLease {
        val ui = context is Activity
        Manager.touch()
        if (!ui) beforeTask()
        enter(ui)
        var created: Conversation? = null
        try {
            val lease = runtime.openManaged(context, path, config, cpu, retries)
            if (ui && Power.active()) {
                lease.conversation.close()
                busy()
            }
            created = lease.conversation
            if (ui) synchronized(monitor) { configs[lease.conversation] = config }
            else if (Flow.local.get() != null) Guard.backend(context, lease.backendLabel)
            return lease
        } finally { bind(created, ui) }
    }

    fun compact(engine: Engine, config: ConversationConfig): Conversation {
        enter(true)
        var created: Conversation? = null
        try {
            if (Power.active() || Manager.state != "Loaded") busy()
            return engine.createConversation(config).also { created = it }
        } finally { bind(created, true) }
    }

    fun send(c: Conversation?, text: String, options: Map<String, Any> = emptyMap()): Message {
        if (c == null) busy()
        synchronized(monitor) {
            if (owner !== c || closing || sending || closePending || chat && Power.active()) busy()
            sending = true
        }
        val started = System.nanoTime()
        try { return c.sendMessage(text, options) }
        finally {
            val release = synchronized(monitor) {
                Manager.touch()
                sending = false
                monitor.notifyAll()
                closePending
            }
            if (release) close(c)
            Guard.timing(started)
        }
    }

    fun close(c: Conversation?) {
        if (c == null) return
        synchronized(monitor) {
            if (owner !== c || closing) return
            if (sending) { closePending = true; return }
            closing = true
        }
        try { c.close() } finally {
            synchronized(monitor) {
                owner = null
                closing = false
                closePending = false
                chat = false
                monitor.notifyAll()
            }
        }
    }

    fun checkReset() = synchronized(monitor) {
        if (owner != null || sending || closing || creator?.let { it !== Thread.currentThread() } == true) busy()
    }
}
