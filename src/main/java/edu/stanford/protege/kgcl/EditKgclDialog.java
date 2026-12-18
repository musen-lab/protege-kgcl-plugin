package edu.stanford.protege.kgcl;

import org.protege.editor.core.platform.OSUtils;
import org.protege.editor.core.ui.util.UIUtil;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;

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
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;

/**
 * The text of a change list, to write, open, edit and save. It checks and applies nothing: Review
 * hands the text to the KGCL Review tab, the one place for that.
 */
final class EditKgclDialog extends JDialog {

    private final OWLEditorKit editorKit;
    private final JTextArea input = new JTextArea(24, 90);
    private final JLabel status = new JLabel("Review checks the changes in the KGCL Review tab. Nothing is applied here.");
    private final JButton review = new JButton("Review");
    private final String startText;
    private final String startName;
    // The file the text was opened from or saved to, if any.
    private Path file;

    /**
     * @param text The text to start with, {@code ""} for none.
     * @param name What the review tab calls that text, or null.
     * @param file The file it was read from, or null.
     */
    EditKgclDialog(Frame owner, OWLEditorKit editorKit, String text, String name, Path file) {
        super(owner, "Edit KGCL", true);
        this.editorKit = editorKit;
        this.startText = text;
        this.startName = name;
        this.file = file;
        OWLModelManager modelManager = editorKit.getModelManager();
        add(content(modelManager.getRendering(modelManager.getActiveOntology())));
        getRootPane().setDefaultButton(review);
        pack();
        setLocationRelativeTo(owner);
    }

    private JPanel content(String ontologyName) {
        input.setFont(new Font(Font.MONOSPACED, Font.PLAIN, input.getFont().getSize()));
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { textChanged(); }
            public void removeUpdate(DocumentEvent e) { textChanged(); }
            public void changedUpdate(DocumentEvent e) { textChanged(); }
        });

        JButton open = new JButton("Open…");
        JButton save = new JButton("Save…");
        JButton cancel = new JButton("Cancel");
        open.addActionListener(e -> open());
        save.addActionListener(e -> save());
        review.addActionListener(e -> review());
        cancel.addActionListener(e -> dispose());

        // The file on the left, what closes the window on the right.
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.add(buttons(FlowLayout.LEFT, open, save), BorderLayout.WEST);
        buttons.add(buttons(FlowLayout.RIGHT, cancel, review), BorderLayout.EAST);
        status.setBorder(BorderFactory.createEmptyBorder(4, 6, 0, 6));
        JPanel south = new JPanel(new BorderLayout());
        south.add(status, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.SOUTH);

        JLabel target = new JLabel("Changes for: " + ontologyName);
        target.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        JPanel content = new JPanel(new BorderLayout());
        content.add(target, BorderLayout.NORTH);
        content.add(new JScrollPane(input), BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        input.setText(startText);
        input.setCaretPosition(0);
        textChanged();
        return content;
    }

    private static JPanel buttons(int align, Component... buttons) {
        JPanel row = new JPanel(new FlowLayout(align));
        for (Component button : buttons) {
            row.add(button);
        }
        return row;
    }

    private void textChanged() {
        review.setEnabled(!input.getText().isBlank());
    }

    /** Opens the text in the review tab, which checks it at once, and closes this window. */
    private void review() {
        String text = input.getText();
        // Unsaved edits are not in the file, and Re-check must not replace them with it.
        KgclReviewTab.review(editorKit, text, nameOf(text, startText, startName, file),
                             file != null && KgclFiles.holds(file, text) ? file : null);
        dispose();
    }

    /** What the review tab calls the text: its file, or where it came from if it was not edited. */
    static String nameOf(String text, String startText, String startName, Path file) {
        if (file != null) {
            return file.getFileName().toString();
        }
        return startName != null && text.equals(startText) ? startName : "Edited text";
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
            file = selected.toPath();
            setStatus("Opened " + selected.getName() + ".");
        } catch (IOException e) {
            setStatus("Cannot read " + selected.getName() + ": " + e.getMessage());
        }
    }

    private void save() {
        Path target = chooseSaveTarget(this, file != null ? file.getFileName().toString() : "changes.kgcl");
        if (target == null) {
            return;
        }
        try {
            KgclFiles.write(target, input.getText());
            file = target;
            setStatus("Saved " + target.getFileName() + ".");
        } catch (IOException e) {
            setStatus("Cannot save " + target.getFileName() + ": " + e.getMessage());
        }
    }

    /**
     * Asks for a file to save KGCL to, suggesting a name in Protégé's last folder; asks before
     * overwriting, except on macOS, whose native dialog asks itself. Null when the user cancels.
     */
    static Path chooseSaveTarget(Component parent, String suggestedName) {
        File target = UIUtil.saveFile(parent, "Save KGCL", "KGCL", Collections.emptySet(), suggestedName);
        if (target == null) {
            return null;
        }
        if (!OSUtils.isOSX() && target.exists()
            && JOptionPane.showConfirmDialog(parent, target.getName() + " exists. Replace it?", "Save KGCL",
                                             JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return null;
        }
        return target.toPath();
    }

    /** One line, so the window never grows; a long message is cut off, with the whole text as a tooltip. */
    private void setStatus(String text) {
        status.setText(text);
        status.setToolTipText(text);
    }
}
