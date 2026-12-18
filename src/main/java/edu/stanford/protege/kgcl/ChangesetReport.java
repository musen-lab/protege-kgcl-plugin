package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.KGCLSyntaxError;
import org.incenp.obofoundry.kgcl.RejectedChange;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.function.Function;

/** Describes a {@link KgclChangeset} in words: a one-line summary and a detailed listing. */
final class ChangesetReport {

    private ChangesetReport() {
    }

    static String summary(KgclChangeset cs) {
        if (!cs.getSyntaxErrors().isEmpty()) {
            return count(cs.getSyntaxErrors().size(), "syntax error") + ". Nothing can be applied.";
        }
        if (!cs.getUnallocatedIds().isEmpty()) {
            return "AUTOID: identifiers are not supported yet. Nothing can be applied.";
        }
        if (cs.getChanges().isEmpty()) {
            return "Nothing to apply.";
        }
        String summary = count(cs.getChanges().size(), "KGCL change") + " → "
                + count(cs.getOwlChanges().size(), "OWL change");
        if (!cs.getRejectedChanges().isEmpty()) {
            summary += ". " + count(cs.getRejectedChanges().size(), "rejected change")
                    + (cs.canApply() ? " will be skipped" : "");
        }
        long noEffect = cs.getResults().stream().filter(KgclChangeset.Result::hasNoEffect).count();
        if (noEffect > 0) {
            summary += ". " + count((int) noEffect, "change") + (noEffect == 1 ? " has" : " have") + " no effect";
        }
        return summary + ".";
    }

    /** The summary shown after Check: says that nothing has been changed yet, when there is something to apply. */
    static String preview(KgclChangeset cs) {
        return cs.canApply() ? "Preview: " + summary(cs) + " Nothing changes until you click Apply." : summary(cs);
    }

    /**
     * The status after Apply.
     *
     * @param appliedOwlChanges How many OWL changes Protégé applied, after its own minimisation.
     */
    static String applied(KgclChangeset cs, int appliedOwlChanges) {
        if (appliedOwlChanges == 0) {
            return "Nothing applied: the changes cancel each other out.";
        }
        int changing = (int) cs.getResults().stream().filter(result -> !result.getOwlChanges().isEmpty()).count();
        String status = "Applied: " + count(changing, "KGCL change") + " → "
                + count(appliedOwlChanges, "OWL change") + ".";
        int rejected = cs.getRejectedChanges().size();
        if (rejected > 0) {
            status += " " + count(rejected, "rejected change") + (rejected == 1 ? " was" : " were") + " skipped.";
        }
        return status + " Edit → Undo reverts it.";
    }

    static String applyFailed(RuntimeException e) {
        return "Could not apply the changes: " + e.getMessage() + ". See the log for details.";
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
            // Nothing can be applied, so the Apply dialog shows only what to fix.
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

    private static String count(int n, String noun) {
        return n + " " + noun + (n == 1 ? "" : "s");
    }
}
