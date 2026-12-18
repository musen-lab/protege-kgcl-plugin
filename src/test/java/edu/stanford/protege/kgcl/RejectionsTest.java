package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How rejected changes are recorded, reported and saved. */
class RejectionsTest {

    private final Pizza pizza = new Pizza();

    @Test
    void aRejectedChangeIsReportedAsWritten() {
        KgclChangeset cs = pizza.prepare("change definition of pizza:American to 'A pizza with pepperoni.'");

        assertEquals(1, cs.getRejectedChanges().size());
        assertEquals("change definition of pizza:American to \"A pizza with pepperoni.\"",
                     cs.render(cs.getRejectedChanges().get(0).getChange()));
        assertTrue(ChangesetDetails.details(cs, Object::toString)
                                  .startsWith("Rejected: change definition of pizza:American"));
    }

    @Test
    void theSavedRejectedFileHoldsTheChangeAsWritten() throws IOException {
        KgclChangeset cs = pizza.prepare("change definition of pizza:American to 'A pizza with pepperoni.'");
        StringWriter out = new StringWriter();
        KgclFiles.writeRejected(cs.getRejectedChanges(), cs.getPrefixManager(), out);

        assertTrue(out.toString().contains("change definition of pizza:American"), out.toString());
        assertFalse(out.toString().contains("remove definition"), out.toString());
    }

    @Test
    void aRejectedChangeContributesNoOwlChanges() {
        KgclChangeset cs = pizza.prepare("rename pizza:Pizza from 'nope' to 'pie'\n"
                                         + "create exact synonym 'pie' for pizza:Pizza");

        assertTrue(cs.getResults().get(0).getOwlChanges().isEmpty());
        assertEquals(1, cs.getOwlChanges().size());
    }

    @Test
    void theResultAndTheRejectionListAgree() {
        KgclChangeset cs = pizza.prepare("rename pizza:Pizza from 'nope' to 'pie'\n"
                                         + "create exact synonym 'pie' for pizza:Pizza");

        assertTrue(cs.getResults().get(0).isRejected());
        assertEquals(cs.getResults().get(0).getChange(), cs.getRejectedChanges().get(0).getChange());
        assertEquals(cs.getResults().get(0).getRejectionReason(), cs.getRejectedChanges().get(0).getReason());
    }

    @Test
    void appliedTogetherTheOthersStillApply() {
        pizza.apply("create exact synonym 'pie' for pizza:Pizza");
        KgclChangeset cs = pizza.prepare("rename pizza:Pizza from 'nope' to 'pie'\n"
                                         + "remove synonym 'pie' for pizza:Pizza");
        pizza.manager.applyChanges(cs.getOwlChanges());

        assertEquals(Set.of(), pizza.values("Pizza", Pizza.SYNONYM));
        assertEquals(Set.of("pizza"), pizza.labels("Pizza"));
    }

    @Test
    void everyReasonIsReported() {
        KgclChangeset cs = pizza.prepare("delete edge pizza:Calzone rdfs:subClassOf pizza:Stromboli");

        String reason = cs.getRejectedChanges().get(0).getReason();
        assertTrue(reason.contains("Calzone") && reason.contains("Stromboli"), reason);
    }
}
