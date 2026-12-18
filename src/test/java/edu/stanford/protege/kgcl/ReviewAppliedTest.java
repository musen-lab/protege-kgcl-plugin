package edu.stanford.protege.kgcl;

import org.junit.jupiter.api.Test;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.reasoner.OWLReasoner;
import org.semanticweb.owlapi.reasoner.structural.StructuralReasonerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static edu.stanford.protege.kgcl.ReviewItem.Status.ALREADY_EXISTS;
import static edu.stanford.protege.kgcl.ReviewItem.Status.ALREADY_TRUE;
import static edu.stanford.protege.kgcl.ReviewItem.Status.APPLIED;
import static edu.stanford.protege.kgcl.ReviewItem.Status.REJECTED;
import static edu.stanford.protege.kgcl.ReviewItem.Status.WILL_APPLY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the review says after Apply all, and when the same list is checked again. */
class ReviewAppliedTest {

    private static final String LIST = "create class pizza:Calzone 'calzone'\n"
                                       + "create edge pizza:Calzone rdfs:subClassOf pizza:NamedPizza\n"
                                       + "rename pizza:Pizza from 'nope' to 'pie'";

    private final Pizza pizza = new Pizza();
    private final OWLReasoner reasoner = new StructuralReasonerFactory().createReasoner(pizza.ontology);

    private ReviewSession open(String kgcl) {
        return ReviewSession.open(kgcl, pizza.ontology, reasoner);
    }

    private ReviewSession applied(String kgcl) {
        ReviewSession session = open(kgcl);
        pizza.manager.applyChanges(session.getChangeset().getOwlChanges());
        session.markApplied();
        return session;
    }

    private static List<ReviewItem.Status> statuses(ReviewSession session) {
        return session.getItems().stream().map(ReviewItem::getStatus).collect(Collectors.toList());
    }

    @Test
    void appliedLinesSaySoAndSkippedOnesKeepTheirReason() {
        ReviewSession session = open(LIST);
        assertEquals(List.of(WILL_APPLY, WILL_APPLY, REJECTED), statuses(session));
        ReviewItem first = session.getItems().get(0);
        String reason = session.getItems().get(2).getReason();

        pizza.manager.applyChanges(session.getChangeset().getOwlChanges());
        session.markApplied();

        assertEquals(List.of(APPLIED, APPLIED, REJECTED), statuses(session));
        assertEquals(reason, session.getItems().get(2).getReason());
        assertEquals(2, session.getCount(APPLIED));
        assertEquals(0, session.getCount(WILL_APPLY));
        assertEquals(1, session.getCount(REJECTED));
        assertSame(first, session.getItems().get(0), "data attached to an item stays with it");
    }

    @Test
    void anAppliedListIsUpToDateButCannotBeAppliedAgain() {
        ReviewSession session = applied(LIST);
        assertFalse(session.isOutOfDate());
        assertTrue(session.isApplied());
        assertFalse(KgclReviewView.canApplyAll(session));
    }

    @Test
    void undoingMakesItOutOfDateAgain() {
        ReviewSession session = applied(LIST);
        AtomicInteger calls = new AtomicInteger();
        session.addOutOfDateListener(calls::incrementAndGet);

        List<OWLOntologyChange> undo = new ArrayList<>();
        session.getChangeset().getOwlChanges().forEach(change -> undo.add(change.reverseChange()));
        Collections.reverse(undo);
        pizza.manager.applyChanges(undo);

        assertTrue(session.isOutOfDate());
        assertEquals(1, calls.get());
        assertEquals(List.of(WILL_APPLY, WILL_APPLY, REJECTED), statuses(session.recheck(reasoner)));
    }

    @Test
    void aNewClassIsFollowedItselfOnceItExists() {
        ReviewSession session = open(LIST);
        assertEquals(IRI.create(Pizza.NS + "NamedPizza"), session.getItems().get(0).getFollow());
        assertEquals(IRI.create(Pizza.NS + "Calzone"), applied(LIST).getItems().get(0).getFollow());
    }

    @Test
    void theDetailStillShowsBeforeAndAfter() {
        ReviewSession session = applied(LIST);
        ChangeDescription created = ChangeDescriber.describe(session.getItems().get(0), pizza.ontology, IRI::toString);
        assertTrue(created.getAfter().exists());
        assertTrue(created.getAfter().getFacts().size() > created.getBefore().getFacts().size());

        ReviewSession renamed = applied("rename pizza:Calzone from 'calzone' to 'folded pizza'");
        ChangeDescription rename = ChangeDescriber.describe(renamed.getItems().get(0), pizza.ontology, IRI::toString);
        assertTrue(rename.getBefore().getFacts().toString().contains("calzone"), rename.getBefore().getFacts().toString());
        assertFalse(rename.getAfter().getFacts().toString().contains("\"calzone\""), rename.getAfter().getFacts().toString());
        assertTrue(rename.getAfter().getFacts().toString().contains("folded pizza"));
    }

    @Test
    void checkingAnAppliedListAgainSaysTheClassAlreadyExists() {
        ReviewSession again = applied(LIST).recheck(reasoner);
        assertEquals(List.of(ALREADY_EXISTS, ALREADY_TRUE, REJECTED), statuses(again));
    }

    @Test
    void creatingAClassTwiceInOneListIsStillRejected() {
        ReviewSession session = open("create class pizza:Calzone 'calzone'\ncreate class pizza:Calzone 'calzone'");
        assertEquals(List.of(WILL_APPLY, REJECTED), statuses(session));
    }

    @Test
    void theTableShowsTheNewStatusesInTheSameRows() {
        ReviewSession session = open(LIST);
        ReviewTableModel model = new ReviewTableModel();
        model.setSession(session, IRI::toString);
        assertEquals("will apply", model.getValueAt(0, ReviewTableModel.STATUS));
        pizza.manager.applyChanges(session.getChangeset().getOwlChanges());
        session.markApplied();
        model.statusesChanged();
        assertEquals(3, model.getRowCount());
        assertEquals("applied", model.getValueAt(0, ReviewTableModel.STATUS));
        assertEquals("rejected", model.getValueAt(2, ReviewTableModel.STATUS));
    }

    @Test
    void onlyLinesToFixAreSavedAsRejected() {
        applied(LIST);

        // Checked again: the class is there now, which is nothing to fix; the rename still is.
        ReviewSession again = open(LIST);

        assertEquals(List.of(ALREADY_EXISTS, ALREADY_TRUE, REJECTED), statuses(again));
        assertEquals(1, again.getRejected().size());
        assertSame(again.getItems().get(2).getChange(), again.getRejected().get(0).getChange());
    }
}
