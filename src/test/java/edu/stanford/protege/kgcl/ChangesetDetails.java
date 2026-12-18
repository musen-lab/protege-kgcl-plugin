package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.KGCLSyntaxError;
import org.incenp.obofoundry.kgcl.RejectedChange;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.function.Function;

/** A whole {@link KgclChangeset} as text, for tests to compare and to show when they fail. */
final class ChangesetDetails {

    private ChangesetDetails() {
    }

    /**
     * Lists every problem, then the changes without effect, then every OWL change ("+" added,
     * "-" removed). With syntax errors, lists only those.
     *
     * @param renderAxiom How to show an axiom; in Protégé, the user's chosen entity rendering.
     */
    static String details(KgclChangeset cs, Function<OWLAxiom, String> renderAxiom) {
        StringBuilder sb = new StringBuilder();
        for (KGCLSyntaxError error : cs.getSyntaxErrors()) {
            sb.append(error).append('\n');
        }
        if (!cs.getSyntaxErrors().isEmpty()) {
            return sb.toString();
        }
        for (String id : cs.getUnallocatedIds()) {
            sb.append("Unsupported automatic ID: ").append(id).append('\n');
        }
        for (RejectedChange rejected : cs.getRejectedChanges()) {
            sb.append("Rejected: ").append(cs.render(rejected.getChange())).append('\n')
              .append("    ").append(rejected.getReason()).append('\n');
        }
        for (KgclChangeset.Result result : cs.getResults()) {
            if (result.hasNoEffect()) {
                sb.append("No effect: ").append(cs.render(result.getChange())).append('\n')
                  .append(result.isAlreadyTrue() ? "    already true in the ontology\n"
                                                 : "    nothing to change: the entity may not exist, or this is already done\n");
            }
        }
        for (OWLOntologyChange change : cs.getOwlChanges()) {
            if (change.isAxiomChange()) {
                sb.append(change.isAddAxiom() ? "+ " : "- ").append(renderAxiom.apply(change.getAxiom()));
            } else {
                sb.append(change);
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
