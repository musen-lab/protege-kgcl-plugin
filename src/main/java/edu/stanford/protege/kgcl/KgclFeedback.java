package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.KGCLSyntaxError;
import org.incenp.obofoundry.kgcl.model.NodeCreation;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.parameters.Imports;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static edu.stanford.protege.kgcl.JsonText.str;

/**
 * The KGCL plugin's verdict on a KGCL text, translated into JSON the model can act on.
 *
 * Why: for "create node ..." kgcl-java's parser says "token recognition error at: 'node '", which
 * does not say what to write instead, and a line that depends on it is reported as a separate
 * rejection; in a recorded run the model resent the same text five times. Here every problem gets a kind, the
 * line's text, the parser's own messages (kept verbatim), and a hint for the cases we know.
 * Unknown messages still pass through, with kind "syntax" or "rejected" and a generic hint.
 *
 * Everything here reads the changeset and the ontology; nothing is applied. No UI and no AI
 * library: the tool works with any agent the tool registry serves.
 */
final class KgclFeedback {

    /** One problem on one input line. {@code dependsOn} is the earlier line it fails because of, or 0. */
    record Problem(int line, String kind, String text, List<String> parser, int dependsOn, String hint) {
    }

    private static final Pattern IRI_IN_ANGLES = Pattern.compile("<([^>\\s]+)>");
    // "create class <X> ...", "create annotation property <X> ...", also the spec's "create node <X>".
    private static final Pattern CREATION = Pattern.compile(
            "^\\s*create\\s+(?:annotation\\s+property|\\w+)\\s+<([^>\\s]+)>");
    private static final Pattern CREATE_NODE = Pattern.compile("^\\s*create\\s+node\\b");

    static final String HINT_CREATE_NODE = "kgcl-java has no 'create node'. Write: create class <IRI> 'label' "
            + "(or create relation, create instance, create annotation property).";
    static final String HINT_SYNTAX = "This line does not parse. Compare it with the examples: one command per "
            + "line, entities as <full IRI>, labels in 'single quotes'.";
    static final String HINT_DEPENDS = "This line fails only because line %d failed. Fix line %d and keep this "
            + "line as it is.";
    // run5: an earlier version ended "... or create it on an earlier line with create class", and the
    // model created made-up classes instead of looking them up. Creating is for what the user asked.
    static final String HINT_UNKNOWN = "<%s> is not in the ontology. Look it up with search_entities, one name at a "
            + "time, and use the IRI it returns. Create a new entity only if the user asked for one.";
    static final String HINT_NAMESPACE = "No entity in the ontology uses the namespace %s, so this IRI is probably made "
            + "up. New entities go in the ontology's own namespace, like %s. Look up a related entity with "
            + "search_entities to see it.";
    static final String HINT_ALREADY_TRUE = "The ontology already says this. Remove the line.";
    static final String HINT_ALREADY_EXISTS = "<%s> already exists. Do not create it; use it as it is.";
    static final String HINT_REJECTED = "Read the parser message, then fix the line or remove it.";
    static final String HINT_NO_EFFECT = "Together these lines change nothing. Check what the user asked for.";

    private final List<Problem> problems;
    private final int changes;
    private final int axiomChanges;

    private KgclFeedback(List<Problem> problems, int changes, int axiomChanges) {
        this.problems = problems;
        this.changes = changes;
        this.axiomChanges = axiomChanges;
    }

    /** No problems: the list can open in the Review tab. */
    boolean ok() {
        return problems.isEmpty();
    }

    List<Problem> problems() {
        return problems;
    }

    static KgclFeedback of(String kgcl, KgclChangeset changeset, OWLOntology ontology) {
        // Same numbering as KgclChangeset: 1-based physical lines, a byte-order mark dropped.
        String[] lines = (kgcl.startsWith("﻿") ? kgcl.substring(1) : kgcl).split("\r?\n", -1);

        // Syntax errors: kgcl-java may report several for one line; keep them together, in order.
        Map<Integer, List<String>> syntax = new TreeMap<>();
        for (KGCLSyntaxError e : changeset.getSyntaxErrors()) {
            syntax.computeIfAbsent(e.getLine(), k -> new ArrayList<>()).add(e.getMessage());
        }

        // Entities that a failed line was meant to create: a later line using them fails because of it.
        Map<String, Integer> failedCreations = new HashMap<>();
        for (int line : syntax.keySet()) {
            Matcher m = CREATION.matcher(textOf(lines, line));
            if (m.find()) {
                failedCreations.putIfAbsent(m.group(1), line);
            }
        }

        TreeMap<Integer, Problem> byLine = new TreeMap<>();
        syntax.forEach((line, messages) -> {
            String text = textOf(lines, line);
            String hint = CREATE_NODE.matcher(text).find() ? HINT_CREATE_NODE : HINT_SYNTAX;
            byLine.put(line, new Problem(line, "syntax", text, messages, 0, hint));
        });

        for (KgclChangeset.Result r : changeset.getResults()) {
            int line = r.getLine();
            String text = textOf(lines, line);
            if (r.getChange() instanceof NodeCreation) {
                String id = ((NodeCreation) r.getChange()).getAboutNode().getId();
                if (ontology.containsEntityInSignature(IRI.create(id), Imports.INCLUDED)) {
                    byLine.putIfAbsent(line, new Problem(line, "already_exists", text, List.of(), 0,
                            String.format(HINT_ALREADY_EXISTS, id)));
                    continue;
                }
                // run5: the model invented <http://example.org#...> IRIs; every check passed.
                String namespace = IRI.create(id).getNamespace();
                if (!namespacesOf(ontology).contains(namespace) && !isInOwnNamespace(id, ontology)) {
                    byLine.putIfAbsent(line, new Problem(line, "unfamiliar_namespace", text, List.of(), 0,
                            String.format(HINT_NAMESPACE, namespace, usualNamespace(ontology))));
                    continue;
                }
            }
            if (r.isRejected()) {
                byLine.putIfAbsent(line, rejection(line, text, r.getRejectionReason(), failedCreations));
            } else if (r.isAlreadyTrue()) {
                byLine.putIfAbsent(line, new Problem(line, "already_true", text, List.of(), 0, HINT_ALREADY_TRUE));
            }
        }

        List<Problem> problems = new ArrayList<>(byLine.values());
        if (problems.isEmpty() && !changeset.canApply()) {
            problems.add(new Problem(0, "no_effect", "", List.of(), 0, HINT_NO_EFFECT));
        }
        return new KgclFeedback(problems, changeset.getChanges().size(), changeset.getOwlChanges().size());
    }

    private static Problem rejection(int line, String text, String reason, Map<String, Integer> failedCreations) {
        List<String> parser = reason == null ? List.of() : List.of(reason);
        if (reason != null && reason.contains("not found in signature")) {
            Matcher m = IRI_IN_ANGLES.matcher(reason);
            if (m.find()) {
                Integer failed = failedCreations.get(m.group(1));
                if (failed != null && failed < line) {
                    return new Problem(line, "depends_on_failed_line", text, parser, failed,
                            String.format(HINT_DEPENDS, failed, failed));
                }
                return new Problem(line, "unknown_entity", text, parser, 0, String.format(HINT_UNKNOWN, m.group(1)));
            }
        }
        return new Problem(line, "rejected", text, parser, 0, HINT_REJECTED);
    }

    /** Namespaces of the entities in the ontology and its imports, built-ins left out. */
    static Set<String> namespacesOf(OWLOntology ontology) {
        Set<String> namespaces = new HashSet<>();
        ontology.signature(Imports.INCLUDED).filter(e -> !e.isBuiltIn())
                .forEach(e -> namespaces.add(e.getIRI().getNamespace()));
        return namespaces;
    }

    /**
     * Whether an IRI is under the ontology's own IRI: {@code <ontology>#...} or {@code <ontology>/...}.
     * A new ontology has no entities yet, so its own IRI is the only sign of where they belong.
     */
    static boolean isInOwnNamespace(String id, OWLOntology ontology) {
        return ontology.getOntologyID().getOntologyIRI().map(IRI::toString)
                .filter(own -> own.endsWith("#") || own.endsWith("/")
                        ? id.startsWith(own) : id.startsWith(own + "#") || id.startsWith(own + "/"))
                .isPresent();
    }

    /** {@code <ontology>#}, where Protégé also puts new entities by default; "(none)" without an IRI. */
    private static String ownNamespace(OWLOntology ontology) {
        return ontology.getOntologyID().getOntologyIRI().map(IRI::toString)
                .map(own -> own.endsWith("#") || own.endsWith("/") ? own : own + "#").orElse("(none)");
    }

    /**
     * The namespace most of the ontology's own classes use: where new ones should go. Without any
     * classes, the ontology's own.
     */
    static String usualNamespace(OWLOntology ontology) {
        Map<String, Long> counts = new HashMap<>();
        ontology.classesInSignature(Imports.EXCLUDED).filter(c -> !c.isBuiltIn())
                .forEach(c -> counts.merge(c.getIRI().getNamespace(), 1L, Long::sum));
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElseGet(() -> ownNamespace(ontology));
    }

    private static String textOf(String[] lines, int line) {
        return line >= 1 && line <= lines.length ? lines[line - 1].strip() : "";
    }

    /** Typed feedback for the JSON service; legacy JSON formatting remains for comparison tests. */
    KgclToolContracts.ProposalResult toResult() {
        return new KgclToolContracts.ProposalResult(ok() ? "opened_for_review" : "problems", ok(),
                changes, axiomChanges, problems.stream().map(p -> new KgclToolContracts.Problem(
                        p.line(), p.kind(), p.text(), p.parser(), p.dependsOn(), p.hint())).toList(),
                ok() ? "The list is in KGCL Review. Ask the user to check and apply it. Nothing has been applied."
                     : "Fix the lines with problems and call propose_kgcl again with the whole list. Nothing was opened or applied.");
    }

    /** The answer for the model. The tool's result description in the registry describes this shape. */
    String toJson() {
        StringBuilder b = new StringBuilder();
        if (ok()) {
            b.append("{\"status\":\"opened_for_review\",\"changes\":").append(changes)
                    .append(",\"axiom_changes\":").append(axiomChanges)
                    .append(",\"next\":").append(str("Tell the user the list is in the KGCL Review tab, to check and "
                            + "apply there. Nothing has been applied yet.")).append('}');
            return b.toString();
        }
        b.append("{\"status\":\"problems\",\"opened\":false,\"problems\":[");
        for (int i = 0; i < problems.size(); i++) {
            Problem p = problems.get(i);
            if (i > 0) {
                b.append(',');
            }
            b.append('{');
            if (p.line() > 0) {
                b.append("\"line\":").append(p.line()).append(',');
            }
            b.append("\"kind\":").append(str(p.kind()));
            if (!p.text().isEmpty()) {
                b.append(",\"text\":").append(str(p.text()));
            }
            if (!p.parser().isEmpty()) {
                b.append(",\"parser\":[");
                for (int k = 0; k < p.parser().size(); k++) {
                    b.append(k > 0 ? "," : "").append(str(p.parser().get(k)));
                }
                b.append(']');
            }
            if (p.dependsOn() > 0) {
                b.append(",\"depends_on\":").append(p.dependsOn());
            }
            b.append(",\"hint\":").append(str(p.hint())).append('}');
        }
        b.append("],\"next\":").append(str("Fix the lines with problems and call propose_kgcl again with the whole "
                + "list. Nothing was opened or applied.")).append('}');
        return b.toString();
    }
}
