package edu.stanford.protege.kgcl;

import org.protege.editor.core.platform.OSUtils;
import org.protege.editor.core.ui.util.UIUtil;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;

/**
 * Lets the user type, open or save KGCL, check it against the active ontology, apply it, and save
 * the changes that were rejected.
 */
final class ApplyKgclDialog extends JDialog {

    private static final Logger logger = LoggerFactory.getLogger(ApplyKgclDialog.class);

    private final OWLEditorKit editorKit;
    private final OWLModelManager modelManager;
    private final JTextArea input = new JTextArea(14, 80);
    private final JTextArea details = new JTextArea(10, 80);
    private final JLabel status = new JLabel("Type or open KGCL changes, then Check.");
    private final JButton apply = new JButton("Apply");
    private final JButton saveRejected = new JButton("Save rejected…");
    // The file the text was opened from or saved to, if any.
    private File file;
    // The result of the last Check or Apply, while it still describes the text.
    private KgclChangeset checked;

    /** A dialog for a Protégé window, its editor holding {@code text} to start with. */
    ApplyKgclDialog(Frame owner, OWLEditorKit editorKit, String text) {
        super(owner, "Apply KGCL", true);
        this.editorKit = editorKit;
        this.modelManager = editorKit.getModelManager();

        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, input.getFont().getSize());
        input.setFont(mono);
        details.setFont(mono);
        details.setEditable(false);
        // Results describe the text as it was checked; after an edit they no longer apply.
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { textChanged(); }
            public void removeUpdate(DocumentEvent e) { textChanged(); }
            public void changedUpdate(DocumentEvent e) { textChanged(); }
        });

        JButton open = new JButton("Open…");
        JButton save = new JButton("Save…");
        JButton check = new JButton("Check");
        JButton review = new JButton("Review…");
        JButton close = new JButton("Close");
        open.addActionListener(e -> open());
        save.addActionListener(e -> save());
        check.addActionListener(e -> check());
        review.addActionListener(e -> review());
        apply.addActionListener(e -> apply());
        saveRejected.addActionListener(e -> saveRejected());
        close.addActionListener(e -> dispose());
        apply.setEnabled(false);
        saveRejected.setEnabled(false);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(open);
        buttons.add(save);
        buttons.add(check);
        buttons.add(review);
        buttons.add(apply);
        buttons.add(saveRejected);
        buttons.add(close);

        JPanel south = new JPanel(new BorderLayout());
        status.setBorder(BorderFactory.createEmptyBorder(4, 6, 0, 6));
        south.add(status, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.SOUTH);

        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.add(new JScrollPane(input), BorderLayout.CENTER);
        center.add(new JScrollPane(details), BorderLayout.SOUTH);

        JLabel target = new JLabel("Changes for: " + modelManager.getRendering(modelManager.getActiveOntology()));
        target.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        add(target, BorderLayout.NORTH);
        add(center, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
        input.setText(text);
        input.setCaretPosition(0);
        pack();
        setLocationRelativeTo(owner);
    }

    private KgclChangeset prepareAndShow() {
        KgclChangeset cs = KgclChangeset.prepare(input.getText(), modelManager.getActiveOntology(),
                                                 modelManager.getReasoner());
        details.setText(ChangesetReport.details(cs, modelManager::getRendering));
        details.setCaretPosition(0);
        setStatus(ChangesetReport.summary(cs));
        checked = cs;
        saveRejected.setEnabled(!cs.getRejectedChanges().isEmpty());
        return cs;
    }

    private void textChanged() {
        apply.setEnabled(false);
        saveRejected.setEnabled(false);
        checked = null;
    }

    private void check() {
        KgclChangeset cs = prepareAndShow();
        setStatus(ChangesetReport.preview(cs));
        apply.setEnabled(cs.canApply());
    }

    /** Hands the text to the KGCL Review tab, line by line with before and after, and closes the dialog. */
    private void review() {
        KgclReviewTab.review(editorKit, input.getText(), file != null ? file.getName() : "Text from Apply KGCL");
        dispose();
    }

    private void apply() {
        // Prepare again: the ontology may have been edited since the check.
        KgclChangeset cs = prepareAndShow();
        apply.setEnabled(false);
        try {
            setStatus(KgclApplier.apply(modelManager, cs).message());
        } catch (RuntimeException e) {
            logger.error("Applying KGCL changes failed", e);
            setStatus(ChangesetReport.applyFailed(e));
            apply.setEnabled(true);
        }
    }

    private void open() {
        // Protégé's chooser: the native one on macOS, and Protégé's last folder.
        File selected = UIUtil.openFile(this, "Open KGCL", "KGCL", Collections.emptySet());
        if (selected == null) {
            return;
        }
        try {
            input.setText(KgclFiles.read(selected.toPath()));
            input.setCaretPosition(0);
            file = selected;
            check();
        } catch (IOException e) {
            setStatus("Cannot read " + selected.getName() + ": " + e.getMessage());
        }
    }

    private void save() {
        Path target = chooseSaveTarget(file != null ? file : new File("changes.kgcl"));
        if (target == null) {
            return;
        }
        try {
            KgclFiles.write(target, input.getText());
            file = target.toFile();
            setStatus("Saved " + target.getFileName() + ".");
        } catch (IOException e) {
            setStatus("Cannot save " + target.getFileName() + ": " + e.getMessage());
        }
    }

    /** Saves the changes the last check rejected, with the reasons, to fix and apply later. */
    private void saveRejected() {
        if (checked == null) {
            return;
        }
        KgclChangeset rejected = checked;
        Path target = chooseSaveTarget(new File(file != null ? file.getPath() + ".rej" : "rejected.kgcl"));
        if (target == null) {
            return;
        }
        try {
            KgclFiles.writeRejected(rejected, target);
            setStatus("Saved " + rejected.getRejectedChanges().size() + " rejected to " + target.getFileName() + ".");
        } catch (IOException e) {
            setStatus("Cannot save " + target.getFileName() + ": " + e.getMessage());
        }
    }

    /**
     * Asks for a file to save to, suggesting {@code suggested}'s name in Protégé's last folder; asks before
     * overwriting, except on macOS, whose native dialog asks itself.
     */
    private Path chooseSaveTarget(File suggested) {
        File target = UIUtil.saveFile(this, "Save KGCL", "KGCL", Collections.emptySet(), suggested.getName());
        if (target == null) {
            return null;
        }
        if (!OSUtils.isOSX() && target.exists()
            && JOptionPane.showConfirmDialog(this, target.getName() + " exists. Replace it?", "Save KGCL",
                                             JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return null;
        }
        return target.toPath();
    }

    /** Shows a message in the status line, with the full text as a tooltip. */
    private void setStatus(String text) {
        // A label shows one line and cuts a long message off, so the dialog never grows.
        status.setText(text);
        status.setToolTipText(text);
    }
}
