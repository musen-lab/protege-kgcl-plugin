package edu.stanford.protege.kgcl;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.text.NumberFormat;
import java.util.EnumMap;
import java.util.Map;

/**
 * How the review list draws its cells: a status with an icon as well as its text, and a group
 * header across the whole row. Both read only what the model has worked out; neither calls the
 * OWL API.
 */
final class ReviewRenderers {

    private ReviewRenderers() {
    }

    /** One icon per status, each a different shape, so the status does not rest on color alone. */
    static final Map<ReviewItem.Status, Icon> STATUS_ICONS = new EnumMap<>(ReviewItem.Status.class);

    static {
        // The tick is for what has been done, not for what will be.
        STATUS_ICONS.put(ReviewItem.Status.WILL_APPLY, new GlyphIcon("→", new Color(0x1A5FB4)));
        STATUS_ICONS.put(ReviewItem.Status.APPLIED, new GlyphIcon("✓", new Color(0x2E7D32)));
        STATUS_ICONS.put(ReviewItem.Status.ALREADY_TRUE, new GlyphIcon("=", Color.GRAY));
        STATUS_ICONS.put(ReviewItem.Status.ALREADY_EXISTS, new GlyphIcon("≡", Color.GRAY));
        STATUS_ICONS.put(ReviewItem.Status.NOTHING_TO_DO, new GlyphIcon("–", Color.GRAY));
        STATUS_ICONS.put(ReviewItem.Status.REJECTED, new GlyphIcon("✕", new Color(0xC62828)));
        STATUS_ICONS.put(ReviewItem.Status.SYNTAX_ERROR, new GlyphIcon("!", new Color(0xC62828)));
    }

    /** The status column: the status's icon, then its text. */
    static final class StatusRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            ReviewItem item = ((ReviewTableModel) table.getModel()).getItem(row);
            setIcon(item == null ? null : STATUS_ICONS.get(item.getStatus()));
            return this;
        }
    }

    /**
     * A group header row: a disclosure triangle, the label and the count, in bold on a shaded
     * background. The text is painted once across the row: each cell draws it shifted left by the
     * cell's own x, and clips it to itself.
     */
    static final class GroupHeaderRenderer extends JComponent implements TableCellRenderer {
        private final NumberFormat numbers = NumberFormat.getIntegerInstance();
        private String text = "";
        private int offset;
        private boolean selected;
        private JTable table;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            ReviewTableModel model = (ReviewTableModel) table.getModel();
            this.table = table;
            this.selected = isSelected;
            this.text = (model.isCollapsed(row) ? "▸  " : "▾  ") + model.getGroupLabel(row) + " ("
                        + numbers.format(model.getGroupSize(row)) + ")";
            this.offset = table.getCellRect(row, column, false).x;
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Object hints = Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
            if (hints instanceof Map) {
                g2.addRenderingHints((Map<?, ?>) hints);
            } else {
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            }
            g2.setColor(selected ? table.getSelectionBackground() : shade());
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.setColor(selected ? table.getSelectionForeground() : table.getForeground());
            Font bold = table.getFont().deriveFont(Font.BOLD);
            g2.setFont(bold);
            FontMetrics metrics = g2.getFontMetrics();
            int baseline = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(text, 6 - offset, baseline);
            g2.dispose();
        }

        // A little darker than the table, in light and dark appearance alike.
        private Color shade() {
            Color background = table.getBackground();
            Color panel = UIManager.getColor("Panel.background");
            if (panel != null && !panel.equals(background)) {
                return panel;
            }
            return new Color(background.getRed() * 15 / 16, background.getGreen() * 15 / 16,
                             background.getBlue() * 15 / 16);
        }
    }

    /** A bold character, centered in a fixed square. */
    static final class GlyphIcon implements Icon {
        private static final int SIZE = 12;
        private final String glyph;
        private final Color color;

        GlyphIcon(String glyph, Color color) {
            this.glyph = glyph;
            this.color = color;
        }

        String getGlyph() {
            return glyph;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setColor(color);
            g2.setFont(c.getFont().deriveFont(Font.BOLD));
            FontMetrics metrics = g2.getFontMetrics();
            int width = metrics.stringWidth(glyph);
            g2.drawString(glyph, x + (SIZE - width) / 2, y + (SIZE - metrics.getHeight()) / 2 + metrics.getAscent());
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }
    }
}
