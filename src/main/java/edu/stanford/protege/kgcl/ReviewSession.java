package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.KGCLSyntaxError;
import org.incenp.obofoundry.kgcl.KGCLTextTranslator;
import org.incenp.obofoundry.kgcl.RejectedChange;
import org.incenp.obofoundry.kgcl.model.Change;
import org.incenp.obofoundry.kgcl.model.EdgeChange;
import org.incenp.obofoundry.kgcl.model.NodeChange;
import org.incenp.obofoundry.kgcl.model.NodeCreation;
import org.incenp.obofoundry.kgcl.model.Node;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClassAssertionAxiom;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;
import org.semanticweb.owlapi.model.parameters.Imports;
import org.semanticweb.owlapi.reasoner.OWLReasoner;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * A change list opened for review: one {@link ReviewItem} per line, in the order of the text.
 * Opening it previews every line without applying anything. The review view, and later
 * accept/reject (T7.1) and the chat panel, only read it. It watches the ontology until
 * {@link #close()}, to say when the preview is out of date.
 *
 * Other code can attach its own data to an item ({@link #putData}), for example T7.1's flag and
 * note. The items themselves change only when the list is applied ({@link #markApplied}).
 */
public final class ReviewSession {

    /** A name for one kind of data attached to items, with the type of its values. */
    public static final class DataKey<T> {
        private final String name;

        public DataKey(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private final String kgcl;
    private final OWLOntology ontology;
    private final KgclChangeset changeset;
    private final List<ReviewItem> items;
    private Map<ReviewItem.Status, Integer> counts;
    private final Set<OWLOntology> watched;
    private final OWLOntologyChangeListener changeListener = this::ontologiesChanged;
    private final List<Runnable> outOfDateListeners = new CopyOnWriteArrayList<>();
    private final Map<ReviewItem, Map<DataKey<?>, Object>> data = new HashMap<>();
    private final List<Consumer<ReviewItem>> dataListeners = new CopyOnWriteArrayList<>();
    private volatile boolean outOfDate;
    private boolean applied;
    private boolean closed;

    private ReviewSession(String kgcl, OWLOntology ontology, KgclChangeset changeset, List<ReviewItem> items) {
        this.kgcl = kgcl;
        this.ontology = ontology;
        this.changeset = changeset;
        this.items = Collections.unmodifiableList(items);
        this.counts = count(items);
        // The preview also read the imported ontologies.
        this.watched = new HashSet<>(ontology.getImportsClosure());
        ontology.getOWLOntologyManager().addOntologyChangeListener(changeListener);
    }

    private static Map<ReviewItem.Status, Integer> count(List<ReviewItem> items) {
        Map<ReviewItem.Status, Integer> counts = new EnumMap<>(ReviewItem.Status.class);
        for (ReviewItem.Status status : ReviewItem.Status.values()) {
            counts.put(status, 0);
        }
        items.forEach(item -> counts.merge(item.getStatus(), 1, Integer::sum));
        return Collections.unmodifiableMap(counts);
    }

    /**
     * Previews a KGCL text against an ontology. The ontology is only read. May run on a
     * background thread; interrupting it stops the preview.
     *
     * @param reasoner A reasoner over the ontology; only deepen and shallow need it.
     * @throws java.util.concurrent.CancellationException If the thread is interrupted.
     */
    public static ReviewSession open(String kgcl, OWLOntology ontology, OWLReasoner reasoner) {
        // The preview may run in the background while the user edits: an edit made meanwhile
        // makes the new session out of date at once.
        Set<OWLOntology> watched = new HashSet<>(ontology.getImportsClosure());
        AtomicBoolean changed = new AtomicBoolean();
        OWLOntologyChangeListener meanwhile = changes -> {
            if (changes.stream().anyMatch(change -> watched.contains(change.getOntology()))) {
                changed.set(true);
            }
        };
        ontology.getOWLOntologyManager().addOntologyChangeListener(meanwhile);
        try {
            ReviewSession session = build(kgcl, ontology, reasoner);
            if (changed.get()) {
                session.outOfDate = true;
            }
            return session;
        } finally {
            ontology.getOWLOntologyManager().removeOntologyChangeListener(meanwhile);
        }
    }

    private static ReviewSession build(String kgcl, OWLOntology ontology, OWLReasoner reasoner) {
        KgclChangeset cs = KgclChangeset.prepare(kgcl, ontology, reasoner);
        Map<Integer, String> textOf = new LinkedHashMap<>();
        for (KgclLines.Line line : KgclLines.split(kgcl.startsWith("\uFEFF") ? kgcl.substring(1) : kgcl)) {
            textOf.put(line.number, line.text.trim());
        }

        // Every line with an error or a change, in the order of the text.
        TreeMap<Integer, List<Draft>> byLine = new TreeMap<>();
        Map<Integer, Set<String>> errorsByLine = new TreeMap<>();
        for (KGCLSyntaxError error : cs.getSyntaxErrors()) {
            errorsByLine.computeIfAbsent(error.getLine(), k -> new LinkedHashSet<>()).add(error.getMessage());
        }
        errorsByLine.forEach((line, messages) -> byLine.computeIfAbsent(line, k -> new ArrayList<>()).add(
                new Draft(null, ReviewItem.Status.SYNTAX_ERROR, String.join("; ", messages),
                          List.of(), List.of())));
        if (cs.getResults().isEmpty() && !cs.getChanges().isEmpty()) {
            // Automatic IDs: KgclChangeset previews nothing, and does not say which change has one.
            for (int i = 0; i < cs.getChanges().size(); i++) {
                Change change = cs.getChanges().get(i);
                boolean usesAutoId = cs.render(change).contains("AUTOID:");
                String reason = usesAutoId ? "Automatic IDs (AUTOID:) are not supported yet"
                        : "Not checked: another line uses an automatic ID (AUTOID:)";
                byLine.computeIfAbsent(cs.getLine(i), k -> new ArrayList<>()).add(
                        new Draft(change, ReviewItem.Status.REJECTED, reason, List.of(), List.of()));
            }
        }
        for (KgclChangeset.Result result : cs.getResults()) {
            List<OWLAxiom> added = new ArrayList<>();
            List<OWLAxiom> removed = new ArrayList<>();
            for (OWLOntologyChange change : result.getOwlChanges()) {
                (change.isAddAxiom() ? added : removed).add(change.getAxiom());
            }
            byLine.computeIfAbsent(result.getLine(), k -> new ArrayList<>()).add(
                    new Draft(result.getChange(), statusOf(result, ontology), result.getRejectionReason(), added, removed));
        }

        List<ReviewItem> items = new ArrayList<>();
        byLine.forEach((line, drafts) -> {
            for (Draft d : drafts) {
                IRI subject = subjectOf(d.change);
                items.add(new ReviewItem(items.size() + 1, line, textOf.getOrDefault(line, ""), d.change, d.status,
                                         d.reason, d.added, d.removed, subject,
                                         entitiesOf(subject, d.added, d.removed)));
            }
        });
        return new ReviewSession(kgcl, ontology, cs, linked(items, ontology));
    }

    /** Adds to each item the entity to follow and the earlier lines it depends on. */
    private static List<ReviewItem> linked(List<ReviewItem> items, OWLOntology ontology) {
        // The line that creates each new entity: it declares something not yet in the ontology.
        Map<IRI, Integer> createdOn = new HashMap<>();
        for (ReviewItem item : items) {
            for (OWLAxiom axiom : item.getAddedAxioms()) {
                if (axiom instanceof OWLDeclarationAxiom) {
                    IRI iri = ((OWLDeclarationAxiom) axiom).getEntity().getIRI();
                    if (!inOntology(iri, ontology)) {
                        createdOn.putIfAbsent(iri, item.getLine());
                    }
                }
            }
        }
        // The parents the list gives each class, and the types it gives each individual, collected once: looking them up per item is quadratic.
        Map<IRI, List<IRI>> parents = new HashMap<>();
        for (ReviewItem item : items) {
            for (OWLAxiom axiom : item.getAddedAxioms()) {
                if (axiom instanceof OWLSubClassOfAxiom) {
                    OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                    if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isAnonymous()) {
                        parents.computeIfAbsent(sub.getSubClass().asOWLClass().getIRI(), k -> new ArrayList<>())
                               .add(sub.getSuperClass().asOWLClass().getIRI());
                    }
                } else if (axiom instanceof OWLClassAssertionAxiom) {
                    OWLClassAssertionAxiom type = (OWLClassAssertionAxiom) axiom;
                    if (type.getIndividual().isNamed() && !type.getClassExpression().isAnonymous()) {
                        parents.computeIfAbsent(type.getIndividual().asOWLNamedIndividual().getIRI(), k -> new ArrayList<>())
                               .add(type.getClassExpression().asOWLClass().getIRI());
                    }
                }
            }
        }
        List<ReviewItem> linked = new ArrayList<>();
        for (ReviewItem item : items) {
            Set<IRI> used = new HashSet<>();
            if (item.getSubject() != null) {
                used.add(item.getSubject());
            }
            item.getEntities().forEach(entity -> used.add(entity.getIRI()));
            Set<Integer> lines = new TreeSet<>();
            for (IRI iri : used) {
                Integer line = createdOn.get(iri);
                if (line != null && line < item.getLine()) {
                    lines.add(line);
                }
            }
            linked.add(item.withLinks(followOf(item.getSubject(), parents, ontology, new HashSet<>()),
                                      new ArrayList<>(lines)));
        }
        return linked;
    }

    /** The entity itself if it is in the ontology, otherwise the nearest parent the list gives it that is. */
    private static IRI followOf(IRI entity, Map<IRI, List<IRI>> parents, OWLOntology ontology, Set<IRI> seen) {
        if (entity == null || !seen.add(entity)) {
            return null;
        }
        if (inOntology(entity, ontology)) {
            return entity;
        }
        for (IRI parent : parents.getOrDefault(entity, List.of())) {
            IRI found = followOf(parent, parents, ontology, seen);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean inOntology(IRI iri, OWLOntology ontology) {
        return ontology.containsEntityInSignature(iri, Imports.INCLUDED);
    }

    /** An item before it has its position. */
    private static final class Draft {
        final Change change;
        final ReviewItem.Status status;
        final String reason;
        final List<OWLAxiom> added;
        final List<OWLAxiom> removed;

        Draft(Change change, ReviewItem.Status status, String reason, List<OWLAxiom> added,
              List<OWLAxiom> removed) {
            this.change = change;
            this.status = status;
            this.reason = reason;
            this.added = added;
            this.removed = removed;
        }
    }

    private static ReviewItem.Status statusOf(KgclChangeset.Result result, OWLOntology ontology) {
        if (result.isRejected()) {
            return createsExisting(result, ontology) ? ReviewItem.Status.ALREADY_EXISTS : ReviewItem.Status.REJECTED;
        }
        if (result.isAlreadyTrue()) {
            return ReviewItem.Status.ALREADY_TRUE;
        }
        return result.hasNoEffect() ? ReviewItem.Status.NOTHING_TO_DO : ReviewItem.Status.WILL_APPLY;
    }

    /**
     * Whether a line is rejected only because it creates what the ontology already has, as after
     * applying the same list. Not when an earlier line of the list creates it: that is a mistake
     * in the list. KGCL-Java gives its reasons as text only, hence the comparison.
     */
    private static boolean createsExisting(KgclChangeset.Result result, OWLOntology ontology) {
        return result.getChange() instanceof NodeCreation && result.getRejectionReason().endsWith("already exists")
               && inOntology(subjectOf(result.getChange()), ontology);
    }

    private static IRI subjectOf(Change change) {
        Node node = null;
        if (change instanceof NodeChange) {
            node = ((NodeChange) change).getAboutNode();
        } else if (change instanceof EdgeChange && ((EdgeChange) change).getAboutEdge() != null) {
            node = ((EdgeChange) change).getAboutEdge().getSubject();
        }
        return node == null || node.getId() == null ? null : IRI.create(node.getId());
    }

    private static Set<OWLEntity> entitiesOf(IRI subject, List<OWLAxiom> added, List<OWLAxiom> removed) {
        Set<OWLEntity> used = new LinkedHashSet<>();
        for (List<OWLAxiom> axioms : List.of(added, removed)) {
            for (OWLAxiom axiom : axioms) {
                for (OWLEntity entity : axiom.getSignature()) {
                    // Annotation properties (label, synonym, ...) say how, not what about.
                    if (!entity.isBuiltIn() && !entity.isOWLAnnotationProperty() && !entity.isOWLDatatype()) {
                        used.add(entity);
                    }
                }
            }
        }
        Set<OWLEntity> entities = new LinkedHashSet<>();
        used.stream().filter(e -> e.getIRI().equals(subject)).forEach(entities::add);
        entities.addAll(used);
        return entities;
    }

    private void ontologiesChanged(List<? extends OWLOntologyChange> changes) {
        if (outOfDate || changes.stream().noneMatch(change -> watched.contains(change.getOntology()))) {
            return;
        }
        outOfDate = true;
        outOfDateListeners.forEach(Runnable::run);
    }

    /**
     * Says that this list has just been applied to the ontology: its "will apply" lines become
     * "applied". The session is then up to date again, and goes out of date with the next change,
     * an undo included. On the Swing thread, like the view.
     */
    public void markApplied() {
        items.forEach(item -> item.listApplied(
                item.getSubject() != null && inOntology(item.getSubject(), ontology) ? item.getSubject() : item.getFollow()));
        counts = count(items);
        applied = true;
        outOfDate = false;
    }

    /** True once the list has been applied ({@link #markApplied}); it cannot be applied again. */
    public boolean isApplied() {
        return applied;
    }

    /**
     * True once the ontology (or one it imports) has changed since the session was opened, or
     * since {@link #markApplied}. The items may then be wrong; {@link #recheck} makes a new
     * session. Nothing is re-checked automatically.
     */
    public boolean isOutOfDate() {
        return outOfDate;
    }

    /**
     * Runs each time the session becomes out of date (once, and once more after {@link #markApplied}), on the thread that changed the ontology
     * (in Protégé, the Swing event thread).
     */
    public void addOutOfDateListener(Runnable listener) {
        outOfDateListeners.add(listener);
    }

    public void removeOutOfDateListener(Runnable listener) {
        outOfDateListeners.remove(listener);
    }

    /**
     * kgcl-java changes as KGCL text, one change per line, with the ontology's prefixes, so a
     * list built in code (by the chat panel, say) is reviewed like one read from a file.
     */
    public static String textOf(List<Change> changes, OWLOntology ontology) {
        KGCLTextTranslator writer = new KGCLTextTranslator(KgclChangeset.prefixesOf(ontology));
        StringBuilder text = new StringBuilder();
        for (Change change : changes) {
            text.append(change.accept(writer)).append('\n');
        }
        return text.toString();
    }

    /** Previews the same text again against the ontology as it is now, and closes this session. */
    public ReviewSession recheck(OWLReasoner reasoner) {
        close();
        return open(kgcl, ontology, reasoner);
    }

    /** Stops watching the ontology. Call it when the session is no longer shown. */
    public void close() {
        if (!closed) {
            closed = true;
            ontology.getOWLOntologyManager().removeOntologyChangeListener(changeListener);
            outOfDateListeners.clear();
        }
    }

    /** The KGCL text the session was opened with. */
    public String getText() {
        return kgcl;
    }

    public OWLOntology getOntology() {
        return ontology;
    }

    /** The preview the items are made from; it is what Apply applies. */
    public KgclChangeset getChangeset() {
        return changeset;
    }

    /** Every line with a change or a syntax error, in the order of the text. */
    public List<ReviewItem> getItems() {
        return items;
    }

    /**
     * The lines that were rejected, with the reasons, to save and fix later. Without those that only
     * create what the ontology has ("already exists"): there is nothing to fix in them.
     */
    List<RejectedChange> getRejected() {
        List<RejectedChange> rejected = new ArrayList<>();
        for (ReviewItem item : items) {
            if (item.getStatus() == ReviewItem.Status.REJECTED) {
                rejected.add(new RejectedChange(item.getChange(), item.getReason()));
            }
        }
        return rejected;
    }

    /** How many items have a status. */
    public int getCount(ReviewItem.Status status) {
        return counts.get(status);
    }

    /**
     * Attaches a value to an item of this session under a key, or removes it with null, then
     * tells the data listeners. On the Swing thread, like the view. Data does not carry over to
     * the session {@link #recheck} makes.
     *
     * @throws IllegalArgumentException If the item is not one of this session's.
     */
    public <T> void putData(ReviewItem item, DataKey<T> key, T value) {
        check(item);
        if (value == null) {
            Map<DataKey<?>, Object> values = data.get(item);
            if (values != null) {
                values.remove(key);
            }
        } else {
            data.computeIfAbsent(item, i -> new HashMap<>()).put(key, value);
        }
        dataListeners.forEach(listener -> listener.accept(item));
    }

    /** The value attached to an item under a key, or null. */
    @SuppressWarnings("unchecked")
    public <T> T getData(ReviewItem item, DataKey<T> key) {
        check(item);
        Map<DataKey<?>, Object> values = data.get(item);
        return values == null ? null : (T) values.get(key);
    }

    /** Runs with the item whenever its data changes. */
    public void addDataListener(Consumer<ReviewItem> listener) {
        dataListeners.add(listener);
    }

    public void removeDataListener(Consumer<ReviewItem> listener) {
        dataListeners.remove(listener);
    }

    private void check(ReviewItem item) {
        int index = item.getPosition() - 1;
        if (index < 0 || index >= items.size() || items.get(index) != item) {
            throw new IllegalArgumentException("Line " + item.getLine() + " is not an item of this session");
        }
    }
}
