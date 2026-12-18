package edu.stanford.protege.kgcl;

import org.incenp.obofoundry.kgcl.RejectedChange;
import org.incenp.obofoundry.kgcl.model.Change;
import org.protege.editor.core.ui.util.UIUtil;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.ui.view.AbstractOWLViewComponent;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableColumn;
import javax.swing.table.TableCellRenderer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.RenderingHints;
import java.awt.Graphics2D;
import java.awt.Graphics;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.concurrent.ExecutionException;

/**
 * KGCL Review: opens a change list and shows what each line would do to the active ontology,
 * without applying anything until Apply all. The preview runs in the background.
 *
 * Nothing in the toolbar changes size: its three rows have fixed heights, the counts, the source
 * name, the search field and the grouping fixed widths, and the progress bar, Re-check and an empty
 * space share one slot.
 *
 * The list can be sorted by a click on a column header, filtered by status with the counts' check
 * boxes, searched, and grouped; a click on a group header collapses or expands the group.
 *
 * Previous and Next (or Alt+Up and Alt+Down) step through the lines shown. With Follow in hierarchy
 * on, Protégé selects the entity of the line under review, after a short pause, so the class
 * hierarchy and the views that follow the selection show it as it is now.
 */
public class KgclReviewView extends AbstractOWLViewComponent implements KgclReview {

    private static final Logger logger = LoggerFactory.getLogger(KgclReviewView.class);
    private static final String IDLE = "idle";
    private static final String WORKING = "working";
    private static final String OUT_OF_DATE = "outOfDate";

    private static final String[] GROUPINGS = {"None", "Type", "Status", "Entity"};

    private final ReviewTableModel model = new ReviewTableModel();
    private final TableCellRenderer groupHeader = new ReviewRenderers.GroupHeaderRenderer();
    private final JTable table = new JTable(model) {
        @Override
        public TableCellRenderer getCellRenderer(int row, int column) {
            return model.isGroupHeader(row) ? groupHeader : super.getCellRenderer(row, column);
        }

        /** An empty table says why it is empty, if there is a list. */
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            String why = getRowCount() > 0 ? null : whyEmpty();
            if (why != null) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(getFont());
                g2.setColor(getForeground());
                g2.drawString(why, Math.max(8, (getWidth() - g2.getFontMetrics().stringWidth(why)) / 2),
                              getRowHeight() * 2);
                g2.dispose();
            }
        }
    };
    private ChangeDetailPanel detail;
    private final JLabel source = new JLabel("No change list");
    private final JLabel message = new JLabel("Open a KGCL file, paste KGCL, or write it with Edit….");
    // The counts, and whether their lines are shown. Two pairs of statuses share a box, so the row is
    // no wider for them: a list has lines that will apply or that were applied, never both, and a
    // creation of something that already exists counts as already true.
    private static final List<List<ReviewItem.Status>> COUNTED = List.of(
            List.of(ReviewItem.Status.WILL_APPLY, ReviewItem.Status.APPLIED),
            List.of(ReviewItem.Status.ALREADY_TRUE, ReviewItem.Status.ALREADY_EXISTS),
            List.of(ReviewItem.Status.NOTHING_TO_DO), List.of(ReviewItem.Status.REJECTED),
            List.of(ReviewItem.Status.SYNTAX_ERROR));
    private final Map<List<ReviewItem.Status>, JCheckBox> counts = new LinkedHashMap<>();
    private final JTextField search = new JTextField();
    private final JComboBox<String> groupBy = new JComboBox<>(GROUPINGS);
    private final JLabel position = new JLabel();
    private final JCheckBox followInHierarchy = new JCheckBox("Follow in hierarchy", true);
    private final SelectionFollower follower = new SelectionFollower(this::select);
    private final CardLayout slotCards = new CardLayout();
    private final JPanel slot = new JPanel(slotCards);
    private final JButton recheck = new JButton("Re-check");
    private final JButton applyAll = new JButton("Apply all");
    private final JButton saveRejected = new JButton("Save rejected…");
    private final NumberFormat numbers = NumberFormat.getIntegerInstance();
    private final Runnable onOutOfDate = () -> SwingUtilities.invokeLater(this::showOutOfDate);
    // For other code (KgclReview): its listeners, its toolbar actions, and the data it attaches.
    private final List<Consumer<ReviewItem>> selectionListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<ReviewSession>> sessionListeners = new CopyOnWriteArrayList<>();
    private final JPanel extraActions = row();
    private final Consumer<ReviewItem> onData = this::dataChanged;
    private final DescriptionCache descriptions = new DescriptionCache();

    // The text and source of the list being checked or on show, kept for Re-check.
    private String text;
    private String sourceName;
    // The file the text was read from, for Re-check to read again; null for other sources.
    private Path file;
    // What to say before the result of the check, or "".
    private String note = "";
    private boolean checkFailed;
    // Those of the list on show, to go back to when a check is cancelled.
    private String shownText;
    private String shownSource;
    private Path shownFile;
    private SwingWorker<ReviewSession, Void> worker;
    // The running preview's session, to close if it is cancelled after all.
    private SessionHandoff handoff;

    @Override
    protected void initialiseOWLView() {
        setLayout(new BorderLayout());
        add(toolbar(), BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        // A group header is drawn across its row, so no line or gap between the cells.
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, table.getIntercellSpacing().height));
        table.setRowSorter(new ReviewRowSorter(model, this::rearrange));
        // "n of N" changes with the rows (filter, search, collapse) as well as with the selection.
        model.addTableModelListener(e -> showPosition());
        configureColumns();
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (row >= 0 && model.isGroupHeader(row)) {
                    // The header stays where it is; only the rows below it come or go.
                    model.toggleCollapsed(row);
                    table.setRowSelectionInterval(row, row);
                }
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showDetail();
            }
        });
        detail = new ChangeDetailPanel(new ChangeDetailHtml(this::name, getOWLModelManager()::getRendering),
                                       table.getFont(), this::select);

        // The scroll bar is always there, so the columns do not shift when a long list arrives.
        JScrollPane list = new JScrollPane(table, JScrollPane.VERTICAL_SCROLLBAR_ALWAYS,
                                           JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, list, detail);
        split.setResizeWeight(0.6);
        add(split, BorderLayout.CENTER);
        showCounts(null);
        showPosition();
        KgclReviews.opened(getOWLEditorKit(), this);
    }

    /**
     * Gives each column its renderer, and a fixed width when it has a width sample; the others
     * share the rest. Needed again whenever a column is added, since the table then makes new ones.
     */
    private void configureColumns() {
        List<ReviewColumn> columns = model.getColumns();
        for (int i = 0; i < columns.size(); i++) {
            ReviewColumn column = columns.get(i);
            TableColumn tableColumn = table.getColumnModel().getColumn(i);
            if (column.getWidthSample() != null) {
                int width = table.getFontMetrics(table.getFont()).stringWidth(column.getWidthSample()) + 12;
                tableColumn.setMinWidth(width);
                tableColumn.setMaxWidth(width);
            }
            if (column.getRenderer() != null) {
                tableColumn.setCellRenderer(column.getRenderer());
            }
        }
    }

    private JComponent toolbar() {
        JButton open = new JButton("Open…");
        JButton paste = new JButton("Paste");
        JButton edit = new JButton("Edit…");
        open.addActionListener(e -> open());
        paste.addActionListener(e -> paste());
        edit.addActionListener(e -> edit());
        applyAll.addActionListener(e -> applyAll());
        applyAll.setEnabled(false);

        JProgressBar progress = new JProgressBar();
        progress.setIndeterminate(true);
        progress.setPreferredSize(new Dimension(90, progress.getPreferredSize().height));
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> cancel());
        // Always there, like Apply all, and off when there is nothing new to check.
        recheck.addActionListener(e -> recheck());
        recheck.setEnabled(false);
        slot.add(new JPanel(), IDLE);
        slot.add(row(progress, cancel), WORKING);
        slot.add(row(new JLabel("The ontology changed.")), OUT_OF_DATE);
        fixWidth(slot, slot.getPreferredSize().width);

        fixWidth(source, 180);
        // Four rows, so the view fits beside the class hierarchy: actions, counts, the message, then
        // search and grouping. The message has its own: after the counts it was pushed out of sight.
        JPanel actions = row(open, paste, edit, Box.createHorizontalStrut(8), source, Box.createHorizontalStrut(8),
                             slot, recheck, applyAll, extraActions, Box.createHorizontalGlue());
        JPanel status = row();
        for (List<ReviewItem.Status> st : COUNTED) {
            // Sized for the largest count, so nothing shifts as numbers change. Unticked hides the status's
            // lines. The first status of a pair has the longer name ("will apply", not "applied").
            JCheckBox count = new JCheckBox(countLabel(st.get(0), 888_888), true);
            fixWidth(count, count.getPreferredSize().width + 12);
            count.addActionListener(e -> rearrange(() -> model.showStatuses(shownStatuses())));
            counts.put(st, count);
            status.add(count);
        }
        counts.get(COUNTED.get(1)).setToolTipText("Also creations of entities that already exist");
        status.add(Box.createHorizontalGlue());
        JPanel bar = new JPanel();
        bar.setLayout(new BoxLayout(bar, BoxLayout.Y_AXIS));
        bar.setBorder(BorderFactory.createEmptyBorder(2, 4, 4, 4));
        bar.add(fixHeight(actions));
        bar.add(fixHeight(status));
        message.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        JPanel messageRow = new JPanel(new BorderLayout());   // the whole width, cut with "…" only beyond it
        messageRow.add(message);
        // Next to the message that says how many were rejected; always there, off when none were.
        saveRejected.setToolTipText("Save the rejected lines, each with its reason, to fix and apply later");
        saveRejected.addActionListener(e -> saveRejected());
        saveRejected.setEnabled(false);
        messageRow.add(saveRejected, BorderLayout.EAST);
        bar.add(fixHeight(messageRow));
        bar.add(fixHeight(arrange()));
        return bar;
    }

    private JPanel arrange() {
        fixWidth(search, 220);
        search.setToolTipText("Lines whose KGCL, or whose entities' names, IRIs or IDs, contain every word");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                searched();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                searched();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                searched();
            }
        });
        fixWidth(groupBy, groupBy.getPreferredSize().width);
        groupBy.addActionListener(e -> rearrange(
                () -> model.groupBy(ReviewTableModel.Grouping.values()[groupBy.getSelectedIndex()])));
        JButton previous = new JButton("Previous");
        JButton next = new JButton("Next");
        previous.setToolTipText("The line above (Alt+Up)");
        next.setToolTipText("The line below (Alt+Down)");
        previous.addActionListener(e -> step(-1));
        next.addActionListener(e -> step(1));
        bindKey("UP", "kgclPrevious", () -> step(-1));
        bindKey("DOWN", "kgclNext", () -> step(1));
        // Sized for the largest numbers, so the row does not shift as they change.
        position.setText("888,888 of 888,888");
        fixWidth(position, position.getPreferredSize().width + 8);
        position.setHorizontalAlignment(JLabel.CENTER);
        followInHierarchy.setToolTipText("Select the entity of the line under review in Protégé");
        followInHierarchy.addActionListener(e -> {
            follower.setOn(followInHierarchy.isSelected());
            if (followInHierarchy.isSelected()) {
                followSelected();
            }
        });
        return row(new JLabel("Search "), search, Box.createHorizontalStrut(12), new JLabel("Group by "), groupBy,
                   Box.createHorizontalStrut(12), previous, position, next, Box.createHorizontalStrut(8),
                   followInHierarchy, Box.createHorizontalGlue());
    }

    /** Binds Alt (Option) with a key; on macOS, Java reports Option as Alt and AltGraph, so both. */
    private void bindKey(String key, String name, Runnable action) {
        AbstractAction run = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        };
        // On the table too, whose own key bindings come before the view's while it has the focus.
        for (JComponent c : new JComponent[]{this, table}) {
            for (String modifiers : new String[]{"alt ", "alt altGraph "}) {
                c.getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(modifiers + key), name);
            }
            c.getActionMap().put(name, run);
        }
    }

    /** Selects the next (or, with -1, the previous) line shown, skipping group headers. */
    private void step(int direction) {
        int row = model.stepFrom(table.getSelectedRow(), direction);
        if (row >= 0) {
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 0, true));
        }
    }

    private void showPosition() {
        int row = table.getSelectedRow();
        int number = row < 0 || row >= model.getRowCount() ? 0 : model.itemNumber(row);
        int count = model.getItemCount();
        // No list yet: nothing to count. A space keeps the label's height; its width is fixed.
        position.setText(count == 0 ? " " : (number == 0 ? "\u2013" : numbers.format(number)) + " of "
                         + numbers.format(count));
    }

    private void followSelected() {
        int row = table.getSelectedRow();
        ReviewItem item = row < 0 ? null : model.getItem(row);
        follower.follow(item == null ? null : item.getFollow());
    }

    private void searched() {
        rearrange(() -> model.search(search.getText()));
    }

    private List<ReviewItem.Status> shownStatuses() {
        List<ReviewItem.Status> shown = new ArrayList<>();
        counts.forEach((statuses, box) -> {
            if (box.isSelected()) {
                shown.addAll(statuses);
            }
        });
        return shown;
    }

    /** Re-sorts, filters or groups the list, keeping the selected line selected while it is shown. */
    private void rearrange(Runnable change) {
        int row = table.getSelectedRow();
        ReviewItem selected = row < 0 ? null : model.getItem(row);
        change.run();
        int now = selected == null ? -1 : model.rowOf(selected);
        if (now >= 0) {
            table.setRowSelectionInterval(now, now);
            table.scrollRectToVisible(table.getCellRect(now, 0, true));
        }
    }

    /** Keeps a row at its preferred height, whatever it shows later. */
    private static JPanel fixHeight(JPanel row) {
        int height = row.getPreferredSize().height;
        row.setMinimumSize(new Dimension(0, height));
        row.setPreferredSize(new Dimension(row.getPreferredSize().width, height));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        row.setAlignmentX(LEFT_ALIGNMENT);
        return row;
    }

    private static JPanel row(Component... components) {
        JPanel row = new JPanel();
        row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
        for (Component c : components) {
            row.add(c);
        }
        return row;
    }

    private static void fixWidth(JComponent c, int width) {
        Dimension size = new Dimension(width, c.getPreferredSize().height);
        c.setPreferredSize(size);
        c.setMinimumSize(size);
        c.setMaximumSize(size);
    }

    private void open() {
        // Protégé's chooser: the native one on macOS, and Protégé's last folder.
        File file = UIUtil.openFile(this, "Open KGCL", "KGCL", Collections.emptySet());
        if (file == null) {
            return;
        }
        try {
            start(KgclFiles.read(file.toPath()), file.getName(), file.toPath(), "");
            KgclFileChoices.remember(file.toPath());   // offered to agents by list_kgcl_files
        } catch (IOException e) {
            setMessage("Cannot read " + file.getName() + ": " + e.getMessage());
        }
    }

    private void paste() {
        try {
            Object pasted = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            start((String) pasted, "Pasted text", null, "");
        } catch (Exception e) {
            setMessage("The clipboard holds no text.");
        }
    }

    /** Opens the text of the list on show in a window, to change, save, and bring back with Review. */
    private void edit() {
        Frame owner = (Frame) SwingUtilities.getAncestorOfClass(Frame.class, this);
        new EditKgclDialog(owner, getOWLEditorKit(), shownText == null ? "" : shownText, shownSource, shownFile)
                .setVisible(true);
    }

    /** Saves the rejected lines of the list on show, with the reasons, to fix and apply later. */
    private void saveRejected() {
        ReviewSession session = model.getSession();
        if (session == null) {
            return;
        }
        List<RejectedChange> rejected = session.getRejected();
        Path target = EditKgclDialog.chooseSaveTarget(this, shownFile != null ? shownFile.getFileName() + ".rej"
                                                                              : "rejected.kgcl");
        if (target == null) {
            return;
        }
        try {
            KgclFiles.writeRejected(rejected, session.getChangeset().getPrefixManager(), target);
            setMessage("Saved " + rejected.size() + " rejected to " + target.getFileName() + ".");
        } catch (IOException e) {
            setMessage("Cannot save " + target.getFileName() + ": " + e.getMessage());
        }
    }

    private void recheck() {
        if (text != null) {
            Reread latest = reread(file, text);
            start(latest.kgcl(), sourceName, file, latest.note());
        }
    }

    /** What Re-check checks, and what to say about it first. */
    record Reread(String kgcl, String note) {
    }

    /** The file as it is now; without a file, or when it cannot be read, the text already here. */
    static Reread reread(Path file, String text) {
        if (file == null) {
            return new Reread(text, "");
        }
        try {
            return new Reread(KgclFiles.read(file), "");
        } catch (IOException e) {
            return new Reread(text, "Cannot read " + file.getFileName() + " any more, so this is the list as it was. ");
        }
    }

    /**
     * Whether Re-check is on: no check is running, and something may be new. For a list from a
     * file, that is always possible, since nothing watches the file.
     */
    static boolean canRecheck(boolean checking, boolean hasList, boolean fromFile, boolean outOfDate) {
        return !checking && hasList && (fromFile || outOfDate);
    }

    private void showRecheck() {
        ReviewSession session = model.getSession();
        recheck.setEnabled(canRecheck(worker != null, text != null, file != null,
                                      checkFailed || session != null && session.isOutOfDate()));
        recheck.setToolTipText(file == null ? "Check the list again, against the ontology as it is now"
                                            : "Read " + file.getFileName() + " again, and check it against the ontology as it is now");
    }

    /** Previews a list in the background; the current one stays on show until it is done. */
    private void start(String kgcl, String name, Path from, String before) {
        cancel();
        text = kgcl;
        sourceName = name;
        file = from;
        note = before;
        checkFailed = false;
        setSource(name);
        setMessage("Checking…");
        applyAll.setEnabled(false);
        slotCards.show(slot, WORKING);
        OWLModelManager modelManager = getOWLModelManager();
        SessionHandoff startedHandoff = new SessionHandoff();
        SwingWorker<ReviewSession, Void> started = new SwingWorker<ReviewSession, Void>() {
            @Override
            protected ReviewSession doInBackground() {
                // Protégé's current reasoner; only deepen and shallow use it.
                ReviewSession built = ReviewSession.open(kgcl, modelManager.getActiveOntology(),
                                                         modelManager.getReasoner());
                startedHandoff.built(built);
                return built;
            }

            @Override
            protected void done() {
                if (worker == this) {
                    worker = null;
                    finished(this);
                }
            }
        };
        worker = started;
        handoff = startedHandoff;
        showRecheck();
        started.execute();
    }

    private void finished(SwingWorker<ReviewSession, Void> done) {
        showResult(done);
        showRecheck();
    }

    private void showResult(SwingWorker<ReviewSession, Void> done) {
        ReviewSession session;
        try {
            session = done.get();
        } catch (CancellationException | InterruptedException e) {
            slotCards.show(slot, IDLE);
            setMessage("Cancelled.");
            return;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            slotCards.show(slot, IDLE);
            if (cause instanceof CancellationException) {
                setMessage("Cancelled.");
            } else {
                logger.error("KGCL preview failed", cause);
                // Most likely the ontology was edited while it was read.
                setMessage("The check failed (" + cause + "). Try Re-check.");
                checkFailed = true;
            }
            return;
        }
        show(session);
    }

    private String whyEmpty() {
        return model.getSession() == null ? null : whyEmpty(hidden(), !search.getText().isBlank());
    }

    /** How many lines each unticked box hides. */
    private Map<String, Integer> hidden() {
        Map<String, Integer> hidden = new LinkedHashMap<>();
        ReviewSession session = model.getSession();
        counts.forEach((statuses, box) -> {
            int count = session == null ? 0 : statuses.stream().mapToInt(session::getCount).sum();
            if (!box.isSelected() && count > 0) {
                hidden.put(box.getText().replaceFirst(" \\([^(]*\\)$", ""), count);
            }
        });
        return hidden;
    }

    /** @param hidden the lines each unticked box hides, by the box's name */
    static String whyEmpty(Map<String, Integer> hidden, boolean searching) {
        if (searching) {
            return "No line matches the search" + (hidden.isEmpty() ? "." : ", or it is hidden by an unticked box above.");
        }
        int lines = hidden.values().stream().mapToInt(Integer::intValue).sum();
        return hidden.isEmpty() ? null : (lines == 1 ? "1 line is" : NumberFormat.getIntegerInstance().format(lines) + " lines are")
                + " hidden. Tick \u201c" + String.join("\u201d or \u201c", hidden.keySet()) + "\u201d above to see "
                + (lines == 1 ? "it." : "them.");
    }

    /** What an agent can know of this view: the user sees it, the agent does not. On Swing's thread. */
    KgclToolContracts.ReviewState state() {
        return state(model.getSession(), worker != null, sourceName, hidden().values().stream().mapToInt(Integer::intValue).sum());
    }

    static KgclToolContracts.ReviewState state(ReviewSession session, boolean checking, String source, int hidden) {
        if (checking) {
            return new KgclToolContracts.ReviewState("checking", source, 0, 0, 0, 0, 0, "A list is being checked. Call again in a moment.");
        }
        if (session == null) {
            return KgclToolContracts.ReviewState.EMPTY;
        }
        int errors = session.getCount(ReviewItem.Status.REJECTED) + session.getCount(ReviewItem.Status.SYNTAX_ERROR);
        String status = session.isApplied() ? "applied" : session.isOutOfDate() ? "ontology_changed_since" : "waiting";
        String next = switch (status) {
            case "applied" -> "The user has applied this list. A new proposal can follow.";
            case "waiting" -> "The user has not applied this list yet. A new proposal would replace it, so ask them to apply it first, with Apply all.";
            default -> "The ontology changed after this list was checked: check with the query tools whether its changes are in it. "
                    + "If not, the user can click Re-check and then Apply all.";
        };
        return new KgclToolContracts.ReviewState(status, source, session.getItems().size(), session.getCount(ReviewItem.Status.WILL_APPLY),
                session.getCount(ReviewItem.Status.APPLIED), errors, hidden,
                next + (hidden == 0 ? "" : " Some lines are hidden from the user by an unticked box above the table, such as \u201cwill apply\u201d. "
                        + "If they say the review is empty, tell them to tick it."));
    }

    private void show(ReviewSession session) {
        JCheckBox toApply = counts.get(COUNTED.get(0));
        if (!text.equals(shownText) && !toApply.isSelected()) {
            toApply.setSelected(true);   // a new list that hides what it will do looks empty, or done
            model.showStatuses(shownStatuses());
        }
        ReviewSession old = model.getSession();
        if (old != null) {
            old.removeDataListener(onData);
            old.close();
        }
        descriptions.clear();
        model.setSession(session, this::name);
        session.addDataListener(onData);
        shownText = text;
        shownSource = sourceName;
        shownFile = file;
        session.addOutOfDateListener(onOutOfDate);
        showCounts(session);
        detail.clear();
        int errors = session.getCount(ReviewItem.Status.SYNTAX_ERROR);
        setMessage(note + numbers.format(session.getItems().size()) + " lines checked. "
                   + (errors > 0 ? "Fix the syntax errors to apply." : "Nothing is applied yet."));
        if (session.isOutOfDate()) {
            showOutOfDate();
        } else {
            slotCards.show(slot, IDLE);
            applyAll.setEnabled(canApplyAll(session));
        }
        sessionListeners.forEach(listener -> listener.accept(session));
    }

    /** An entity's name as the user has chosen to see names (label, ID, ...). */
    private String name(IRI iri) {
        OWLModelManager modelManager = getOWLModelManager();
        for (OWLEntity entity : modelManager.getOWLEntityFinder().getEntities(iri)) {
            return modelManager.getRendering(entity);
        }
        return modelManager.getRendering(iri);
    }

    private void showOutOfDate() {
        if (worker == null && model.getSession() != null && model.getSession().isOutOfDate()) {
            slotCards.show(slot, OUT_OF_DATE);
            applyAll.setEnabled(false);
            showRecheck();
        }
    }

    private void cancel() {
        if (worker != null) {
            SwingWorker<ReviewSession, Void> running = worker;
            worker = null;
            // A preview past its last check for interruption still finishes; its session is closed then.
            handoff.abandon();
            running.cancel(true);
            // Back to the list on show, if any.
            text = shownText;
            sourceName = shownSource;
            file = shownFile;
            setSource(shownSource == null ? "No change list" : shownSource);
            slotCards.show(slot, IDLE);
            setMessage("Cancelled.");
            applyAll.setEnabled(canApplyAll(model.getSession()));
            showOutOfDate();
            showRecheck();
        }
    }

    /** Whether Apply all is on for a list on show: one is shown, it is up to
     *  date and not applied yet, and it has no syntax errors. */
    static boolean canApplyAll(ReviewSession session) {
        return session != null && !session.isOutOfDate() && !session.isApplied() && session.getChangeset().canApply();
    }

    private void applyAll() {
        ReviewSession session = model.getSession();
        if (!canApplyAll(session)) {
            return;
        }
        applyAll.setEnabled(false);
        try {
            KgclApplier.Outcome outcome = KgclApplier.apply(getOWLModelManager(), session.getChangeset());
            setMessage(outcome.message());
            if (outcome.applied()) {
                showApplied(session);
            }
        } catch (RuntimeException e) {
            logger.error("Applying KGCL changes failed", e);
            setMessage(ChangesetReport.applyFailed(e));
        }
    }

    /** The list stays, its lines marked applied. Any later change, an undo too, offers Re-check as usual. */
    private void showApplied(ReviewSession session) {
        session.markApplied();
        descriptions.clear();
        rearrange(model::statusesChanged);
        showCounts(session);
        showRecheck();
    }

    private void showDetail() {
        int row = table.getSelectedRow();
        ReviewItem item = row < 0 ? null : model.getItem(table.convertRowIndexToModel(row));
        showPosition();
        followSelected();
        if (item == null) {
            // Nothing selected, or a group header.
            detail.clear();
        } else {
            ReviewSession session = model.getSession();
            detail.show(descriptions.get(item, i -> ChangeDescriber.describe(i, session.getOntology(), this::name)));
        }
        selectionListeners.forEach(listener -> listener.accept(item));
    }

    // Other code changed an item's data: redraw its row, and the added detail sections if it is on show.
    private void dataChanged(ReviewItem item) {
        int row = model.rowOf(item);
        if (row >= 0) {
            model.fireTableRowsUpdated(row, row);
        }
        if (item == getSelectedItem()) {
            detail.refreshSections();
        }
    }

    // KgclReview: what other code (accept/reject, the chat panel) can do with this view.

    @Override
    public void open(String kgcl, String sourceName) {
        start(kgcl, sourceName, null, "");
    }

    @Override
    public void open(String kgcl, String sourceName, Path file) {
        start(kgcl, sourceName, file, "");
    }

    @Override
    public void open(List<Change> changes, String sourceName) {
        start(ReviewSession.textOf(changes, getOWLModelManager().getActiveOntology()), sourceName, null, "");
    }

    @Override
    public ReviewSession getSession() {
        return model.getSession();
    }

    @Override
    public ReviewItem getSelectedItem() {
        int row = table.getSelectedRow();
        return row < 0 || row >= model.getRowCount() ? null : model.getItem(row);
    }

    @Override
    public void addSelectionListener(Consumer<ReviewItem> listener) {
        selectionListeners.add(listener);
    }

    @Override
    public void addSessionListener(Consumer<ReviewSession> listener) {
        sessionListeners.add(listener);
    }

    @Override
    public void addColumn(ReviewColumn column) {
        model.addColumn(column);
        configureColumns();
    }

    @Override
    public void addDetailSection(ReviewDetailSection section) {
        detail.addSection(section);
    }

    @Override
    public void addToolbarAction(Action action) {
        extraActions.add(new JButton(action));
        extraActions.revalidate();
    }

    /** Selects an entity in Protégé, as a click on it in any other view does. */
    private void select(IRI iri) {
        for (OWLEntity entity : getOWLModelManager().getOWLEntityFinder().getEntities(iri)) {
            getOWLWorkspace().getOWLSelectionModel().setSelectedEntity(entity);
            return;
        }
        setMessage(name(iri) + " is not in the ontology yet.");
    }

    private void showCounts(ReviewSession session) {
        saveRejected.setEnabled(session != null && session.getCount(ReviewItem.Status.REJECTED) > 0);
        counts.forEach((statuses, box) -> {
            boolean applied = session != null && session.isApplied() && statuses.contains(ReviewItem.Status.APPLIED);
            int count = session == null ? 0 : statuses.stream().mapToInt(session::getCount).sum();
            box.setText(countLabel(applied ? ReviewItem.Status.APPLIED : statuses.get(0), count));
        });
    }

    /** A status check box's text, for example "will apply (4)", as in the group headers. */
    static String countLabel(ReviewItem.Status status, int count) {
        return status + " (" + NumberFormat.getIntegerInstance().format(count) + ")";
    }

    private void setSource(String name) {
        source.setText(name);
        source.setToolTipText(name);
    }

    /** One line; a long message is cut off, with the whole text as a tooltip. */
    private void setMessage(String text) {
        message.setText(text);
        message.setToolTipText(text);
    }

    @Override
    protected void disposeOWLView() {
        KgclReviews.closed(getOWLEditorKit(), this);
        follower.setOn(false);
        cancel();
        ReviewSession session = model.getSession();
        if (session != null) {
            session.close();
        }
    }
}
