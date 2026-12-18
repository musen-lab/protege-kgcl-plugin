package edu.stanford.protege.kgcl;

import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLEntity;

import javax.swing.JLabel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.IntStream;

/**
 * The change list of the review view: one row per item, in input order or sorted by a column,
 * optionally only the items with some statuses or matching a search, and optionally in groups.
 * A row's entity name, summary and search text are worked out the first time they are needed, so
 * a long list opens at once.
 *
 * A group starts with a header row, which has no item and no cell values. Groups are rows of this
 * model rather than a tree, so the table still paints only the rows in view.
 *
 * The columns are {@link ReviewColumn}s: the model adds its own five first, through
 * {@link #addColumn} like any other.
 */
final class ReviewTableModel extends AbstractTableModel {

    /** What the rows are grouped by. */
    enum Grouping {
        NONE, TYPE, STATUS, ENTITY
    }

    static final int LINE = 0;
    static final int STATUS = 1;
    static final int TYPE = 2;
    static final int ENTITY = 3;
    static final int SUMMARY = 4;
    /** The sort column for input order, which is also the order the changes would be applied in. */
    static final int INPUT_ORDER = -1;
    // Worked out once per change class, not once per comparison while sorting.
    private static final Map<Class<?>, String> TYPE_NAMES = new ConcurrentHashMap<>();
    private static final String OBO = "http://purl.obolibrary.org/obo/";

    private ReviewSession session;
    // By item index, not by row.
    private String[] entityNames = new String[0];
    private String[] summaries = new String[0];
    private String[] searchTexts = new String[0];
    private Function<IRI, String> names = IRI::toQuotedString;
    // The item index shown in each row; -1 - h for the header of groups.get(h).
    private int[] rows = new int[0];
    private final List<Group> groups = new ArrayList<>();
    private Grouping grouping = Grouping.NONE;
    // By key, so a group stays collapsed in a new session or another sort.
    private final Set<String> collapsed = new HashSet<>();
    private int sortColumn = INPUT_ORDER;
    private boolean ascending = true;
    private Set<ReviewItem.Status> shown = EnumSet.allOf(ReviewItem.Status.class);
    private String[] words = new String[0];
    private final List<ReviewColumn> columns = new ArrayList<>();

    ReviewTableModel() {
        addColumn(column("Line", Integer.class, ReviewItem::getLine, "888,888", centred(),
                         Comparator.comparingInt(ReviewItem::getLine)));
        // Statuses in the order of ReviewItem.Status, so descending puts the problems first.
        addColumn(column("Status", String.class, item -> item.getStatus().toString(), "\u2713 nothing to do  ",
                         new ReviewRenderers.StatusRenderer(), Comparator.comparing(ReviewItem::getStatus)));
        addColumn(column("Type", String.class, ReviewTableModel::typeName, null, null, null));
        addColumn(column("Entity", String.class, this::entityName, null, null, null));
        addColumn(column("Summary", String.class, this::summary, null, null, null));
    }

    /** Adds a column after the others. */
    void addColumn(ReviewColumn column) {
        columns.add(column);
        fireTableStructureChanged();
    }

    List<ReviewColumn> getColumns() {
        return List.copyOf(columns);
    }

    private static ReviewColumn column(String name, Class<?> type, Function<ReviewItem, Object> value, String sample,
                                       TableCellRenderer renderer, Comparator<ReviewItem> order) {
        return new ReviewColumn() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public Class<?> getType() {
                return type;
            }

            @Override
            public Object getValue(ReviewItem item) {
                return value.apply(item);
            }

            @Override
            public String getWidthSample() {
                return sample;
            }

            @Override
            public TableCellRenderer getRenderer() {
                return renderer;
            }

            @Override
            public Comparator<ReviewItem> getComparator() {
                return order == null ? ReviewColumn.super.getComparator() : order;
            }
        };
    }

    // Centred, so a line number does not run into the status next to it.
    private static TableCellRenderer centred() {
        DefaultTableCellRenderer centred = new DefaultTableCellRenderer();
        centred.setHorizontalAlignment(JLabel.CENTER);
        return centred;
    }

    // An item's index in its session, for the caches below.
    private static int indexOf(ReviewItem item) {
        return item.getPosition() - 1;
    }

    private String entityName(ReviewItem item) {
        int index = indexOf(item);
        if (entityNames[index] == null) {
            entityNames[index] = item.getSubject() == null ? "" : names.apply(item.getSubject());
        }
        return entityNames[index];
    }

    private String summary(ReviewItem item) {
        int index = indexOf(item);
        if (summaries[index] == null) {
            summaries[index] = ChangeDescriber.summarize(item, session.getOntology(), names);
        }
        return summaries[index];
    }

    /**
     * Shows a session's items, or none for null, sorted and filtered as before. Names entities
     * with {@code names}.
     */
    void setSession(ReviewSession session, Function<IRI, String> names) {
        this.session = session;
        this.names = names;
        int size = session == null ? 0 : session.getItems().size();
        this.entityNames = new String[size];
        this.summaries = new String[size];
        this.searchTexts = new String[size];
        arrange();
    }

    /** The items' statuses changed (the list was applied): filters, sorts and groups them again. */
    void statusesChanged() {
        arrange();
    }

    ReviewSession getSession() {
        return session;
    }

    /** The item in a row, or null for a group header. */
    ReviewItem getItem(int row) {
        return rows[row] < 0 ? null : item(rows[row]);
    }

    /**
     * The next item row after {@code row} (or the previous one, with a negative step), skipping
     * group headers; -1 when there is none. From -1 (nothing selected), Next gives the first item
     * and Previous the last.
     */
    int stepFrom(int row, int step) {
        int direction = step < 0 ? -1 : 1;
        int next = row < 0 ? (direction > 0 ? 0 : rows.length - 1) : row + direction;
        while (next >= 0 && next < rows.length) {
            if (rows[next] >= 0) {
                return next;
            }
            next += direction;
        }
        return -1;
    }

    /** How many item rows there are: the items Previous and Next go through, so not those in collapsed groups. */
    int getItemCount() {
        int count = 0;
        for (int row : rows) {
            if (row >= 0) {
                count++;
            }
        }
        return count;
    }

    /** The 1-based number of an item row among the item rows; 0 for a group header. */
    int itemNumber(int row) {
        if (rows[row] < 0) {
            return 0;
        }
        int number = 0;
        for (int r = 0; r <= row; r++) {
            if (rows[r] >= 0) {
                number++;
            }
        }
        return number;
    }

    /** The row showing an item, or -1 when it is filtered out or in a collapsed group. */
    int rowOf(ReviewItem item) {
        for (int row = 0; row < rows.length; row++) {
            if (rows[row] >= 0 && item(rows[row]) == item) {
                return row;
            }
        }
        return -1;
    }

    /**
     * Groups the rows, or stops grouping with {@link Grouping#NONE}. Groups come in the order of
     * their first item in the current sort, and every group starts expanded.
     */
    void groupBy(Grouping grouping) {
        this.grouping = grouping;
        collapsed.clear();
        arrange();
    }

    Grouping getGrouping() {
        return grouping;
    }

    boolean isGroupHeader(int row) {
        return rows[row] < 0;
    }

    /** A group header's label, for example "rejected" when grouped by status. */
    String getGroupLabel(int row) {
        return group(row).label;
    }

    /** How many items a group has that pass the filter and the search, shown or collapsed. */
    int getGroupSize(int row) {
        return group(row).size;
    }

    boolean isCollapsed(int row) {
        return collapsed.contains(group(row).key);
    }

    /** Collapses an expanded group, or expands a collapsed one. */
    void toggleCollapsed(int row) {
        String key = group(row).key;
        if (!collapsed.remove(key)) {
            collapsed.add(key);
        }
        arrange();
    }

    private Group group(int row) {
        if (rows[row] >= 0) {
            throw new IllegalArgumentException("Row " + row + " is not a group header");
        }
        return groups.get(-1 - rows[row]);
    }

    /**
     * Sorts the rows by a column's {@link ReviewColumn#getComparator}, or back to input order with
     * {@link #INPUT_ORDER}. Rows with the same value keep their input order, whichever the direction.
     */
    void sortBy(int column, boolean ascending) {
        this.sortColumn = column;
        this.ascending = ascending;
        arrange();
    }

    int getSortColumn() {
        return sortColumn;
    }

    boolean isAscending() {
        return ascending;
    }

    /** Shows only the items with one of these statuses. */
    void showStatuses(Collection<ReviewItem.Status> statuses) {
        this.shown = statuses.isEmpty() ? EnumSet.noneOf(ReviewItem.Status.class) : EnumSet.copyOf(statuses);
        arrange();
    }

    Set<ReviewItem.Status> getShownStatuses() {
        return EnumSet.copyOf(shown);
    }

    /**
     * Shows only the items that contain every word of the search, ignoring case, in their KGCL
     * text or in the names, IRIs and IDs ({@code GO_0008150}, {@code GO:0008150}) of the entities
     * they are about or use. Blank shows all.
     */
    void search(String search) {
        String trimmed = search.trim().toLowerCase(Locale.ROOT);
        this.words = trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
        arrange();
    }

    private boolean matches(int index) {
        if (!shown.contains(item(index).getStatus())) {
            return false;
        }
        if (words.length == 0) {
            return true;
        }
        String text = searchText(index);
        for (String word : words) {
            if (!text.contains(word)) {
                return false;
            }
        }
        return true;
    }

    private String searchText(int index) {
        if (searchTexts[index] == null) {
            ReviewItem item = item(index);
            StringBuilder text = new StringBuilder(item.getText());
            if (item.getSubject() != null) {
                appendEntity(text, item.getSubject());
            }
            for (OWLEntity entity : item.getEntities()) {
                appendEntity(text, entity.getIRI());
            }
            searchTexts[index] = text.toString().toLowerCase(Locale.ROOT);
        }
        return searchTexts[index];
    }

    // One entity per line, so that a word cannot match across two of them.
    private void appendEntity(StringBuilder text, IRI iri) {
        String id = iri.getShortForm();
        text.append('\n').append(names.apply(iri)).append('\n').append(iri).append('\n').append(id);
        if (iri.toString().startsWith(OBO)) {
            text.append('\n').append(id.replaceFirst("_", ":"));
        }
    }

    private void arrange() {
        Integer[] indexes = IntStream.range(0, entityNames.length).filter(this::matches).boxed()
                                     .toArray(Integer[]::new);
        if (sortColumn != INPUT_ORDER) {
            Comparator<Integer> byValue = comparator(sortColumn);
            // Arrays.sort is stable for objects, so equal values stay in input order.
            Arrays.sort(indexes, ascending ? byValue : byValue.reversed());
        }
        groups.clear();
        if (grouping == Grouping.NONE) {
            rows = Arrays.stream(indexes).mapToInt(Integer::intValue).toArray();
        } else {
            Map<String, List<Integer>> byKey = new LinkedHashMap<>();
            for (Integer index : indexes) {
                byKey.computeIfAbsent(groupKey(index), key -> new ArrayList<>()).add(index);
            }
            List<Integer> grouped = new ArrayList<>();
            byKey.forEach((key, members) -> {
                grouped.add(-1 - groups.size());
                groups.add(new Group(key, groupLabel(members.get(0)), members.size()));
                if (!collapsed.contains(key)) {
                    grouped.addAll(members);
                }
            });
            rows = grouped.stream().mapToInt(Integer::intValue).toArray();
        }
        fireTableDataChanged();
    }

    // Entities by IRI, since two of them can have the same name; the rest by label.
    private String groupKey(int index) {
        if (grouping == Grouping.ENTITY) {
            IRI subject = item(index).getSubject();
            return subject == null ? "" : subject.toString();
        }
        return groupLabel(index);
    }

    private String groupLabel(int index) {
        switch (grouping) {
            case TYPE:
                String type = typeName(item(index));
                return type.isEmpty() ? "(syntax error)" : type;
            case STATUS:
                return item(index).getStatus().toString();
            default:
                String entity = (String) value(index, ENTITY);
                return entity.isEmpty() ? "(no entity)" : entity;
        }
    }

    private Comparator<Integer> comparator(int column) {
        Comparator<ReviewItem> order = columns.get(column).getComparator();
        return (a, b) -> order.compare(item(a), item(b));
    }

    private ReviewItem item(int index) {
        return session.getItems().get(index);
    }

    @Override
    public int getRowCount() {
        return rows.length;
    }

    @Override
    public int getColumnCount() {
        return columns.size();
    }

    @Override
    public String getColumnName(int column) {
        return columns.get(column).getName();
    }

    @Override
    public Class<?> getColumnClass(int column) {
        return columns.get(column).getType();
    }

    @Override
    public Object getValueAt(int row, int column) {
        return rows[row] < 0 ? null : value(rows[row], column);
    }

    private Object value(int index, int column) {
        return columns.get(column).getValue(item(index));
    }

    /** The change type in words, for example "node rename" for NodeRename; empty for a syntax error. */
    static String typeName(ReviewItem item) {
        if (item.getChangeType() == null) {
            return "";
        }
        return TYPE_NAMES.computeIfAbsent(item.getChangeType(), type -> type.getSimpleName()
                .replaceAll("(?<=[a-z])(?=[A-Z])", " ").toLowerCase());
    }

    private static final class Group {
        final String key;
        final String label;
        final int size;

        Group(String key, String label, int size) {
            this.key = key;
            this.label = label;
            this.size = size;
        }
    }
}
