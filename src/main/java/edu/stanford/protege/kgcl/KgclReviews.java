package edu.stanford.protege.kgcl;

import org.protege.editor.owl.OWLEditorKit;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Where other code finds the KGCL Review views and adds to them. An extension registered here is
 * installed in every view, those open now and those opened later. Use it on the Swing thread.
 */
public final class KgclReviews {

    private static final List<ReviewExtension> extensions = new CopyOnWriteArrayList<>();
    // One view per Protégé window (editor kit) at most is found; weak, so a closed window is let go.
    private static final Map<Object, KgclReview> views = new WeakHashMap<>();
    // A list waiting for a window's view to open: Protégé creates a view only when it is first shown.
    private static final Map<Object, Consumer<KgclReview>> waiting = new WeakHashMap<>();

    private KgclReviews() {
    }

    /** Installs an extension in every view, now and when one opens. */
    public static void register(ReviewExtension extension) {
        extensions.add(extension);
        for (KgclReview review : List.copyOf(views.values())) {
            extension.install(review);
        }
    }

    public static void unregister(ReviewExtension extension) {
        extensions.remove(extension);
    }

    /** The KGCL Review view open in a Protégé window, or null when the window has none. */
    public static KgclReview find(OWLEditorKit editorKit) {
        return viewOf(editorKit);
    }

    static KgclReview viewOf(Object editorKit) {
        return views.get(editorKit);
    }

    static void open(Object editorKit, String kgcl, String sourceName) {
        open(editorKit, kgcl, sourceName, null);
    }

    /**
     * Opens a KGCL text in a window's view, or, when it has none yet, in the next one that opens there.
     *
     * @param file The file the text was read from, or null.
     */
    static void open(Object editorKit, String kgcl, String sourceName, Path file) {
        KgclReview review = views.get(editorKit);
        if (review != null) {
            review.open(kgcl, sourceName, file);
        } else {
            waiting.put(editorKit, view -> view.open(kgcl, sourceName, file));
        }
    }

    /** A view has opened: registers it, and installs every extension in it. */
    static void opened(Object editorKit, KgclReview review) {
        views.put(editorKit, review);
        for (ReviewExtension extension : extensions) {
            extension.install(review);
        }
        Consumer<KgclReview> list = waiting.remove(editorKit);
        if (list != null) {
            list.accept(review);
        }
    }

    static void closed(Object editorKit, KgclReview review) {
        views.remove(editorKit, review);
    }
}
