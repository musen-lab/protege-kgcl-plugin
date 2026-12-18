package edu.stanford.protege.kgcl;

import org.protege.editor.owl.ui.action.ProtegeOWLAction;

import java.awt.event.ActionEvent;

/** Tools → KGCL Review: brings the review tab to the front, adding it if it is closed. */
public class ReviewKgclAction extends ProtegeOWLAction {

    @Override
    public void initialise() {
    }

    @Override
    public void dispose() {
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        KgclReviewTab.show(getOWLEditorKit());
    }
}
