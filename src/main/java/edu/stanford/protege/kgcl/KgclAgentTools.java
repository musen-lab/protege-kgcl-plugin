package edu.stanford.protege.kgcl;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;

import javax.swing.SwingUtilities;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Small helpers for typed tools and access to desktop state. */
final class KgclAgentTools {
    private KgclAgentTools() {}

    interface Call<I, O> { O execute(I input) throws Exception; }

    static <I, O> AgentTool<I, O> tool(AgentToolDefinition<I, O> definition, Call<I, O> call) {
        return new AgentTool<>() {
            public AgentToolDefinition<I, O> getDefinition() { return definition; }
            public O execute(I input) throws Exception { return call.execute(input); }
        };
    }

    /** Waits for desktop work to finish, so tools report view-opening failures to the caller. */
    static <T> T onSwing(Callable<T> call) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) { return call.call(); }
        FutureTask<T> task = new FutureTask<>(call);
        SwingUtilities.invokeAndWait(task);
        try { return task.get(); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof Exception cause) { throw cause; }
            if (e.getCause() instanceof Error cause) { throw cause; }
            throw new IllegalStateException(e.getCause());
        }
    }
}
