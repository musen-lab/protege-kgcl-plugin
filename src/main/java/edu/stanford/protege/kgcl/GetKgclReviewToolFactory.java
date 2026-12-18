package edu.stanford.protege.kgcl;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

import static edu.stanford.protege.kgcl.KgclToolContracts.*;

/** Tool "get_kgcl_review": whether a list waits in KGCL Review or was applied. It changes nothing. */
public final class GetKgclReviewToolFactory implements AgentToolFactory<NoArguments, ReviewState> {

    private static final AgentToolDefinition<NoArguments, ReviewState> DEFINITION = new AgentToolDefinition<>(
            "get_kgcl_review", "Tells what is in KGCL Review now: whether a list waits there, was applied, or none is "
                    + "there, and how many of its lines are hidden from the user. Call it before saying that a list "
                    + "is waiting or applied, before proposing the next part, and when the user says the review is empty.",
            NoArguments.class, ReviewState.class);

    @Override
    public AgentToolDefinition<NoArguments, ReviewState> getDefinition() { return DEFINITION; }

    @Override
    public AgentTool<NoArguments, ReviewState> createTool(OWLEditorKit editorKit) {
        return KgclAgentTools.tool(DEFINITION, input -> KgclAgentTools.onSwing(() ->
                KgclReviews.viewOf(editorKit) instanceof KgclReviewView view ? view.state() : ReviewState.EMPTY));
    }
}
