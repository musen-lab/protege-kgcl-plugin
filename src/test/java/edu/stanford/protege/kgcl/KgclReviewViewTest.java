package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.reasoner.structural.StructuralReasonerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KgclReviewViewTest {

    private final Pizza pizza = new Pizza();

    private ReviewSession open(String kgcl) {
        return ReviewSession.open(kgcl, pizza.ontology, new StructuralReasonerFactory().createReasoner(pizza.ontology));
    }

    @Test
    void statusCountsAreInParentheses() {
        assertEquals("will apply (4)", KgclReviewView.countLabel(ReviewItem.Status.WILL_APPLY, 4));
        assertEquals("rejected (0)", KgclReviewView.countLabel(ReviewItem.Status.REJECTED, 0));
    }

    @Test
    void recheckIsOnWhenSomethingMayBeNew() {
        assertFalse(KgclReviewView.canRecheck(false, false, false, false), "no list");
        assertFalse(KgclReviewView.canRecheck(false, true, false, false), "a text, and the ontology is the same");
        assertTrue(KgclReviewView.canRecheck(false, true, false, true), "the ontology changed");
        assertTrue(KgclReviewView.canRecheck(false, true, true, false), "the file may have changed");
        assertFalse(KgclReviewView.canRecheck(true, true, true, true), "already checking");
    }

    @Test
    void recheckReadsTheFileAgain(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("changes.kgcl");
        KgclFiles.write(file, "new text");
        assertEquals(new KgclReviewView.Reread("new text", ""), KgclReviewView.reread(file, "old text"));
        assertEquals(new KgclReviewView.Reread("old text", ""), KgclReviewView.reread(null, "old text"));

        Files.delete(file);
        KgclReviewView.Reread gone = KgclReviewView.reread(file, "old text");
        assertEquals("old text", gone.kgcl());
        assertTrue(gone.note().startsWith("Cannot read changes.kgcl"), gone.note());
    }

    @Test
    void unsavedEditsDoNotCountAsTheFile(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("changes.kgcl");
        KgclFiles.write(file, "a\r\nb\n");
        assertTrue(KgclFiles.holds(file, "a\nb\n"));
        assertFalse(KgclFiles.holds(file, "a\nb edited\n"));
        assertFalse(KgclFiles.holds(folder.resolve("none.kgcl"), "a"));
    }

    @Test
    void editedTextSaysWhereItCameFrom() {
        assertEquals("propose_kgcl", EditKgclDialog.nameOf("a", "a", "propose_kgcl", null), "not edited");
        assertEquals("Edited text", EditKgclDialog.nameOf("b", "a", "propose_kgcl", null));
        assertEquals("Edited text", EditKgclDialog.nameOf("b", "", null, null), "written from scratch");
        assertEquals("x.kgcl", EditKgclDialog.nameOf("b", "a", "propose_kgcl", Path.of("/tmp/x.kgcl")));
    }

    @Test
    void anEmptyTableSaysWhichBoxHidesTheLines() {
        var hidden = new java.util.LinkedHashMap<String, Integer>();
        assertEquals(null, KgclReviewView.whyEmpty(hidden, false), "an empty list: nothing is hidden");
        hidden.put("will apply", 48);
        assertEquals("48 lines are hidden. Tick \u201cwill apply\u201d above to see them.", KgclReviewView.whyEmpty(hidden, false));
        hidden.put("rejected", 1);
        assertEquals("49 lines are hidden. Tick \u201cwill apply\u201d or \u201crejected\u201d above to see them.", KgclReviewView.whyEmpty(hidden, false));
        assertTrue(KgclReviewView.whyEmpty(hidden, true).startsWith("No line matches the search, or"));
    }

    @Test
    void anAgentLearnsWhetherAListWaitsIsHiddenOrWasApplied() {
        assertEquals("empty", KgclReviewView.state(null, false, null, 0).status());
        assertEquals("checking", KgclReviewView.state(null, true, "x", 0).status());
        ReviewSession session = open("create exact synonym 'a' for pizza:Margherita");
        var waiting = KgclReviewView.state(session, false, "Proposed in the chat", 1);
        assertEquals("waiting", waiting.status());
        assertEquals(1, waiting.willApply());
        assertTrue(waiting.next().contains("tell them to tick it"));
        assertFalse(KgclReviewView.state(session, false, "x", 0).next().contains("tick"));
        session.markApplied();
        assertEquals("applied", KgclReviewView.state(session, false, "x", 0).status());
        assertEquals(1, KgclReviewView.state(session, false, "x", 0).applied());
    }

    /** The rule the view uses after a check and after Cancel, which brings back the list on show. */
    @Test
    void applyAllIsOnOnlyForAnUpToDateListWithoutSyntaxErrors() {
        assertFalse(KgclReviewView.canApplyAll(null));
        assertTrue(KgclReviewView.canApplyAll(open("create exact synonym 'a' for pizza:Margherita")));
        assertFalse(KgclReviewView.canApplyAll(open("create exact synonym 'a' for pizza:Margherita\nrenam x")));

        ReviewSession edited = open("create exact synonym 'a' for pizza:Margherita");
        pizza.manager.addAxiom(pizza.ontology, pizza.factory.getOWLDeclarationAxiom(
                pizza.factory.getOWLClass(IRI.create(Pizza.NS + "Hawaiian"))));
        assertFalse(KgclReviewView.canApplyAll(edited));
    }
}
