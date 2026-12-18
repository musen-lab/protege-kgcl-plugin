package edu.stanford.protege.kgcl;

/** Describes in one line what applying a {@link KgclChangeset} would do or did. */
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

    private static String count(int n, String noun) {
        return n + " " + noun + (n == 1 ? "" : "s");
    }
}
