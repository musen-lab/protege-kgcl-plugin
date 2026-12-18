package edu.stanford.protege.kgcl;

import org.protege.editor.owl.model.ChangeListMinimizer;
import org.protege.editor.owl.model.OWLModelManager;

/** Applies a prepared change list in Protégé, for the review view. */
final class KgclApplier {

    /** Whether the ontology was changed, and the message to show. */
    record Outcome(boolean applied, String message) {
    }

    private KgclApplier() {
    }

    /**
     * Applies the changes that can be applied (rejected lines are skipped) as one edit, which
     * Edit → Undo takes back. Applies nothing if anything stops the list (see
     * {@link KgclChangeset#canApply()}).
     *
     * @throws RuntimeException If Protégé could not apply the changes.
     */
    static Outcome apply(OWLModelManager modelManager, KgclChangeset cs) {
        if (!cs.canApply()) {
            return new Outcome(false, "Nothing applied. " + ChangesetReport.summary(cs));
        }
        // Protégé applies the changes after the same minimisation, so this is what it will apply.
        int applied = new ChangeListMinimizer().getMinimisedChanges(cs.getOwlChanges()).size();
        if (applied > 0) {
            modelManager.applyChanges(cs.getOwlChanges());
        }
        return new Outcome(applied > 0, ChangesetReport.applied(cs, applied));
    }
}
