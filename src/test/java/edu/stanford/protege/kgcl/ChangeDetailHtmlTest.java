package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.reasoner.structural.StructuralReasonerFactory;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangeDetailHtmlTest {

    private final Pizza pizza = new Pizza();
    private final ChangeDetailHtml html = new ChangeDetailHtml(IRI::getShortForm, Object::toString);

    private ChangeDescription describe(String kgcl) {
        ReviewItem item = ReviewSession.open(kgcl, pizza.ontology,
                                             new StructuralReasonerFactory().createReasoner(pizza.ontology))
                                       .getItems().get(0);
        return ChangeDescriber.describe(item, pizza.ontology, IRI::getShortForm);
    }

    @Test
    void theHeaderHasTheStatusTheLineAndTheKgclAsWritten() {
        String header = html.header(describe("rename pizza:Margherita from 'margherita' to 'x'"));

        assertTrue(header.contains("<b>→ will apply</b> &middot; line 1"), header);
        assertTrue(header.contains("<font face='Monospaced'>rename pizza:Margherita from &#39;margherita&#39; to &#39;x&#39;</font>"),
                   header);
    }

    @Test
    void theHeaderGivesTheReasonOfARejection() {
        ChangeDescription d = describe("rename pizza:Pizza from 'nope' to 'pie'");
        String header = html.header(d);

        assertTrue(header.contains("<b>✕ rejected</b>"), header);
        assertTrue(header.contains("<p>" + ChangeDetailHtml.escape(d.getItem().getReason()) + "</p>"), header);
    }

    @Test
    void theHeaderListsTheWarningsAndEscapesTheText() {
        String header = html.header(describe("add definition 'A <b> & c' to pizza:Margherita"));

        assertTrue(header.contains("&#39;A &lt;b&gt; &amp; c&#39;"), header);
        assertTrue(header.contains("<p>⚠ Margherita already has a definition; KGCL adds a second one.</p>"), header);
    }

    @Test
    void aNewEntitySaysWhatTheHierarchyShowsInstead() {
        ReviewItem item = ReviewSession.open("create class pizza:Hawaiian 'hawaiian'\n"
                                             + "create edge pizza:Hawaiian rdfs:subClassOf pizza:NamedPizza",
                                             pizza.ontology,
                                             new StructuralReasonerFactory().createReasoner(pizza.ontology))
                                       .getItems().get(1);
        String header = html.header(ChangeDescriber.describe(item, pizza.ontology, IRI::getShortForm));

        assertTrue(header.contains("<p>\u2139 Hawaiian is new in this list; the hierarchy shows NamedPizza, "
                                   + "the nearest existing parent.</p>"), header);
    }

    @Test
    void aNewEntityWithoutAParentHasNothingToShow() {
        String header = html.header(describe("create relation pizza:hasCrust 'has crust'"));

        assertTrue(header.contains("hasCrust is new in this list; the hierarchy has nothing to show for it."), header);
    }

    @Test
    void anExistingEntityGetsNoNote() {
        assertFalse(html.header(describe("rename pizza:Margherita from 'margherita' to 'x'")).contains("\u2139"));
    }

    @Test
    void aRemovedFactIsStruckThroughAndAnAddedOneMarked() {
        String body = html.beforeAfter(describe("rename pizza:Margherita from 'margherita' to 'x'"));

        assertTrue(body.contains("<b>Label</b>"), body);
        // The Italian label is on both sides, unmarked.
        assertTrue(body.contains("<td valign='top'>'Margherita'@it<br><font color='#C62828'>− '<s>margherita</s>'"),
                   body);
        assertTrue(body.contains("<td valign='top'>'Margherita'@it<br><font color='#2E7D32'>+ '<u>x</u>'</font>"), body);
    }

    @Test
    void wordDiffMarksOnlyTheWordsThatDiffer() {
        String[] diff = ChangeDetailHtml.wordDiff("A pizza with tomato and mozzarella.",
                                                  "A thin pizza with tomato and basil.");

        assertEquals("A pizza with tomato and <s>mozzarella.</s>", diff[0]);
        assertEquals("A <u>thin</u> pizza with tomato and <u>basil.</u>", diff[1]);
    }

    @Test
    void wordDiffKeepsTheSpacesAndEscapes() {
        String[] diff = ChangeDetailHtml.wordDiff("a  <b>", "a  & c");

        assertEquals("a  <s>&lt;b&gt;</s>", diff[0]);
        assertEquals("a  <u>&amp;</u> <u>c</u>", diff[1]);
    }

    @Test
    void wordDiffOfAnEmptyText() {
        assertEquals(List.of("", "<u>new</u>"), List.of(ChangeDetailHtml.wordDiff("", "new")));
        assertEquals(List.of("<s>old</s>", ""), List.of(ChangeDetailHtml.wordDiff("old", "")));
    }

    @Test
    void aChangedDefinitionMarksTheChangedWordsOnly() {
        String body = html.beforeAfter(describe("change definition of pizza:Margherita to "
                                                + "'A pizza with tomato and basil.'"));

        assertTrue(body.contains("− 'A pizza with tomato and <s>mozzarella.</s>'"), body);
        assertTrue(body.contains("+ 'A pizza with tomato and <u>basil.</u>'"), body);
    }

    @Test
    void aRenameMarksTheChangedWordsWithTheRestKept() {
        String body = html.beforeAfter(describe("rename pizza:Margherita from 'margherita' to 'queen margherita'"));

        assertTrue(body.contains("+ '<u>queen</u> margherita'"), body);
        assertTrue(body.contains("− 'margherita'"), body);
    }

    @Test
    void aNewTextWithNothingRemovedIsMarkedWhole() {
        // Not a replacement: nothing is removed, so no word diff.
        String body = html.beforeAfter(describe("create exact synonym 'regina' for pizza:Margherita"));

        assertFalse(body.contains("<u>"), body);
    }

    @Test
    void aMoveDrawsTheEntityUnderItsOldAndNewParent() {
        String body = html.beforeAfter(describe("move pizza:American from pizza:NamedPizza to pizza:VegetarianPizza"));
        String tree = "<br>&nbsp;&nbsp;&nbsp;\u2514 American";

        assertTrue(body.contains("− <s>" + html.link(IRI.create(Pizza.NS + "NamedPizza")) + "</s></font>" + tree),
                   body);
        assertTrue(body.contains("+ " + html.link(IRI.create(Pizza.NS + "VegetarianPizza")) + "</font>" + tree),
                   body);
    }

    @Test
    void aParentKeptOnBothSidesIsDrawnUnmarked() {
        String body = html.beforeAfter(describe("create edge pizza:Margherita rdfs:subClassOf pizza:VegetarianPizza"));

        assertTrue(body.contains("<td valign='top'>" + html.link(IRI.create(Pizza.NS + "NamedPizza"))
                                 + "<br>&nbsp;&nbsp;&nbsp;\u2514 Margherita"), body);
    }

    @Test
    void onlyParentsAreDrawnAsTrees() {
        String body = html.beforeAfter(describe("create exact synonym 'regina' for pizza:Margherita"));

        assertFalse(body.contains("\u2514"), body);
    }

    @Test
    void theAxiomsAreListedRemovedFirstWithTheirCounts() {
        ChangeDescription d = describe("move pizza:American from pizza:NamedPizza to pizza:VegetarianPizza");
        String axioms = new ChangeDetailHtml(IRI::getShortForm, o -> "AXIOM").axioms(d);

        assertEquals("<html><body><p><b>Removed (1)</b><br><font color='#C62828'>\u2212 <s>AXIOM</s></font></p>"
                     + "<p><b>Added (1)</b><br><font color='#2E7D32'>+ AXIOM</font></p></body></html>", axioms);
    }

    @Test
    void axiomsAreWrittenByTheObjectsFunctionAndEscaped() {
        ChangeDescription d = describe("create class pizza:Hawaiian 'hawaiian'");
        String axioms = new ChangeDetailHtml(IRI::getShortForm, o -> "<" + o.getClass().getSimpleName() + ">")
                .axioms(d);

        assertTrue(axioms.contains("<b>Added (2)</b>"), axioms);
        assertTrue(axioms.contains("+ &lt;OWLDeclarationAxiomImpl&gt;"), axioms);
        assertFalse(axioms.contains("Removed"), axioms);
    }

    @Test
    void aLineThatChangesNoAxiomSaysSo() {
        assertEquals("<html><body><p>No axioms would change.</p></body></html>",
                     html.axioms(describe("delete pizza:Calzone2")));
    }

    @Test
    void aSynonymShowsItsScope() {
        String body = html.beforeAfter(describe("create exact synonym 'regina' for pizza:Margherita"));

        assertTrue(body.contains("+ 'regina' (exact)"), body);
    }

    @Test
    void aNewEntityDoesNotExistBefore() {
        String body = html.beforeAfter(describe("create class pizza:Hawaiian 'hawaiian'"));

        assertTrue(body.contains("<td valign='top'><i>does not exist</i></td><td valign='top'></td>"), body);
        assertTrue(body.contains("<td valign='top'><i>none</i></td>"), body);
    }

    @Test
    void anEntityIsALinkToItsIri() {
        String body = html.beforeAfter(describe("create edge pizza:Margherita rdfs:subClassOf pizza:VegetarianPizza"));

        assertTrue(body.contains("+ <a href='" + IRI.create(Pizza.NS + "VegetarianPizza") + "'>VegetarianPizza</a>"), body);
    }

    @Test
    void aLineThatChangesNothingSaysSo() {
        assertEquals("<html><body><p>Nothing would change.</p></body></html>",
                     html.beforeAfter(describe("delete pizza:Calzone2")));
    }

    @Test
    void aTypeWithoutADescriptionPointsToTheAxioms() {
        ChangeDescription d = new ChangeDescription(describe("delete pizza:American").getItem(), "x",
                                                    EntityFacts.before(IRI.create(Pizza.NS + "American"), pizza.ontology),
                                                    EntityFacts.before(IRI.create(Pizza.NS + "American"), pizza.ontology),
                                                    List.of(), List.of(), false);

        String body = html.beforeAfter(d);
        assertTrue(body.contains("No before and after for this change type"), body);
        assertFalse(body.contains("<s>"), body);
    }
}
