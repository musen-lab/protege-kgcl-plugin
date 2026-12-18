package edu.stanford.protege.kgcl;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import org.protege.ai.api.ToolNullable;

import java.util.List;

/** Arguments and results shared with the agent tool registry. */
public final class KgclToolContracts {
    private KgclToolContracts() {}

    /** A KGCL proposal, with one command per line. */
    public record Proposal(String kgcl) {}

    /** A problem the model can correct before opening a review. */
    public record Problem(int line, String kind, String text, List<String> parser, int dependsOn, String hint) {
        public Problem { parser = List.copyOf(parser); }
    }

    /** Proposal feedback. Opening a review never applies changes. */
    public record ProposalResult(String status, boolean opened, int changes, int axiomChanges,
                                 List<Problem> problems, String next) {
        public ProposalResult { problems = List.copyOf(problems); }
    }

    /** No arguments are needed to list available KGCL files. */
    public record NoArguments() {}

    /** What is in KGCL Review now. {@code hidden} lines are in the list but not shown to the user. */
    public record ReviewState(String status, @ToolNullable String source, int lines, int willApply, int applied,
                              int withErrors, int hidden, String next) {
        static final ReviewState EMPTY = new ReviewState("empty", null, 0, 0, 0, 0, 0,
                "No list is in KGCL Review. One that was there was never applied if its changes are not in the ontology: "
                        + "propose it again.");
    }

    /** A KGCL file offered to the user. */
    public record FileChoice(String name, String folder, String location, boolean recent, boolean nextToOntology) {}

    /** Available files and instructions for selecting one. */
    public record FileList(List<FileChoice> files, String next) {
        public FileList { files = List.copyOf(files); }
    }

    /** A listed location, or no location to show the file chooser. */
    public record OpenFile(@JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String location) {}

    /** Whether a file was opened for review; no changes have been applied. */
    public record OpenResult(String status, @ToolNullable String file, long lines, String next) {}
}
