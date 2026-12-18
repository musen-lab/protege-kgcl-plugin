package edu.stanford.protege.kgcl;

import edu.stanford.protege.kgcl.ChangeDescription.Section;
import edu.stanford.protege.kgcl.EntityFacts.Fact;
import edu.stanford.protege.kgcl.EntityFacts.Kind;
import org.incenp.obofoundry.kgcl.model.AddNodeToSubset;
import org.incenp.obofoundry.kgcl.model.Change;
import org.incenp.obofoundry.kgcl.model.ClassCreation;
import org.incenp.obofoundry.kgcl.model.ComplexChange;
import org.incenp.obofoundry.kgcl.model.EdgeChange;
import org.incenp.obofoundry.kgcl.model.EdgeCreation;
import org.incenp.obofoundry.kgcl.model.EdgeDeletion;
import org.incenp.obofoundry.kgcl.model.EdgeLogicalInterpretationChange;
import org.incenp.obofoundry.kgcl.model.EdgeObsoletion;
import org.incenp.obofoundry.kgcl.model.EdgeRewiring;
import org.incenp.obofoundry.kgcl.model.IChangeVisitor;
import org.incenp.obofoundry.kgcl.model.LogicalAxiomChange;
import org.incenp.obofoundry.kgcl.model.MappingCreation;
import org.incenp.obofoundry.kgcl.model.MappingPredicateChange;
import org.incenp.obofoundry.kgcl.model.MappingReplacement;
import org.incenp.obofoundry.kgcl.model.MetadataAssertionPredicateChange;
import org.incenp.obofoundry.kgcl.model.MetadataAssertionReplacement;
import org.incenp.obofoundry.kgcl.model.MultiNodeObsoletion;
import org.incenp.obofoundry.kgcl.model.NameBecomesSynonym;
import org.incenp.obofoundry.kgcl.model.NewMapping;
import org.incenp.obofoundry.kgcl.model.NewMetadataAssertion;
import org.incenp.obofoundry.kgcl.model.NewSynonym;
import org.incenp.obofoundry.kgcl.model.NewTextDefinition;
import org.incenp.obofoundry.kgcl.model.NodeAnnotationChange;
import org.incenp.obofoundry.kgcl.model.NodeAnnotationReplacement;
import org.incenp.obofoundry.kgcl.model.NodeChange;
import org.incenp.obofoundry.kgcl.model.NodeCreation;
import org.incenp.obofoundry.kgcl.model.NodeDeepening;
import org.incenp.obofoundry.kgcl.model.NodeDeletion;
import org.incenp.obofoundry.kgcl.model.NodeDirectMerge;
import org.incenp.obofoundry.kgcl.model.NodeMappingChange;
import org.incenp.obofoundry.kgcl.model.NodeMetadataAssertionChange;
import org.incenp.obofoundry.kgcl.model.NodeMove;
import org.incenp.obofoundry.kgcl.model.NodeObsoletion;
import org.incenp.obofoundry.kgcl.model.NodeObsoletionWithDirectReplacement;
import org.incenp.obofoundry.kgcl.model.NodeObsoletionWithNoDirectReplacement;
import org.incenp.obofoundry.kgcl.model.NodeRename;
import org.incenp.obofoundry.kgcl.model.NodeShallowing;
import org.incenp.obofoundry.kgcl.model.NodeSynonymChange;
import org.incenp.obofoundry.kgcl.model.NodeTextDefinitionChange;
import org.incenp.obofoundry.kgcl.model.NodeUnobsoletion;
import org.incenp.obofoundry.kgcl.model.ObjectPropertyCreation;
import org.incenp.obofoundry.kgcl.model.PlaceUnder;
import org.incenp.obofoundry.kgcl.model.PredicateChange;
import org.incenp.obofoundry.kgcl.model.RemoveMapping;
import org.incenp.obofoundry.kgcl.model.RemoveMetadataAssertion;
import org.incenp.obofoundry.kgcl.model.RemoveNodeFromSubset;
import org.incenp.obofoundry.kgcl.model.RemoveSynonym;
import org.incenp.obofoundry.kgcl.model.RemoveTextDefinition;
import org.incenp.obofoundry.kgcl.model.RemoveUnder;
import org.incenp.obofoundry.kgcl.model.SetLanguageForName;
import org.incenp.obofoundry.kgcl.model.SimpleChange;
import org.incenp.obofoundry.kgcl.model.SynonymPredicateChange;
import org.incenp.obofoundry.kgcl.model.SynonymReplacement;
import org.incenp.obofoundry.kgcl.model.TextDefinitionReplacement;
import org.incenp.obofoundry.kgcl.model.Transaction;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObject;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.vocab.OWLRDFVocabulary;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Describes a review item, with one method per KGCL change type: the commands of KGCL-Java's text
 * grammar get a description of their own, every other type falls back to the KGCL line and its
 * axioms. Implementing {@link IChangeVisitor} makes a new change type a compile error here.
 */
final class ChangeDescriber implements IChangeVisitor<ChangeDescription> {

    static final IRI LABEL = OWLRDFVocabulary.RDFS_LABEL.getIRI();
    static final IRI DEPRECATED = OWLRDFVocabulary.OWL_DEPRECATED.getIRI();
    static final IRI DEFINITION = IRI.create("http://purl.obolibrary.org/obo/IAO_0000115");
    static final IRI REPLACED_BY = IRI.create("http://purl.obolibrary.org/obo/IAO_0100001");
    static final String OIO = "http://www.geneontology.org/formats/oboInOwl#";
    static final IRI CONSIDER = IRI.create(OIO + "consider");
    static final IRI IN_SUBSET = IRI.create(OIO + "inSubset");
    static final Map<IRI, String> SYNONYM_SCOPES = Map.of(
            IRI.create(OIO + "hasExactSynonym"), "exact", IRI.create(OIO + "hasNarrowSynonym"), "narrow",
            IRI.create(OIO + "hasBroadSynonym"), "broad", IRI.create(OIO + "hasRelatedSynonym"), "related");

    static final Section LABEL_SECTION = new Section("Label", Kind.ANNOTATION, Set.of(LABEL));
    static final Section SYNONYM_SECTION = new Section("Synonyms", Kind.ANNOTATION, SYNONYM_SCOPES.keySet());
    static final Section DEFINITION_SECTION = new Section("Definition", Kind.ANNOTATION, Set.of(DEFINITION));
    static final Section SUBSET_SECTION = new Section("Subsets", Kind.ANNOTATION, Set.of(IN_SUBSET));
    static final Section PARENT_SECTION = new Section("Parents", Kind.PARENT, Set.of());
    static final Section TYPE_SECTION = new Section("Types", Kind.TYPE, Set.of());
    static final Section OTHER_SECTION = new Section("Other axioms", Kind.OTHER, Set.of());
    private static final Map<IRI, String> TITLES = Map.of(DEPRECATED, "Deprecated", REPLACED_BY, "Replaced by",
                                                          CONSIDER, "Consider");

    private final ReviewItem item;
    private final OWLOntology ontology;
    private final Function<IRI, String> names;
    private final IRI subject;
    private final EntityFacts before;
    private final EntityFacts after;
    private final List<Fact> added;
    private final List<Fact> removed;
    private final List<String> warnings = new ArrayList<>();
    // False for a list row: only the summary is needed, so warnings that scan the ontology are skipped.
    private final boolean full;

    private ChangeDescriber(ReviewItem item, OWLOntology ontology, Function<IRI, String> names, boolean full) {
        this.item = item;
        this.full = full;
        this.ontology = ontology;
        this.names = names;
        this.subject = item.getSubject();
        if (item.getStatus() == ReviewItem.Status.APPLIED) {
            // The ontology is now the "after"; taking the line's axioms back gives the "before".
            this.before = EntityFacts.after(subject, ontology, item.getRemovedAxioms(), item.getAddedAxioms());
            this.after = EntityFacts.before(subject, ontology);
        } else {
            this.before = EntityFacts.before(subject, ontology);
            this.after = EntityFacts.after(subject, ontology, item.getAddedAxioms(), item.getRemovedAxioms());
        }
        this.added = after.notIn(before);
        this.removed = before.notIn(after);
        List<Integer> lines = item.getUsesCreatedOn();
        if (!lines.isEmpty()) {
            // If that line is rejected (T7.1), this one breaks.
            warnings.add("Uses an entity created on line" + (lines.size() == 1 ? " " : "s ")
                         + lines.stream().map(String::valueOf).collect(Collectors.joining(", ")) + ".");
        }
    }

    /**
     * Describes an item of a review of this ontology.
     *
     * @param names How to name an entity; in Protégé, the user's chosen rendering.
     */
    static ChangeDescription describe(ReviewItem item, OWLOntology ontology, Function<IRI, String> names) {
        if (!changesSomething(item)) {
            // The line, the reason (ReviewItem.getReason), and nothing after.
            return new ChangeDescription(item, item.getText(), null, null, List.of(), List.of(), true);
        }
        if (item.getSubject() == null) {
            return new ChangeDescription(item, item.getText(), null, null, List.of(), List.of(), false);
        }
        return item.getChange().accept(new ChangeDescriber(item, ontology, names, true));
    }

    private static boolean changesSomething(ReviewItem item) {
        return item.getStatus() == ReviewItem.Status.WILL_APPLY || item.getStatus() == ReviewItem.Status.APPLIED;
    }

    /** The one-line summary of {@link #describe}, without the work only the detail needs. */
    static String summarize(ReviewItem item, OWLOntology ontology, Function<IRI, String> names) {
        if (!changesSomething(item) || item.getSubject() == null) {
            return item.getText();
        }
        return item.getChange().accept(new ChangeDescriber(item, ontology, names, false)).getSummary();
    }

    private ChangeDescription described(String summary, Section... first) {
        Set<Section> sections = new LinkedHashSet<>(List.of(first));
        sections.addAll(changedSections());
        return new ChangeDescription(item, summary, before, after, new ArrayList<>(sections), warnings, true);
    }

    private ChangeDescription fallback() {
        return new ChangeDescription(item, item.getText(), before, after, new ArrayList<>(changedSections()),
                                     warnings, false);
    }

    /** A section for every kind of fact the line adds or removes. */
    private Set<Section> changedSections() {
        Set<Section> sections = new LinkedHashSet<>();
        for (Fact fact : before.getFacts()) {
            if (removed.contains(fact)) {
                sections.add(sectionOf(fact));
            }
        }
        for (Fact fact : after.getFacts()) {
            if (added.contains(fact)) {
                sections.add(sectionOf(fact));
            }
        }
        return sections;
    }

    private Section sectionOf(Fact fact) {
        if (fact == null) {
            return OTHER_SECTION;
        }
        switch (fact.getKind()) {
            case ANNOTATION:
                if (SYNONYM_SCOPES.containsKey(fact.getProperty())) {
                    return SYNONYM_SECTION;
                }
                for (Section known : List.of(LABEL_SECTION, DEFINITION_SECTION, SUBSET_SECTION)) {
                    if (known.getProperties().contains(fact.getProperty())) {
                        return known;
                    }
                }
                return new Section(TITLES.getOrDefault(fact.getProperty(), name(fact.getProperty())), Kind.ANNOTATION,
                                   Set.of(fact.getProperty()));
            case PARENT:
                return PARENT_SECTION;
            case TYPE:
                return TYPE_SECTION;
            case RELATION:
                return new Section(name(fact.getProperty()), Kind.RELATION, Set.of(fact.getProperty()));
            default:
                return OTHER_SECTION;
        }
    }

    private static Fact first(List<Fact> facts) {
        return facts.isEmpty() ? null : facts.get(0);
    }

    private static Fact first(List<Fact> facts, Section section) {
        for (Fact fact : facts) {
            if (section.getKind() == fact.getKind()
                && (section.getProperties().isEmpty() || section.getProperties().contains(fact.getProperty()))) {
                return fact;
            }
        }
        return null;
    }

    private String name(IRI iri) {
        return names.apply(iri);
    }

    /** A fact's value as the user reads it: a quoted text, or an entity's name. */
    String value(Fact fact) {
        if (fact == null) {
            return "?";
        }
        OWLObject value = fact.getValue();
        if (value instanceof OWLLiteral) {
            OWLLiteral literal = (OWLLiteral) value;
            return "'" + literal.getLiteral() + "'" + (literal.hasLang() ? "@" + literal.getLang() : "");
        }
        if (value instanceof IRI) {
            return name((IRI) value);
        }
        if (value instanceof OWLEntity) {
            return name(((OWLEntity) value).getIRI());
        }
        return value.toString();
    }

    private String predicate(Fact fact) {
        return fact == null ? "?" : fact.getKind() == Kind.PARENT || fact.getKind() == Kind.TYPE ? "is a" : name(fact.getProperty());
    }

    private String rename() {
        return value(first(removed, LABEL_SECTION)) + " \u2192 " + value(first(added, LABEL_SECTION));
    }

    private String synonym(String sign) {
        Fact fact = first(sign.startsWith("+") ? added : removed, SYNONYM_SECTION);
        String scope = fact == null ? "" : " (" + SYNONYM_SCOPES.get(fact.getProperty()) + ")";
        return sign + "synonym " + value(fact) + scope;
    }

    private String replacement(String what, Section section) {
        return what + value(first(removed, section)) + " \u2192 " + value(first(added, section));
    }

    private ChangeDescription obsoletion() {
        Fact replacedBy = first(added, new Section("", Kind.ANNOTATION, Set.of(REPLACED_BY)));
        return described("obsolete " + name(subject) + (replacedBy == null ? "" : " \u2192 " + value(replacedBy)),
                         LABEL_SECTION);
    }

    private ChangeDescription deletion() {
        int subclasses = 0;
        int pointers = 0;
        OWLClass asClass = ontology.getOWLOntologyManager().getOWLDataFactory().getOWLClass(subject);
        for (OWLOntology o : full ? ontology.getImportsClosure() : Set.<OWLOntology>of()) {
            subclasses += o.getSubClassAxiomsForSuperClass(asClass).size();
        }
        // OWL API 5 counts an annotation whose value is the entity as referencing it, so the delete
        // removes "X seeAlso <deleted>" too. Counted from the delete's own axioms: no ontology scan.
        for (OWLAxiom axiom : full ? item.getRemovedAxioms() : List.<OWLAxiom>of()) {
            if (axiom instanceof OWLAnnotationAssertionAxiom
                && subject.equals(((OWLAnnotationAssertionAxiom) axiom).getValue())
                && !subject.equals(((OWLAnnotationAssertionAxiom) axiom).getSubject())) {
                pointers++;
            }
        }
        if (subclasses > 0) {
            warnings.add(count(subclasses, "subclass") + " would lose this parent.");
        }
        if (pointers > 0) {
            warnings.add(count(pointers, "annotation") + " elsewhere that " + (pointers == 1 ? "points" : "point")
                         + " to " + name(subject) + " would be removed too.");
        }
        return described("delete " + name(subject) + " (" + count(item.getRemovedAxioms().size(), "axiom") + ")");
    }

    private ChangeDescription creation() {
        String type = "entity";
        for (OWLAxiom axiom : item.getAddedAxioms()) {
            if (axiom instanceof OWLDeclarationAxiom
                && ((OWLDeclarationAxiom) axiom).getEntity().getIRI().equals(subject)) {
                OWLEntity entity = ((OWLDeclarationAxiom) axiom).getEntity();
                type = entity.isOWLClass() ? "class" : entity.isOWLObjectProperty() ? "relation"
                        : entity.isOWLNamedIndividual() ? "instance"
                        : entity.isOWLAnnotationProperty() ? "annotation property" : "entity";
            }
        }
        Fact label = first(added, LABEL_SECTION);
        return described("+ new " + type + (label == null ? " " + name(subject) : " " + value(label)), LABEL_SECTION);
    }

    private String edge(Fact fact) {
        return name(subject) + " \u2014" + predicate(fact) + "\u2192 " + value(fact);
    }

    private String predicateChange() {
        Fact old = first(removed);
        Fact now = first(added);
        return predicate(old) + " \u2192 " + predicate(now) + " between " + name(subject) + " and " + value(now);
    }

    private String annotationChange() {
        Fact old = first(removed);
        Fact now = first(added);
        return predicate(now) + ": " + value(old) + " \u2192 " + value(now);
    }

    private String move() {
        return name(subject) + ": " + value(first(removed, PARENT_SECTION)) + " \u2192 "
               + value(first(added, PARENT_SECTION));
    }

    private String subset(List<Fact> facts, String prefix) {
        return prefix + value(first(facts, SUBSET_SECTION));
    }

    private static String count(int n, String noun) {
        return n + " " + noun + (n == 1 ? "" : noun.endsWith("s") ? "es" : "s");
    }

    // The commands of the text grammar.

    @Override
    public ChangeDescription visit(AddNodeToSubset v) {
        return described(subset(added, "+ subset "), SUBSET_SECTION);
    }

    @Override
    public ChangeDescription visit(ClassCreation v) {
        return creation();
    }

    @Override
    public ChangeDescription visit(EdgeCreation v) {
        return described(edge(first(added)), sectionOf(first(added)));
    }

    @Override
    public ChangeDescription visit(EdgeDeletion v) {
        return described(edge(first(removed)) + " removed", sectionOf(first(removed)));
    }

    @Override
    public ChangeDescription visit(NewSynonym v) {
        return described(synonym("+ "), SYNONYM_SECTION);
    }

    @Override
    public ChangeDescription visit(NewTextDefinition v) {
        if (!DEFINITION_SECTION.select(before).isEmpty()) {
            warnings.add(name(subject) + " already has a definition; KGCL adds a second one.");
        }
        return described("+ definition", DEFINITION_SECTION);
    }

    @Override
    public ChangeDescription visit(NodeAnnotationChange v) {
        return described(annotationChange());
    }

    @Override
    public ChangeDescription visit(NodeCreation v) {
        return creation();
    }

    @Override
    public ChangeDescription visit(NodeDeepening v) {
        return described(move(), PARENT_SECTION);
    }

    @Override
    public ChangeDescription visit(NodeDeletion v) {
        return deletion();
    }

    @Override
    public ChangeDescription visit(NodeMove v) {
        return described(move(), PARENT_SECTION);
    }

    @Override
    public ChangeDescription visit(NodeObsoletion v) {
        return obsoletion();
    }

    @Override
    public ChangeDescription visit(NodeObsoletionWithDirectReplacement v) {
        return obsoletion();
    }

    @Override
    public ChangeDescription visit(NodeObsoletionWithNoDirectReplacement v) {
        return obsoletion();
    }

    @Override
    public ChangeDescription visit(NodeRename v) {
        return described(rename(), LABEL_SECTION);
    }

    @Override
    public ChangeDescription visit(NodeShallowing v) {
        return described(move(), PARENT_SECTION);
    }

    @Override
    public ChangeDescription visit(NodeUnobsoletion v) {
        return described("unobsolete " + name(subject), LABEL_SECTION);
    }

    @Override
    public ChangeDescription visit(ObjectPropertyCreation v) {
        return creation();
    }

    @Override
    public ChangeDescription visit(PredicateChange v) {
        return described(predicateChange());
    }

    @Override
    public ChangeDescription visit(RemoveNodeFromSubset v) {
        return described(subset(removed, "\u2212 subset "), SUBSET_SECTION);
    }

    @Override
    public ChangeDescription visit(RemoveSynonym v) {
        return described(synonym("\u2212 "), SYNONYM_SECTION);
    }

    @Override
    public ChangeDescription visit(RemoveTextDefinition v) {
        return described("\u2212 definition", DEFINITION_SECTION);
    }

    @Override
    public ChangeDescription visit(SynonymReplacement v) {
        return described(replacement("synonym ", SYNONYM_SECTION), SYNONYM_SECTION);
    }

    @Override
    public ChangeDescription visit(TextDefinitionReplacement v) {
        return described("definition changed", DEFINITION_SECTION);
    }

    // Types the text grammar cannot express (or abstract ones): the KGCL line and its axioms.

    @Override
    public ChangeDescription visit(Change v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(ComplexChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(EdgeChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(EdgeLogicalInterpretationChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(EdgeObsoletion v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(EdgeRewiring v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(LogicalAxiomChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(MappingCreation v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(MappingPredicateChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(MappingReplacement v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(MetadataAssertionPredicateChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(MetadataAssertionReplacement v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(MultiNodeObsoletion v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NameBecomesSynonym v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NewMapping v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NewMetadataAssertion v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NodeAnnotationReplacement v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NodeChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NodeDirectMerge v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NodeMappingChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NodeMetadataAssertionChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NodeSynonymChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(NodeTextDefinitionChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(PlaceUnder v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(RemoveMapping v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(RemoveMetadataAssertion v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(RemoveUnder v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(SetLanguageForName v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(SimpleChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(SynonymPredicateChange v) {
        return fallback();
    }

    @Override
    public ChangeDescription visit(Transaction v) {
        return fallback();
    }
}
