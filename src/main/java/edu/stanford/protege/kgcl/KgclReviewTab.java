package edu.stanford.protege.kgcl;

import org.protege.editor.core.ui.workspace.WorkspaceTab;
import org.protege.editor.core.ui.workspace.WorkspaceTabPlugin;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLWorkspace;
import org.protege.editor.owl.ui.OWLWorkspaceViewsTab;

import java.nio.file.Path;

/**
 * The KGCL Review tab (layout in viewconfig-kgclreviewtab.xml). Protégé loads a tab's class
 * through the bundle that declares it, so the tab must be a class of this bundle: naming
 * Protégé's own class in plugin.xml fails, since nothing here imports its package.
 */
public class KgclReviewTab extends OWLWorkspaceViewsTab {

    // This bundle's symbolic name and the tab's id in plugin.xml.
    private static final String PLUGIN_ID = "protege-kgcl-plugin.KgclReviewTab";

    static void review(OWLEditorKit editorKit, String kgcl, String sourceName) {
        review(editorKit, kgcl, sourceName, null);
    }

    /**
     * Opens a KGCL text for review in a Protégé window: in its review view if one is open, else in
     * this tab, added if it is closed. The tab is brought to the front either way, if it is there.
     *
     * @param file The file the text was read from, for Re-check to read again, or null.
     */
    static void review(OWLEditorKit editorKit, String kgcl, String sourceName, Path file) {
        boolean viewOpen = KgclReviews.find(editorKit) != null;
        KgclReviews.open(editorKit, kgcl, sourceName, file);
        if (!select(editorKit.getOWLWorkspace()) && !viewOpen) {
            add(editorKit.getOWLWorkspace());
        }
    }

    /** Brings the tab to the front, adding it if it is closed. */
    static void show(OWLEditorKit editorKit) {
        if (!select(editorKit.getOWLWorkspace())) {
            add(editorKit.getOWLWorkspace());
        }
    }

    private static boolean select(OWLWorkspace workspace) {
        for (WorkspaceTab tab : workspace.getWorkspaceTabs()) {
            if (tab instanceof KgclReviewTab) {
                workspace.setSelectedTab(tab);
                return true;
            }
        }
        return false;
    }

    private static void add(OWLWorkspace workspace) {
        for (WorkspaceTabPlugin plugin : workspace.getOrderedPlugins()) {
            if (plugin.getId().equals(PLUGIN_ID)) {
                workspace.setSelectedTab(workspace.addTabForPlugin(plugin));
            }
        }
    }
}
