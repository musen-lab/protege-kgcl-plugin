package edu.stanford.protege.kgcl;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.reasoner.OWLReasoner;

import java.util.concurrent.Callable;

import static edu.stanford.protege.kgcl.KgclToolContracts.*;

/** Checks an agent's proposal and opens it for human review without applying it. */
public final class ProposeKgclToolFactory implements AgentToolFactory<Proposal, ProposalResult> {
    private static final AgentToolDefinition<Proposal, ProposalResult> DEFINITION = new AgentToolDefinition<>(
            "propose_kgcl",
            "Propose changes to the active ontology as KGCL commands, one per line. Use full IRIs in angle "
                    + "brackets, looked up with search_entities. Problems are returned by line with hints; fix "
                    + "them and call again with the whole list. Valid proposals open in KGCL Review, where the "
                    + "user checks and applies them. This tool never applies changes.",
            Proposal.class, ProposalResult.class);

    @Override
    public AgentToolDefinition<Proposal, ProposalResult> getDefinition() { return DEFINITION; }

    @Override
    public AgentTool<Proposal, ProposalResult> createTool(OWLEditorKit editorKit) {
        return tool(() -> KgclAgentTools.onSwing(() -> new Context(
                        editorKit.getOWLModelManager().getActiveOntology(), editorKit.getOWLModelManager().getReasoner())),
                kgcl -> KgclAgentTools.onSwing(() -> {
                    KgclReviewTab.review(editorKit, kgcl, "Proposed in the chat");
                    return null;
                }));
    }

    record Context(OWLOntology ontology, OWLReasoner reasoner) {}
    interface ReviewOpener { void open(String kgcl) throws Exception; }

    /** Separates ontology preview from the desktop view, so the same tool can be tested without a window. */
    static AgentTool<Proposal, ProposalResult> tool(Callable<Context> context, ReviewOpener review) {
        return KgclAgentTools.tool(DEFINITION, input -> {
            if (input.kgcl() == null || input.kgcl().isBlank()) {
                throw new AgentToolException("INVALID_KGCL", "kgcl must be a non-empty string of KGCL commands.");
            }
            Context current = context.call();
            KgclChangeset changeset = KgclChangeset.prepare(input.kgcl(), current.ontology(), current.reasoner());
            KgclFeedback feedback = KgclFeedback.of(input.kgcl(), changeset, current.ontology());
            if (feedback.ok()) { review.open(input.kgcl()); }
            return feedback.toResult();
        });
    }
}
