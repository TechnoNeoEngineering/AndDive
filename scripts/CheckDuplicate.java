package dive;

import io.agents.pokeclaw.tool.ToolRegistry;
import io.agents.pokeclaw.tool.ToolResult;
import io.agents.pokeclaw.tool.impl.mobile.TapTool;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Run in an isolated JVM. The fake tap cannot interact with a device. */
public final class CheckDuplicate {
    private static final class Counter extends TapTool {
        int calls;

        @Override public ToolResult execute(Map<String, Object> args) {
            calls++;
            return ToolResult.success("simulated tap");
        }
    }

    public static void main(String[] args) {
        var registry = ToolRegistry.getInstance();
        var counter = new Counter();
        registry.register(counter);
        Flow.start(new AtomicBoolean());
        try {
            Flow.state().raw = "Tap once";
            var point = Map.of("x", 20, "y", 30);
            for (int i = 0; i < 2; i++) {
                Flow.capture("Same button");
                Flow.changes();
                Guard.execute(registry, "tap", point);
            }
            if (counter.calls != 1) {
                throw new AssertionError("Expected one dispatch on unchanged screen, saw " + counter.calls);
            }
        } finally {
            Flow.clear();
        }
    }
}
