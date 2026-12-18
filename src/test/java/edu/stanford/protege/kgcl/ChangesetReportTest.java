package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.reasoner.structural.StructuralReasonerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangesetReportTest {

    private OWLOntology ontology;

    @BeforeEach
    void load() throws Exception {
        ontology = OWLManager.createOWLOntologyManager()
                             .loadOntologyFromOntologyDocument(new StringDocumentSource(KgclChangesetTest.TURTLE));
    }

    private KgclChangeset prepare(String kgcl) {
        return KgclChangeset.prepare(kgcl, ontology,
                                     new StructuralReasonerFactory().createReasoner(ontology));
    }

    private String details(KgclChangeset cs) {
        return ChangesetReport.details(cs, axiom -> axiom.getAxiomType().getName());
    }

    @Test
    void summarisesATranslatedChange() {
        KgclChangeset cs = prepare("create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza");

        assertEquals("1 KGCL change → 1 OWL change.", ChangesetReport.summary(cs));
        assertEquals("+ SubClassOf\n", details(cs));
    }

    @Test
    void showsRemovedAndAddedAxioms() {
        KgclChangeset cs = prepare("rename pizza:Pizza from 'pizza' to 'pie'");

        assertEquals("1 KGCL change → 2 OWL changes.", ChangesetReport.summary(cs));
        assertEquals("- AnnotationAssertion\n+ AnnotationAssertion\n", details(cs));
    }

    @Test
    void mentionsSkippedRejections() {
        KgclChangeset cs = prepare("rename pizza:Pizza from 'nope' to 'pie'\n"
                                   + "create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza");

        assertEquals("2 KGCL changes → 1 OWL change. 1 rejected change will be skipped.",
                     ChangesetReport.summary(cs));
        assertTrue(details(cs).startsWith("Rejected: rename pizza:Pizza from \"nope\" to \"pie\"\n    "),
                   details(cs));
    }

    @Test
    void rejectionAloneIsNotSkipped() {
        KgclChangeset cs = prepare("rename pizza:Pizza from 'nope' to 'pie'");

        assertEquals("1 KGCL change → 0 OWL changes. 1 rejected change.", ChangesetReport.summary(cs));
    }

    @Test
    void listsSyntaxErrorsWithTheirPosition() {
        KgclChangeset cs = prepare("creat edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza");

        assertTrue(ChangesetReport.summary(cs).endsWith("Nothing can be applied."));
        assertTrue(details(cs).startsWith("line 1, column "), details(cs));
    }

    @Test
    void explainsAutoIds() {
        KgclChangeset cs = prepare("create class AUTOID:1 'new pizza'");

        assertEquals("AUTOID: identifiers are not supported yet. Nothing can be applied.",
                     ChangesetReport.summary(cs));
        assertTrue(details(cs).startsWith("Unsupported automatic ID: "), details(cs));
    }

    @Test
    void emptyTextHasNothingToApply() {
        assertEquals("Nothing to apply.", ChangesetReport.summary(prepare("")));
    }

    @Test
    void thePreviewSaysNothingChangedYet() {
        assertEquals("Preview: 1 KGCL change → 1 OWL change. Nothing changes until you click Apply.",
                     ChangesetReport.preview(prepare("create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza")));
    }

    @Test
    void thePreviewAddsNothingWhenNothingCanBeApplied() {
        KgclChangeset cs = prepare("rename pizza:Pizza from 'nope' to 'pie'");

        assertEquals(ChangesetReport.summary(cs), ChangesetReport.preview(cs));
    }

    @Test
    void afterApplyRejectedChangesWereSkipped() {
        KgclChangeset cs = prepare("rename pizza:Pizza from 'nope' to 'pie'\n"
                                   + "create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza");

        assertEquals("Applied: 1 KGCL change → 1 OWL change. 1 rejected change was skipped. Edit → Undo reverts it.",
                     ChangesetReport.applied(cs, 1));
    }

    @Test
    void changesThatCancelOutAreReportedAsNothingApplied() {
        KgclChangeset cs = prepare("create edge pizza:Margherita rdfs:subClassOf pizza:NamedPizza");

        assertEquals("Nothing applied: the changes cancel each other out.", ChangesetReport.applied(cs, 0));
    }

    @Test
    void aFailedApplyIsReported() {
        assertEquals("Could not apply the changes: vetoed. See the log for details.",
                     ChangesetReport.applyFailed(new RuntimeException("vetoed")));
    }
}
