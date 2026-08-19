package org.rscd.toolkit.modules.animations;

import java.awt.Color;
import java.awt.Component;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;

/*
 * charColour is a packed RGB int (confirmed against live data: values run
 * from 0 up to 16777215 = 0xFFFFFF, i.e. the low 24 bits, exactly what
 * java.awt.Color(int) reads regardless of sign). Renders as a small filled
 * swatch plus the raw int so the value is still visible/copyable.
 */
class ColourSwatchRenderer extends DefaultTableCellRenderer {

   ColourSwatchRenderer() {
      setHorizontalAlignment(SwingConstants.LEFT);
   }

   public Component getTableCellRendererComponent(JTable table, Object value,
         boolean isSelected, boolean hasFocus, int row, int column) {
      JLabel label = (JLabel) super.getTableCellRendererComponent(
         table, value, isSelected, hasFocus, row, column);
      int rgb = value instanceof Integer ? ((Integer) value).intValue() : 0;
      label.setText(" " + rgb);
      label.setOpaque(true);
      label.setBackground(isSelected ? table.getSelectionBackground() : new Color(rgb));
      label.setForeground(isSelected ? table.getSelectionForeground() : bestTextColour(rgb));
      label.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
      return label;
   }

   /** Plain black-or-white text so the int stays legible against every swatch colour. */
   private static Color bestTextColour(int rgb) {
      int r = (rgb >> 16) & 0xFF;
      int g = (rgb >> 8) & 0xFF;
      int b = rgb & 0xFF;
      double luminance = 0.299 * r + 0.587 * g + 0.114 * b;
      return luminance > 140 ? Color.BLACK : Color.WHITE;
   }
}
