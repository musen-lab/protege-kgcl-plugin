package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.model.Change;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLEntity;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/** One line of a change list under review: what it says, and what it would do (or, once applied, did). */
public final class ReviewItem {

    /** What a line would do, if the list were applied now; or that it was applied. */
    public enum Status {
        WILL_APPLY("will apply"),
        /** The list was applied, and this line with it. */
        APPLIED("applied"),
        ALREADY_TRUE("already true"),
        /** A creation of an entity the ontology already has. It is skipped, but nothing is wrong. */
        ALREADY_EXISTS("already exists"),
        NOTHING_TO_DO("nothing to do"),
        REJECTED("rejected"),
        SYNTAX_ERROR("syntax error");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final int position;
    private final int line;
    private final String text;
    private final Change change;
    private Status status;     // changes once at most, when the list is applied
    private final String reason;
    private final List<OWLAxiom> added;
    private final List<OWLAxiom> removed;
    private final IRI subject;
    private final Set<OWLEntity> entities;
    private IRI follow;
    private final List<Integer> usesCreatedOn;

    ReviewItem(int position, int line, String text, Change change, Status status, String reason,
               List<OWLAxiom> added, List<OWLAxiom> removed, IRI subject, Set<OWLEntity> entities) {
        this(position, line, text, change, status, reason, added, removed, subject, entities, null, List.of());
    }

    private ReviewItem(int position, int line, String text, Change change, Status status, String reason,
                       List<OWLAxiom> added, List<OWLAxiom> removed, IRI subject, Set<OWLEntity> entities,
                       IRI follow, List<Integer> usesCreatedOn) {
        this.position = position;
        this.line = line;
        this.text = text;
        this.change = change;
        this.status = status;
        this.reason = reason;
        this.added = Collections.unmodifiableList(added);
        this.removed = Collections.unmodifiableList(removed);
        this.subject = subject;
        this.entities = Collections.unmodifiableSet(entities);
        this.follow = follow;
        this.usesCreatedOn = Collections.unmodifiableList(usesCreatedOn);
    }

    /** The same item, with what only the whole list can tell. */
    ReviewItem withLinks(IRI follow, List<Integer> usesCreatedOn) {
        return new ReviewItem(position, line, text, change, status, reason, added, removed, subject, entities,
                              follow, usesCreatedOn);
    }

    /**
     * The list was applied: a line that would apply now says so.
     *
     * @param follow What the hierarchy should show for this item from now on.
     */
    void listApplied(IRI follow) {
        if (status == Status.WILL_APPLY) {
            status = Status.APPLIED;
        }
        this.follow = follow;
    }

    /** 1-based, in the order of the list. */
    public int getPosition() {
        return position;
    }

    /** The 1-based line of the KGCL text the item starts on. */
    public int getLine() {
        return line;
    }

    /** The KGCL as written. */
    public String getText() {
        return text;
    }

    /** The parsed change, or null for a syntax error. */
    public Change getChange() {
        return change;
    }

    /** The kind of change (for example {@code NodeRename}), or null for a syntax error. */
    public Class<? extends Change> getChangeType() {
        return change == null ? null : change.getClass();
    }

    public Status getStatus() {
        return status;
    }

    /** Why the line is rejected or cannot be read, or null. */
    public String getReason() {
        return reason;
    }

    /** The axioms applying the line would add (or added). */
    public List<OWLAxiom> getAddedAxioms() {
        return added;
    }

    /** The axioms applying the line would remove (or removed). */
    public List<OWLAxiom> getRemovedAxioms() {
        return removed;
    }

    /** The node or the edge's subject that the line is about, or null for a syntax error. */
    public IRI getSubject() {
        return subject;
    }

    /**
     * The classes, properties and individuals the line's axioms use, the subject first. Empty when
     * the line would change nothing.
     */
    public Set<OWLEntity> getEntities() {
        return entities;
    }

    /**
     * The entity the class hierarchy should show for this item: the subject when it is in the
     * ontology, otherwise (an entity this list creates) its nearest parent that is. Null when
     * there is none, as for a syntax error.
     */
    public IRI getFollow() {
        return follow;
    }

    /** The earlier lines that create entities this line uses, in order; empty for most lines. */
    public List<Integer> getUsesCreatedOn() {
        return usesCreatedOn;
    }
}
