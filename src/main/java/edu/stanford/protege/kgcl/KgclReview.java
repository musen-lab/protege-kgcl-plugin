package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.model.Change;

import javax.swing.Action;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * An open KGCL Review view, as other code sees it: accept and reject (T7.1) and the chat panel
 * (T6.7) use it, through {@link KgclReviews}, without changing the view. All of it runs on the
 * Swing thread.
 */
public interface KgclReview {

    /** Opens a KGCL text for review, replacing the list on show. The preview runs in the background. */
    void open(String kgcl, String sourceName);

    /**
     * Opens a KGCL text that was just read from a file. Re-check then reads the file again, so
     * pass the file only when the text is what it holds.
     */
    default void open(String kgcl, String sourceName, Path file) {
        open(kgcl, sourceName);
    }

    /** Opens kgcl-java changes for review, written as KGCL text with the active ontology's prefixes. */
    void open(List<Change> changes, String sourceName);

    /** The session on show, or null. */
    ReviewSession getSession();

    /** The item of the selected line, or null (nothing selected, or a group header). */
    ReviewItem getSelectedItem();

    /** Runs with the selected item, or null, whenever the selection changes. */
    void addSelectionListener(Consumer<ReviewItem> listener);

    /** Runs with each session the view shows, once its preview is done. */
    void addSessionListener(Consumer<ReviewSession> listener);

    /** Adds a column after the others. */
    void addColumn(ReviewColumn column);

    /** Adds a section below the detail's before and after. */
    void addDetailSection(ReviewDetailSection section);

    /** Adds a button for an action to the toolbar's first row, after Apply all. */
    void addToolbarAction(Action action);
}
