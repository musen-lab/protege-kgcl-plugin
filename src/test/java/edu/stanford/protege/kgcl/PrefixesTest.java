package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.reasoner.structural.StructuralReasonerFactory;

import java.io.IOException;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which prefixes KGCL is read and written with. */
class PrefixesTest {

    // Like the published pizza.owl: the default prefix and pizza: name the same namespace.
    private static final String TURTLE = String.join("\n",
            "@prefix : <" + Pizza.NS + "> .",
            "@prefix pizza: <" + Pizza.NS + "> .",
            "@prefix owl: <http://www.w3.org/2002/07/owl#> .",
            "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .",
            "<http://example.invalid/ontologies/pizza/pizza.owl> a owl:Ontology .",
            ":Pizza a owl:Class ; rdfs:label \"pizza\" .");

    private KgclChangeset prepare(String kgcl) throws Exception {
        OWLOntology ontology = OWLManager.createOWLOntologyManager()
                                         .loadOntologyFromOntologyDocument(new StringDocumentSource(TURTLE));
        return KgclChangeset.prepare(kgcl, ontology, new StructuralReasonerFactory().createReasoner(ontology));
    }

    @Test
    void theNamedPrefixIsUsedNotTheEmptyOne() throws Exception {
        KgclChangeset cs = prepare("rename pizza:Pizza from 'nope' to 'pie'");

        assertEquals("rename pizza:Pizza from \"nope\" to \"pie\"", cs.render(cs.getChanges().get(0)));
    }

    @Test
    void aSavedRejectedFileCanBeReadBack() throws Exception {
        KgclChangeset cs = prepare("rename pizza:Pizza from 'nope' to 'pie'");
        StringWriter out = new StringWriter();
        KgclFiles.writeRejected(cs.getRejectedChanges(), cs.getPrefixManager(), out);

        assertTrue(prepare(out.toString()).getSyntaxErrors().isEmpty(), out.toString());
    }

    @Test
    void theEmptyPrefixIsNotOffered() throws Exception {
        assertFalse(prepare("").getPrefixManager().containsPrefixMapping(":"));
    }
}
