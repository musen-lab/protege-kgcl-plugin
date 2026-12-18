package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.AutoIDAllocator;
import org.incenp.obofoundry.kgcl.KGCLReader;
import org.incenp.obofoundry.kgcl.KGCLSyntaxError;
import org.incenp.obofoundry.kgcl.KGCLTextTranslator;
import org.incenp.obofoundry.kgcl.RejectedChange;
import org.incenp.obofoundry.kgcl.model.Change;
import org.incenp.obofoundry.kgcl.model.EdgeCreation;
import org.incenp.obofoundry.kgcl.model.NodeCreation;
import org.incenp.obofoundry.kgcl.model.NodeObsoletion;
import org.incenp.obofoundry.kgcl.owl.DirectOWLTranslator;
import org.incenp.obofoundry.kgcl.owl.OntologyBasedLabelResolver;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAnnotationValue;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLDocumentFormat;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.PrefixManager;
import org.semanticweb.owlapi.model.RemoveAxiom;
import org.semanticweb.owlapi.model.parameters.Imports;
import org.semanticweb.owlapi.reasoner.OWLReasoner;
import org.semanticweb.owlapi.util.DefaultPrefixManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;

/**
 * A KGCL text parsed and translated into OWL changes for one ontology, without applying them.
 * Create one with {@link #prepare}, then apply {@link #getOwlChanges()} (in Protégé, with
 * {@code OWLModelManager.applyChanges}). Each KGCL change has a {@link Result}: its OWL changes,
 * the reason it was rejected, or that it would not change the ontology.
 */
public final class KgclChangeset {

    private final List<KGCLSyntaxError> syntaxErrors;
    private final List<Change> changes;
    private final List<Integer> lines;
    private final List<OWLOntologyChange> owlChanges;
    private final List<RejectedChange> rejectedChanges;
    private final List<Result> results;
    private final Set<String> unallocatedIds;
    private final PrefixManager prefixManager;

    private KgclChangeset(List<KGCLSyntaxError> syntaxErrors, List<Change> changes, List<Integer> lines,
                          List<Result> results, List<RejectedChange> rejectedChanges,
                          Set<String> unallocatedIds, PrefixManager prefixManager) {
        this.syntaxErrors = Collections.unmodifiableList(syntaxErrors);
        this.changes = Collections.unmodifiableList(changes);
        this.lines = Collections.unmodifiableList(lines);
        this.results = Collections.unmodifiableList(results);
        List<OWLOntologyChange> owlChanges = new ArrayList<>();
        results.forEach(r -> owlChanges.addAll(r.owlChanges));
        this.owlChanges = Collections.unmodifiableList(owlChanges);
        this.rejectedChanges = Collections.unmodifiableList(rejectedChanges);
        this.unallocatedIds = Collections.unmodifiableSet(unallocatedIds);
        this.prefixManager = prefixManager;
    }

    /**
     * Parses and translates KGCL text against an ontology. The whole text is translated before
     * anything is applied: a line sees the entities that earlier lines create, but not the axioms
     * they add or remove. A line that would act on something an earlier line removed is rejected.
     *
     * @param kgcl     The KGCL instructions.
     * @param ontology The ontology the changes are meant for. It is only read.
     * @param reasoner A reasoner over that ontology; only some changes need it (deepen, shallow).
     * @throws java.util.concurrent.CancellationException If the thread is interrupted.
     */
    public static KgclChangeset prepare(String kgcl, OWLOntology ontology, OWLReasoner reasoner) {
        PrefixManager prefixManager = prefixesOf(ontology);
        // A byte-order mark (written by some Windows editors) would be a syntax error.
        String text = kgcl.startsWith("\uFEFF") ? kgcl.substring(1) : kgcl;
        // Read line by line, so that each change knows its line and an error does not hide the
        // other lines: KGCL-Java gives a change no line, and reads nothing from a text with an error.
        KGCLReader reader = new KGCLReader();
        reader.setPrefixManager(prefixManager);
        reader.setLabelResolver(new OntologyBasedLabelResolver(ontology));
        List<KGCLSyntaxError> errors = new ArrayList<>();
        List<Integer> lines = new ArrayList<>();
        for (KgclLines.Line line : KgclLines.split(text)) {
            checkCancelled();
            int errorsBefore = reader.getErrors().size();
            // KGCL-Java's grammar wants every line ended.
            reader.read(line.text + "\n", false);
            // An error at the end of the text (an unclosed quote) is on the line after; keep it on this one.
            int lastLine = line.number + (int) line.text.chars().filter(c -> c == '\n').count();
            for (KGCLSyntaxError error : reader.getErrors().subList(errorsBefore, reader.getErrors().size())) {
                errors.add(new KGCLSyntaxError(Math.min(line.number + error.getLine() - 1, lastLine),
                                               error.getPosition(), error.getMessage()));
            }
            while (lines.size() < reader.getChangeSet().size()) {
                lines.add(line.number);
            }
        }
        // The lines that were read are previewed even when others have errors, but nothing can
        // be applied until every line is fixed (canApply).
        List<Change> changes = new ArrayList<>(reader.getChangeSet());

        // Automatic IDs (AUTOID:...) need an ID policy; until we have one, such changes are refused.
        AutoIDAllocator idAllocator = new AutoIDAllocator(null);
        if (!idAllocator.reallocate(changes)) {
            return new KgclChangeset(errors, changes, lines, new ArrayList<>(), new ArrayList<>(),
                                     new TreeSet<>(idAllocator.getUnallocatedIDs()), prefixManager);
        }

        // The translator may reject a part of a change (changing a definition is a removal plus an
        // addition), so its reasons are collected here and recorded against the change as written.
        List<String> reasons = new ArrayList<>();
        DirectOWLTranslator translator = new DirectOWLTranslator(ReferenceIndex.wrap(ontology), reasoner);
        translator.addRejectListener((change, reason) -> reasons.add(reason));
        AxiomTracker tracker = new AxiomTracker(ontology);
        IndividualChanges individualChanges = new IndividualChanges(ontology, tracker::known);
        List<Result> results = new ArrayList<>();
        List<RejectedChange> rejected = new ArrayList<>();
        for (int i = 0; i < changes.size(); i++) {
            checkCancelled();
            Change change = changes.get(i);
            int line = lines.get(i);
            int reasonsBefore = reasons.size();
            IndividualChanges.Translation own = individualChanges.translate(change);
            List<OWLOntologyChange> translated = own != null ? own.changes()
                                                             : against(ontology, change.accept(translator));
            if (own != null && own.problem() != null) {
                reasons.add(own.problem());
            }
            String reason = reasons.size() > reasonsBefore
                    ? String.join("; ", new LinkedHashSet<>(reasons.subList(reasonsBefore, reasons.size())))
                    : tracker.problem(change, translated);
            if (reason != null) {
                rejected.add(new RejectedChange(change, reason));
                results.add(new Result(change, line, new ArrayList<>(), reason, !translated.isEmpty()));
            } else {
                results.add(new Result(change, line, tracker.effective(translated), null, !translated.isEmpty()));
            }
        }
        return new KgclChangeset(errors, changes, lines, results, rejected, new TreeSet<>(), prefixManager);
    }

    /**
     * Stops a preview whose thread was interrupted (Cancel in the review view). A preview of a
     * long list runs in the background; nothing has been applied, so stopping is safe.
     */
    static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("KGCL preview cancelled");
        }
    }

    /** The same axiom changes, made against the ontology itself rather than its indexed view. */
    private static List<OWLOntologyChange> against(OWLOntology ontology, List<OWLOntologyChange> changes) {
        List<OWLOntologyChange> result = new ArrayList<>();
        for (OWLOntologyChange change : changes) {
            if (change.isAddAxiom()) {
                result.add(new AddAxiom(ontology, change.getAxiom()));
            } else if (change.isRemoveAxiom()) {
                result.add(new RemoveAxiom(ontology, change.getAxiom()));
            } else {
                // KGCL-Java makes axiom changes only.
                throw new IllegalStateException("Unexpected change from KGCL-Java: " + change);
            }
        }
        return result;
    }

    /**
     * Keeps only the OWL changes that change something, given the ontology and the changes kept so
     * far: adding an axiom that is already there, or removing one that isn't, does nothing. A
     * removal and re-addition of the same axiom within one KGCL change cancel out.
     */
    private static final class AxiomTracker {
        private final OWLOntology ontology;
        private final Set<OWLAxiom> added = new HashSet<>();
        private final Set<OWLAxiom> removed = new HashSet<>();
        // Entities used by the axioms the kept changes add.
        private final Set<OWLEntity> addedEntities = new HashSet<>();

        AxiomTracker(OWLOntology ontology) {
            this.ontology = ontology;
        }

        private boolean present(OWLAxiom axiom) {
            return added.contains(axiom) || (ontology.containsAxiom(axiom) && !removed.contains(axiom));
        }

        /** True when an entity is in the ontology or its imports, given the changes kept so far. */
        private boolean known(OWLEntity entity) {
            if (entity.isBuiltIn() || addedEntities.contains(entity)) {
                return true;
            }
            for (OWLOntology imported : ontology.getImports()) {
                if (imported.containsEntityInSignature(entity, Imports.INCLUDED)) {
                    return true;
                }
            }
            return ontology.getReferencingAxioms(entity).stream().anyMatch(ax -> !removed.contains(ax))
                   || ontology.getDeclarationAxioms(entity).stream().anyMatch(ax -> !removed.contains(ax));
        }

        /** Returns why one KGCL change's OWL changes cannot be kept, or null when they can. */
        String problem(Change kgclChange, List<OWLOntologyChange> translated) {
            // The translator does not see what earlier lines removed, so it may act on it again.
            for (OWLOntologyChange change : translated) {
                if (change.isRemoveAxiom() && removed.contains(change.getAxiom())) {
                    return "An earlier line already removed what this line changes; apply it in a separate run";
                }
            }
            // The translator checks that a new entity is not in the ontology, but not whether an
            // earlier line already created it.
            if (kgclChange instanceof NodeCreation) {
                for (OWLOntologyChange change : translated) {
                    if (change.isAddAxiom() && change.getAxiom() instanceof OWLDeclarationAxiom) {
                        OWLEntity entity = ((OWLDeclarationAxiom) change.getAxiom()).getEntity();
                        if (known(entity)) {
                            return String.format("%s %s already exists", entity.getEntityType().getPrintName(),
                                                 entity.getIRI().toQuotedString());
                        }
                    }
                }
            }
            String unknown = unknownClass(translated);
            // An edge's object and an obsolete entity's replacement are nodes of the ontology; an
            // annotation value elsewhere may be any IRI, such as a web page.
            if (unknown == null && (kgclChange instanceof EdgeCreation || kgclChange instanceof NodeObsoletion)) {
                unknown = unknownNode(translated);
            }
            return unknown;
        }

        private String unknownNode(List<OWLOntologyChange> translated) {
            for (OWLOntologyChange change : translated) {
                if (change.isAddAxiom() && change.getAxiom() instanceof OWLAnnotationAssertionAxiom) {
                    OWLAnnotationValue value = ((OWLAnnotationAssertionAxiom) change.getAxiom()).getValue();
                    if (value instanceof IRI && !knownIri((IRI) value, translated)) {
                        return String.format("%s is not in the ontology", ((IRI) value).toQuotedString());
                    }
                }
            }
            return null;
        }

        private boolean knownIri(IRI iri, List<OWLOntologyChange> translated) {
            for (OWLOntologyChange change : translated) {
                if (change.isAddAxiom() && change.getAxiom() instanceof OWLDeclarationAxiom
                    && ((OWLDeclarationAxiom) change.getAxiom()).getEntity().getIRI().equals(iri)) {
                    return true;
                }
            }
            if (addedEntities.stream().anyMatch(e -> e.getIRI().equals(iri))) {
                return true;
            }
            // Indexed lookups only (see EntityKinds).
            for (OWLEntity entity : EntityKinds.of(iri, ontology.getOWLOntologyManager().getOWLDataFactory())) {
                if (ontology.containsEntityInSignature(entity, Imports.INCLUDED) && known(entity)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Returns why the changes cannot be applied because an added axiom uses a class that is
         * neither in the ontology nor declared by the changes kept so far (or these changes), or
         * null when there is no such class.
         */
        private String unknownClass(List<OWLOntologyChange> translated) {
            Set<OWLEntity> declaredHere = new HashSet<>();
            for (OWLOntologyChange change : translated) {
                if (change.isAddAxiom() && change.getAxiom() instanceof OWLDeclarationAxiom) {
                    declaredHere.add(((OWLDeclarationAxiom) change.getAxiom()).getEntity());
                }
            }
            for (OWLOntologyChange change : translated) {
                if (change.isAddAxiom()) {
                    for (OWLClass cls : change.getAxiom().getClassesInSignature()) {
                        if (!declaredHere.contains(cls) && !known(cls)) {
                            return String.format("Class %s is not in the ontology", cls.getIRI().toQuotedString());
                        }
                    }
                }
            }
            return null;
        }

        List<OWLOntologyChange> effective(List<OWLOntologyChange> translated) {
            // The last change to an axiom decides whether the axiom ends up in the ontology.
            Map<OWLAxiom, OWLOntologyChange> last = new LinkedHashMap<>();
            List<OWLOntologyChange> kept = new ArrayList<>();
            for (OWLOntologyChange change : translated) {
                if (change.isAxiomChange()) {
                    last.put(change.getAxiom(), change);
                } else {
                    kept.add(change);
                }
            }
            for (OWLOntologyChange change : last.values()) {
                OWLAxiom axiom = change.getAxiom();
                if (change.isAddAxiom() != present(axiom)) {
                    kept.add(change);
                    if (change.isAddAxiom()) {
                        addedEntities.addAll(axiom.getSignature());
                    }
                    (change.isAddAxiom() ? added : removed).add(axiom);
                    (change.isAddAxiom() ? removed : added).remove(axiom);
                }
            }
            return kept;
        }
    }

    /** What one KGCL change does. */
    public static final class Result {
        private final Change change;
        private final int line;
        private final List<OWLOntologyChange> owlChanges;
        private final String rejection;
        private final boolean translated;

        private Result(Change change, int line, List<OWLOntologyChange> owlChanges, String rejection,
                       boolean translated) {
            this.change = change;
            this.line = line;
            this.owlChanges = Collections.unmodifiableList(owlChanges);
            this.rejection = rejection;
            this.translated = translated;
        }

        public Change getChange() {
            return change;
        }

        /** The 1-based line of the KGCL text that the change is on. */
        public int getLine() {
            return line;
        }

        /** The OWL changes that actually change the ontology. */
        public List<OWLOntologyChange> getOwlChanges() {
            return owlChanges;
        }

        public boolean isRejected() {
            return rejection != null;
        }

        /** Why the change was rejected, by the translator or by the plugin, or null. */
        public String getRejectionReason() {
            return rejection;
        }

        /** Not rejected, yet the ontology would not change. */
        public boolean hasNoEffect() {
            return rejection == null && owlChanges.isEmpty();
        }

        /**
         * True for a change without effect that the translator did turn into OWL changes: what it
         * asks for is already true. False when the translator produced nothing (for example, for
         * an entity that does not exist).
         */
        public boolean isAlreadyTrue() {
            return hasNoEffect() && translated;
        }
    }

    /** The ontology's own named prefixes (if its format has any), plus {@code AUTOID:}. */
    static PrefixManager prefixesOf(OWLOntology ontology) {
        DefaultPrefixManager prefixManager = new DefaultPrefixManager();
        OWLDocumentFormat format = ontology.getOWLOntologyManager().getOntologyFormat(ontology);
        if (format != null && format.isPrefixOWLDocumentFormat()) {
            // KGCL has no empty prefix (a CURIE needs a name before the colon), so ":" is left out;
            // otherwise changes would be written as ":Pizza", which cannot be read back.
            format.asPrefixOWLDocumentFormat().getPrefixName2PrefixMap().forEach((name, namespace) -> {
                if (!name.equals(":")) {
                    prefixManager.setPrefix(name, namespace);
                }
            });
        }
        prefixManager.setPrefix("AUTOID:", AutoIDAllocator.AUTOID_BASE_IRI);
        return prefixManager;
    }

    public List<KGCLSyntaxError> getSyntaxErrors() {
        return syntaxErrors;
    }

    /** The parsed KGCL changes, in input order. */
    public List<Change> getChanges() {
        return changes;
    }

    /** The 1-based line of the KGCL text that the change at this index of {@link #getChanges()} is on. */
    int getLine(int changeIndex) {
        return lines.get(changeIndex);
    }

    /**
     * One result per KGCL change that was read, in input order, also when other lines have syntax
     * errors. Empty when there are AUTOIDs.
     */
    public List<Result> getResults() {
        return results;
    }

    /** The OWL changes that actually change the ontology, for all changes in input order. */
    public List<OWLOntologyChange> getOwlChanges() {
        return owlChanges;
    }

    public List<RejectedChange> getRejectedChanges() {
        return rejectedChanges;
    }

    /** {@code AUTOID:} identifiers that could not be replaced by real IDs. */
    public Set<String> getUnallocatedIds() {
        return unallocatedIds;
    }

    /** True when there is something to apply and nothing stops it. Rejected changes are skipped. */
    public boolean canApply() {
        return syntaxErrors.isEmpty() && unallocatedIds.isEmpty() && !owlChanges.isEmpty();
    }

    /** The prefixes KGCL is read and written with: the ontology's own, plus {@code AUTOID:}. */
    PrefixManager getPrefixManager() {
        return prefixManager;
    }

    /** Renders one KGCL change back to text, with the ontology's prefixes. */
    public String render(Change change) {
        return change.accept(new KGCLTextTranslator(prefixManager));
    }
}
