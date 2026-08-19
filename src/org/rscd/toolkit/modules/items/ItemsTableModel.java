package org.rscd.toolkit.modules.items;

import java.util.ArrayList;
import java.util.List;
import javax.swing.table.AbstractTableModel;
import org.rscd.toolkit.io.defs.ItemDef;

/*
 * Filtered id+name view over the live ItemDef[] array. No Swing dependency
 * beyond AbstractTableModel itself, so this is exercised directly by the
 * headless smoke test.
 *
 * The filter re-scans all 1291 items on every keystroke rather than indexing
 * anything -- that is cheap enough not to be worth the bookkeeping.
 */
public class ItemsTableModel extends AbstractTableModel {

   private static final String[] COLUMNS = { "ID", "Name" };

   private ItemDef[] items = new ItemDef[0];
   private final List<Integer> visible = new ArrayList<Integer>();
   private String filter = "";

   public void setItems(ItemDef[] items) {
      this.items = items;
      applyFilter();
   }

   /** Matches a substring of the id (as text) or a case-insensitive substring of the name. */
   public void setFilter(String filter) {
      this.filter = filter == null ? "" : filter.trim().toLowerCase();
      applyFilter();
   }

   private void applyFilter() {
      visible.clear();
      for (int i = 0; i < items.length; i++) {
         if (matches(i)) {
            visible.add(Integer.valueOf(i));
         }
      }
      fireTableDataChanged();
   }

   private boolean matches(int id) {
      if (filter.length() == 0) {
         return true;
      }
      if (String.valueOf(id).contains(filter)) {
         return true;
      }
      String name = items[id].name;
      return name != null && name.toLowerCase().contains(filter);
   }

   /** Item id shown at a visible row, for wiring table selection to the detail pane. */
   public int idAt(int row) {
      return visible.get(row).intValue();
   }

   /** Visible row for an id under the current filter, or -1 if the filter hides it. */
   public int rowForId(int id) {
      return visible.indexOf(Integer.valueOf(id));
   }

   /** Repaint one row after an out-of-band edit (e.g. the detail pane changed its name). */
   public void refreshRowAt(int row) {
      fireTableRowsUpdated(row, row);
   }

   public int getRowCount() {
      return visible.size();
   }

   public int getColumnCount() {
      return COLUMNS.length;
   }

   public String getColumnName(int column) {
      return COLUMNS[column];
   }

   public Object getValueAt(int row, int column) {
      int id = idAt(row);
      return column == 0 ? (Object) Integer.valueOf(id) : items[id].name;
   }
}
