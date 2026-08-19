package org.rscd.toolkit.modules.items;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.table.AbstractTableModel;

/*
 * Small editable table over one ItemWieldableDef.requiredStats (stat id ->
 * level). Backed by its own ordered list rather than editing the HashMap in
 * place -- HashMap iteration order is not stable, and rows would jump around
 * as the user edits. The map is rebuilt wholesale from the rows on demand
 * (toMap()), which the panel calls right before assigning it back to the
 * live def.
 */
public class RequiredStatsTableModel extends AbstractTableModel {

   private static final String[] COLUMNS = { "Stat", "Level" };

   private final List<int[]> rows = new ArrayList<int[]>(); // {statId, level}

   public void load(Map<Integer, Integer> stats) {
      rows.clear();
      if (stats != null) {
         List<Integer> ids = new ArrayList<Integer>(stats.keySet());
         Collections.sort(ids);
         for (Integer id : ids) {
            rows.add(new int[] { id.intValue(), stats.get(id).intValue() });
         }
      }
      fireTableDataChanged();
   }

   public void addRow(int statId, int level) {
      // A stat already present is edited, not duplicated -- two rows for the
      // same id would just mean whichever toMap() writes last wins silently.
      for (int[] row : rows) {
         if (row[0] == statId) {
            row[1] = level;
            fireTableDataChanged();
            return;
         }
      }
      rows.add(new int[] { statId, level });
      fireTableRowsInserted(rows.size() - 1, rows.size() - 1);
   }

   public void removeRow(int row) {
      rows.remove(row);
      fireTableRowsDeleted(row, row);
   }

   public boolean isEmpty() {
      return rows.isEmpty();
   }

   /** Fresh HashMap built from the current rows -- call right before saving. */
   public HashMap<Integer, Integer> toMap() {
      HashMap<Integer, Integer> out = new HashMap<Integer, Integer>();
      for (int[] row : rows) {
         out.put(Integer.valueOf(row[0]), Integer.valueOf(row[1]));
      }
      return out;
   }

   public int getRowCount() {
      return rows.size();
   }

   public int getColumnCount() {
      return COLUMNS.length;
   }

   public String getColumnName(int column) {
      return COLUMNS[column];
   }

   public boolean isCellEditable(int row, int column) {
      return column == 1; // stat id is fixed once added; use Remove+Add to change it
   }

   public Object getValueAt(int row, int column) {
      int[] r = rows.get(row);
      return column == 0 ? RscStats.name(r[0]) + " (" + r[0] + ")" : (Object) Integer.valueOf(r[1]);
   }

   public void setValueAt(Object value, int row, int column) {
      if (column != 1) {
         return;
      }
      try {
         rows.get(row)[1] = Integer.parseInt(value.toString().trim());
      } catch (NumberFormatException ignored) {
         // leave the level unchanged on unparsable input rather than zeroing it
      }
      fireTableCellUpdated(row, column);
   }
}
