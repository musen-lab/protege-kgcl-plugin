package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLNamedIndividual;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.reasoner.OWLReasoner;
import org.semanticweb.owlapi.reasoner.structural.StructuralReasonerFactory;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static edu.stanford.protege.kgcl.ReviewItem.Status.ALREADY_TRUE;
import static edu.stanford.protege.kgcl.ReviewItem.Status.REJECTED;
import static edu.stanford.protege.kgcl.ReviewItem.Status.WILL_APPLY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An individual's class, its links to other individuals, and its deletion, which KGCL-Java does not do itself. */
class IndividualChangesTest {

    private static final String NS = "http://example.org/geography#";
    private static final String SCHEMA = String.join("\n",
            "create class " + iri("City") + " 'city'",
            "create class " + iri("Country") + " 'country'",
            "create relation " + iri("locatedIn") + " 'located in'");
    private static final String PLACES = String.join("\n",
            "create instance " + iri("Hungary") + " 'Hungary'",
            "create edge " + iri("Hungary") + " rdf:type " + iri("Country"),
            "create instance " + iri("Budapest") + " 'Budapest'",
            "create edge " + iri("Budapest") + " rdf:type " + iri("City"),
            "create edge " + iri("Budapest") + " " + iri("locatedIn") + " " + iri("Hungary"));

    private OWLOntology ontology;
    private OWLDataFactory factory;
    private OWLReasoner reasoner;

    @BeforeEach
    void create() throws Exception {
        ontology = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/geography"));
        factory = ontology.getOWLOntologyManager().getOWLDataFactory();
        reasoner = new StructuralReasonerFactory().createReasoner(ontology);
    }

    private static String iri(String name) {
        return "<" + NS + name + ">";
    }

    private OWLNamedIndividual individual(String name) {
        return factory.getOWLNamedIndividual(IRI.create(NS + name));
    }

    private OWLAxiom type(String individual, String cls) {
        return factory.getOWLClassAssertionAxiom(factory.getOWLClass(IRI.create(NS + cls)), individual(individual));
    }

    private OWLAxiom link(String from, String to) {
        return factory.getOWLObjectPropertyAssertionAxiom(
                factory.getOWLObjectProperty(IRI.create(NS + "locatedIn")), individual(from), individual(to));
    }

    private ReviewSession open(String kgcl) {
        return ReviewSession.open(kgcl, ontology, reasoner);
    }

    private void apply(String kgcl) {
        KgclChangeset changeset = KgclChangeset.prepare(kgcl, ontology, reasoner);
        assertTrue(changeset.getSyntaxErrors().isEmpty() && changeset.getRejectedChanges().isEmpty(),
                   ChangesetDetails.details(changeset, Object::toString));
        ontology.getOWLOntologyManager().applyChanges(changeset.getOwlChanges());
    }

    private ReviewItem only(String kgcl) {
        List<ReviewItem> items = open(kgcl).getItems();
        assertEquals(1, items.size());
        return items.get(0);
    }

    private void assertRejected(String reason, String kgcl) {
        ReviewItem item = only(kgcl);
        assertEquals(REJECTED, item.getStatus(), kgcl);
        assertEquals(reason, item.getReason());
    }

    @Test
    void aWholeListCreatesPlacesWithTheirClassesAndLinks() {
        apply(SCHEMA + "\n" + PLACES);

        assertTrue(ontology.getAxioms().containsAll(
                Set.of(type("Budapest", "City"), type("Hungary", "Country"), link("Budapest", "Hungary"))));
        assertTrue(!ontology.containsClassInSignature(IRI.create(NS + "Budapest")), "an individual, not a class");
    }

    @Test
    void whatIsThereAlreadyIsAlreadyTrue() {
        apply(SCHEMA + "\n" + PLACES);

        assertEquals(ALREADY_TRUE, only("create edge " + iri("Budapest") + " rdf:type " + iri("City")).getStatus());
        assertEquals(ALREADY_TRUE,
                     only("create edge " + iri("Budapest") + " " + iri("locatedIn") + " " + iri("Hungary")).getStatus());
    }

    @Test
    void edgesAreDeleted() {
        apply(SCHEMA + "\n" + PLACES);

        apply("delete edge " + iri("Budapest") + " rdf:type " + iri("City") + "\n"
              + "delete edge " + iri("Budapest") + " " + iri("locatedIn") + " " + iri("Hungary"));

        assertTrue(!ontology.containsAxiom(type("Budapest", "City"))
                   && !ontology.containsAxiom(link("Budapest", "Hungary")));
        assertTrue(ontology.containsAxiom(type("Hungary", "Country")), "the rest stays");
    }

    @Test
    void anAnnotatedEdgeIsDeletedToo() {
        apply(SCHEMA + "\n" + PLACES);
        OWLAxiom annotated = type("Hungary", "City").getAnnotatedAxiom(
                Set.of(factory.getRDFSComment("checked")));
        ontology.getOWLOntologyManager().addAxiom(ontology, annotated);

        apply("delete edge " + iri("Hungary") + " rdf:type " + iri("City"));

        assertTrue(!ontology.containsAxiom(annotated));
    }

    @Test
    void anEdgeThatIsNotThereCannotBeDeleted() {
        apply(SCHEMA + "\n" + PLACES);

        assertRejected("No edge found between " + iri("Budapest") + " and " + iri("Country"),
                       "delete edge " + iri("Budapest") + " rdf:type " + iri("Country"));
    }

    @Test
    void deletingAnIndividualLeavesNothingOfIt() {
        apply(SCHEMA + "\n" + PLACES);
        int others = open("delete " + iri("Hungary")).getItems().get(0).getRemovedAxioms().size();
        assertEquals(4, others, "its declaration, label and class, and Budapest's link to it");

        apply("delete " + iri("Hungary"));

        assertTrue(!ontology.containsEntityInSignature(IRI.create(NS + "Hungary")));
        assertTrue(ontology.getAnnotationAssertionAxioms(IRI.create(NS + "Hungary")).isEmpty());
        assertTrue(ontology.containsAxiom(type("Budapest", "City")), "the rest stays");
    }

    @Test
    void missingEntitiesAreNamed() {
        apply(SCHEMA + "\n" + PLACES);

        assertRejected("Class " + iri("Town") + " not found in signature",
                       "create edge " + iri("Budapest") + " rdf:type " + iri("Town"));
        assertRejected("Individual " + iri("Vienna") + " not found in signature",
                       "create edge " + iri("Vienna") + " rdf:type " + iri("City"));
        assertRejected("Individual " + iri("Austria") + " not found in signature",
                       "create edge " + iri("Budapest") + " " + iri("locatedIn") + " " + iri("Austria"));
        assertRejected("Object property " + iri("near") + " not found in signature",
                       "create edge " + iri("Budapest") + " " + iri("near") + " " + iri("Hungary"));
    }

    @Test
    void mixingClassesAndIndividualsSaysWhatToWrite() {
        apply(SCHEMA + "\n" + PLACES);

        assertRejected(iri("Budapest") + " is an individual: use rdf:type to give it a class. rdfs:subClassOf is for classes",
                       "create edge " + iri("Budapest") + " rdfs:subClassOf " + iri("City"));
        assertRejected(iri("City") + " is a class: use rdfs:subClassOf. rdf:type is for individuals",
                       "create edge " + iri("City") + " rdf:type " + iri("Country"));
        assertRejected(iri("Country") + " is a class: an individual can only be linked to another individual",
                       "create edge " + iri("Budapest") + " " + iri("locatedIn") + " " + iri("Country"));
        assertRejected(iri("Hungary") + " is an individual: a class can only be linked to another class",
                       "create edge " + iri("City") + " " + iri("locatedIn") + " " + iri("Hungary"));
        assertRejected(iri("Budapest") + " is an individual: use delete edge and create edge instead",
                       "move " + iri("Budapest") + " from " + iri("City") + " to " + iri("Country"));
    }

    @Test
    void edgesBetweenClassesAreStillKgclJavas() {
        apply(SCHEMA);

        apply("create edge " + iri("City") + " rdfs:subClassOf " + iri("Country") + "\n"
              + "create edge " + iri("City") + " " + iri("locatedIn") + " " + iri("Country"));

        assertEquals(2, ontology.getSubClassAxiomsForSubClass(factory.getOWLClass(IRI.create(NS + "City"))).size());
    }

    @Test
    void theReviewDescribesThem() {
        apply(SCHEMA);
        List<ReviewItem> items = open(PLACES).getItems();
        assertTrue(items.stream().allMatch(item -> item.getStatus() == WILL_APPLY));

        List<String> summaries = items.stream()
                .map(item -> ChangeDescriber.summarize(item, ontology, IRI::getFragment)).collect(Collectors.toList());
        assertEquals(List.of("+ new instance 'Hungary'", "Hungary —is a→ Country", "+ new instance 'Budapest'",
                             "Budapest —is a→ City", "Budapest —locatedIn→ Hungary"), summaries);
        ChangeDescription description = ChangeDescriber.describe(items.get(3), ontology, IRI::getFragment);
        assertEquals("Types", description.getSections().get(0).getTitle());
        // The hierarchy shows classes, so it follows the class of an individual that is not there yet.
        assertEquals(IRI.create(NS + "City"), items.get(3).getFollow());
    }

    @Test
    void theFeedbackForAnAgentAcceptsThem() {
        String list = SCHEMA + "\n" + PLACES;
        assertEquals(List.of(), KgclFeedback.of(list, KgclChangeset.prepare(list, ontology, reasoner), ontology).problems());
    }
}
