package edu.stanford.protege.kgcl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.reasoner.structural.StructuralReasonerFactory;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KgclFeedback with kgcl-java 1.1.0, over pizza.owl. The first four texts are exactly what a model
 * sent in a recorded run; the rest cover the other kinds.
 */
class KgclFeedbackTest {

    private static final String P = "http://example.invalid/ontologies/pizza/2005/10/18/pizza.owl#";
    private static final String MARGHERITA_VEG = "create edge <" + P + "Margherita> rdfs:subClassOf <" + P + "VegetarianPizza>";
    private static final String CALZONE_NAMED = "create edge <" + P + "Calzone> rdfs:subClassOf <" + P + "NamedPizza>";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static OWLOntology pizza;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in = KgclFeedbackTest.class.getResourceAsStream("/pizza.owl")) {
            pizza = OWLManager.createOWLOntologyManager().loadOntologyFromOntologyDocument(in);
        }
    }

    private static KgclFeedback feedback(String kgcl) {
        KgclChangeset changeset = KgclChangeset.prepare(kgcl, pizza, new StructuralReasonerFactory().createReasoner(pizza));
        return KgclFeedback.of(kgcl, changeset, pizza);
    }

    private static JsonNode json(String kgcl) throws Exception {
        return JSON.readTree(feedback(kgcl).toJson());
    }

    // ---- run4, call 1 (sent five times): create node on line 2, its edge on line 3 ----

    @Test
    void createNodeIsASyntaxErrorWithAHintToWriteCreateClass() throws Exception {
        JsonNode j = json(MARGHERITA_VEG + "\ncreate node <" + P + "Calzone> 'Calzone'\n" + CALZONE_NAMED);
        assertEquals("problems", j.get("status").asText());
        assertFalse(j.get("opened").asBoolean());
        JsonNode p = j.get("problems").get(0);
        assertEquals(2, p.get("line").asInt());
        assertEquals("syntax", p.get("kind").asText());
        assertEquals("create node <" + P + "Calzone> 'Calzone'", p.get("text").asText());
        assertEquals(KgclFeedback.HINT_CREATE_NODE, p.get("hint").asText());
    }

    @Test
    void theParsersOwnMessagesAreKeptVerbatimAndTogetherPerLine() throws Exception {
        JsonNode parser = json(MARGHERITA_VEG + "\ncreate node <" + P + "Calzone> 'Calzone'\n" + CALZONE_NAMED)
                .get("problems").get(0).get("parser");
        assertEquals(2, parser.size());
        assertEquals("token recognition error at: 'node '", parser.get(0).asText());
        assertTrue(parser.get(1).asText().startsWith("no viable alternative"));
    }

    @Test
    void aLineThatFailsOnlyBecauseAnEarlierCreationFailedSaysSo() throws Exception {
        JsonNode p = json(MARGHERITA_VEG + "\ncreate node <" + P + "Calzone> 'Calzone'\n" + CALZONE_NAMED)
                .get("problems").get(1);
        assertEquals(3, p.get("line").asInt());
        assertEquals("depends_on_failed_line", p.get("kind").asText());
        assertEquals(2, p.get("depends_on").asInt());
        assertEquals(String.format(KgclFeedback.HINT_DEPENDS, 2, 2), p.get("hint").asText());
        assertTrue(p.get("parser").get(0).asText().contains("not found in signature"));
    }

    @Test
    void aValidLineIsNotListed() throws Exception {
        JsonNode problems = json(MARGHERITA_VEG + "\ncreate node <" + P + "Calzone> 'Calzone'\n" + CALZONE_NAMED)
                .get("problems");
        assertEquals(2, problems.size());
        problems.forEach(p -> assertTrue(p.get("line").asInt() != 1));
    }

    // ---- run4, calls 6–7: reordered, create node first ----

    @Test
    void reorderedTheSameProblemsMoveWithTheirLines() throws Exception {
        JsonNode problems = json("create node <" + P + "Calzone> 'Calzone'\n" + CALZONE_NAMED + "\n" + MARGHERITA_VEG)
                .get("problems");
        assertEquals(2, problems.size());
        assertEquals("syntax", problems.get(0).get("kind").asText());
        assertEquals(1, problems.get(0).get("line").asInt());
        assertEquals("depends_on_failed_line", problems.get(1).get("kind").asText());
        assertEquals(1, problems.get(1).get("depends_on").asInt());
    }

    // ---- run4, call 8: create class ----

    @Test
    void createClassOpensForReviewWithTheCounts() throws Exception {
        KgclFeedback f = feedback("create class <" + P + "Calzone> 'Calzone'\n" + CALZONE_NAMED + "\n" + MARGHERITA_VEG);
        assertTrue(f.ok());
        JsonNode j = JSON.readTree(f.toJson());
        assertEquals("opened_for_review", j.get("status").asText());
        assertEquals(3, j.get("changes").asInt());
        assertEquals(4, j.get("axiom_changes").asInt());
        assertTrue(j.get("next").asText().contains("KGCL Review tab"));
    }

    // ---- run4, turn 2 ----

    @Test
    void anEdgeThatIsAlreadyThereIsAlreadyTrue() throws Exception {
        JsonNode p = json("create edge <" + P + "Margherita> rdfs:subClassOf <" + P + "NamedPizza>").get("problems").get(0);
        assertEquals("already_true", p.get("kind").asText());
        assertEquals(1, p.get("line").asInt());
        assertEquals(KgclFeedback.HINT_ALREADY_TRUE, p.get("hint").asText());
    }

    // ---- the other kinds ----

    @Test
    void creatingAnExistingClassIsAlreadyExists() throws Exception {
        JsonNode p = json("create class <" + P + "Margherita> 'Margherita'").get("problems").get(0);
        assertEquals("already_exists", p.get("kind").asText());
        assertEquals(String.format(KgclFeedback.HINT_ALREADY_EXISTS, P + "Margherita"), p.get("hint").asText());
    }

    @Test
    void anUnknownEntityThatNoLineCreatesIsUnknownEntity() throws Exception {
        JsonNode p = json("create edge <" + P + "Calzone> rdfs:subClassOf <" + P + "NamedPizza>").get("problems").get(0);
        assertEquals("unknown_entity", p.get("kind").asText());
        assertEquals(String.format(KgclFeedback.HINT_UNKNOWN, P + "Calzone"), p.get("hint").asText());
        assertFalse(p.has("depends_on"));
    }

    @Test
    void aLaterCreationFailureDoesNotExplainAnEarlierLine() throws Exception {
        // The edge on line 1 uses Calzone before line 2 (failing) would create it: unknown, not dependent.
        JsonNode p = json(CALZONE_NAMED + "\ncreate node <" + P + "Calzone> 'Calzone'").get("problems").get(0);
        assertEquals(1, p.get("line").asInt());
        assertEquals("unknown_entity", p.get("kind").asText());
    }

    @Test
    void theUnknownEntityHintNoLongerSuggestsCreatingIt() {
        // run5: "... or create it on an earlier line" led the model to create made-up classes.
        assertFalse(KgclFeedback.HINT_UNKNOWN.contains("create it"));
        assertTrue(KgclFeedback.HINT_UNKNOWN.contains("search_entities"));
    }

    // ---- run5, call 2: classes created in a made-up namespace ----

    @Test
    void creatingInANamespaceTheOntologyDoesNotUseIsUnfamiliarNamespace() throws Exception {
        String X = "http://example.org#";
        JsonNode j = json("create class <" + X + "VegetarianPizza> 'VegetarianPizza'\n"
                + "create class <" + X + "Margherita> 'Margherita'\n"
                + "create edge <" + X + "Margherita> rdfs:subClassOf <" + X + "VegetarianPizza>\n"
                + "create class <" + X + "NamedPizza> 'NamedPizza'\n"
                + "create class <" + X + "Calzone> 'Calzone'\n"
                + "create edge <" + X + "Calzone> rdfs:subClassOf <" + X + "NamedPizza>");
        assertEquals("problems", j.get("status").asText());
        JsonNode problems = j.get("problems");
        assertEquals(4, problems.size());
        for (JsonNode p : problems) {
            assertEquals("unfamiliar_namespace", p.get("kind").asText());
            assertEquals(String.format(KgclFeedback.HINT_NAMESPACE, X, P), p.get("hint").asText());
        }
    }

    @Test
    void theUsualNamespaceIsTheOneMostOfTheOntologysClassesUse() {
        assertEquals(P, KgclFeedback.usualNamespace(pizza));
        assertTrue(KgclFeedback.namespacesOf(pizza).contains(P));
    }

    // ---- a new, empty ontology (create_ontology): nothing in it to compare a namespace with ----

    private static final String GEO = "http://example.org/geography";

    private static KgclFeedback inNewOntology(String iri, String kgcl) throws Exception {
        OWLOntology empty = OWLManager.createOWLOntologyManager().createOntology(IRI.create(iri));
        return KgclFeedback.of(kgcl, KgclChangeset.prepare(kgcl, empty,
                new StructuralReasonerFactory().createReasoner(empty)), empty);
    }

    @Test
    void aNewOntologyAcceptsClassesInItsOwnNamespace() throws Exception {
        // What the model sent on 14 December; it was refused as unfamiliar_namespace, twice.
        String g = "<" + GEO + "#";
        KgclFeedback f = inNewOntology(GEO, "create class " + g + "Place> 'place'\n"
                + "create class " + g + "Country> 'country'\n"
                + "create class " + g + "City> 'city'\n"
                + "create class " + g + "CapitalCity> 'capital city'\n"
                + "create edge " + g + "Country> rdfs:subClassOf " + g + "Place>\n"
                + "create edge " + g + "City> rdfs:subClassOf " + g + "Place>\n"
                + "create edge " + g + "CapitalCity> rdfs:subClassOf " + g + "City>\n"
                + "add definition 'A geographic location or region.' to " + g + "Place>");
        assertTrue(f.ok(), () -> f.problems().toString());
    }

    @Test
    void aNewOntologyAlsoAcceptsItsOwnIriWithASlash() throws Exception {
        assertTrue(inNewOntology(GEO, "create class <" + GEO + "/Place> 'place'").ok());
        assertTrue(inNewOntology(GEO + "#", "create class <" + GEO + "#Place> 'place'").ok());
        assertTrue(inNewOntology(GEO + "/", "create class <" + GEO + "/Place> 'place'").ok());
    }

    @Test
    void aNewOntologyStillRefusesOtherNamespacesAndNamesItsOwn() throws Exception {
        for (String made : new String[]{"http://example.org/other#", "http://example.org/geography2#"}) {
            KgclFeedback f = inNewOntology(GEO, "create class <" + made + "Place> 'place'");
            assertEquals("unfamiliar_namespace", f.problems().get(0).kind());
            assertEquals(String.format(KgclFeedback.HINT_NAMESPACE, made, GEO + "#"), f.problems().get(0).hint());
        }
    }

    @Test
    void anyOtherSyntaxErrorGetsTheGeneralHint() throws Exception {
        JsonNode p = json("make Margherita vegetarian").get("problems").get(0);
        assertEquals("syntax", p.get("kind").asText());
        assertEquals(KgclFeedback.HINT_SYNTAX, p.get("hint").asText());
        assertTrue(p.get("parser").size() >= 1);
    }

    @Test
    void windowsLineEndingsGiveTheSameLinesAndTexts() throws Exception {
        JsonNode p = json(MARGHERITA_VEG + "\r\ncreate node <" + P + "Calzone> 'Calzone'\r\n" + CALZONE_NAMED)
                .get("problems").get(0);
        assertEquals(2, p.get("line").asInt());
        assertEquals("create node <" + P + "Calzone> 'Calzone'", p.get("text").asText());
    }

    @Test
    void theJsonIsValidForQuotesBackslashesAndControlCharacters() throws Exception {
        String odd = "a \"quoted\" \\ back\tslash\nnew line \u0001";
        assertEquals(odd, JSON.readTree("{\"s\":" + JsonText.str(odd) + "}").get("s").asText());
        // and a whole answer for a line full of them parses
        assertEquals("problems", json("create class <" + P + "X> 'it\\'s \"odd\"' \\").get("status").asText());
    }
}
