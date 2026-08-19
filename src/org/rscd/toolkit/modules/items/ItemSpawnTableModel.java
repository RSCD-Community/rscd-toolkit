package org.rscd.toolkit.modules.items;

import java.util.ArrayList;
import java.util.List;
import javax.swing.table.AbstractTableModel;
import org.rscd.toolkit.io.defs.ItemLoc;

/*
 * The ground-item spawns for one item id, filtered live out of the full
 * ItemLoc list -- same shape as npcs.SpawnTableModel, minus the wander box
 * (a ground item doesn't move) and with "Amount" in place of it. ItemLoc.xml
 * is a plain list, not indexed by id, so deleting a spawn is List.remove of
 * that one object and nothing else shifts.
 */
public class ItemSpawnTableModel extends AbstractTableModel {

   private static final String[] COLUMNS = { "X", "Y", "Amount", "Respawn time" };
   private static final int COL_X = 0;
   private static final int COL_Y = 1;
   private static final int COL_AMOUNT = 2;
   private static final int COL_RESPAWN = 3;

   /** The full, shared ItemLoc list loaded by the module -- add/remove touch this directly. */
   private final List<ItemLoc> all;
   private final List<ItemLoc> visible = new ArrayList<ItemLoc>();
   private int itemId = -1;

   public ItemSpawnTableModel(List<ItemLoc> all) {
      this.all = all;
   }

   public void setItemId(int id) {
      this.itemId = id;
      visible.clear();
      for (ItemLoc loc : all) {
         if (loc.id == id) {
            visible.add(loc);
         }
      }
      fireTableDataChanged();
   }

   public ItemLoc rowAt(int row) {
      return visible.get(row);
   }

   /**
    * Add a spawn for the current item id. If template is non-null (the
    * caller's selected row, or failing that this item's first existing
    * spawn) amount/respawnTime start as a copy of it; otherwise amount
    * defaults to 1 and respawnTime to 0, a deliberately obvious "edit me"
    * default rather than a guess.
    */
   public void addSpawn(ItemLoc template) {
      ItemLoc fresh = template != null
         ? new ItemLoc(itemId, template.x, template.y, template.amount, template.respawnTime)
         : new ItemLoc(itemId, 0, 0, 1, 0);
      all.add(fresh);
      visible.add(fresh);
      int row = visible.size() - 1;
      fireTableRowsInserted(row, row);
   }

   public void removeSpawn(int row) {
      ItemLoc loc = visible.remove(row);
      all.remove(loc); // reference removal -- safe, see class comment
      fireTableRowsDeleted(row, row);
   }

   public int getRowCount() {
      return visible.size();
   }

   public int getColumnCount() {
      return COLUMNS.length;
   }

   public String getColumnName(int c) {
      return COLUMNS[c];
   }

   public Class<?> getColumnClass(int c) {
      return Integer.class;
   }

   public boolean isCellEditable(int row, int col) {
      return true;
   }

   public Object getValueAt(int row, int col) {
      ItemLoc loc = visible.get(row);
      switch (col) {
         case COL_X:
            return Integer.valueOf(loc.x);
         case COL_Y:
            return Integer.valueOf(loc.y);
         case COL_AMOUNT:
            return Integer.valueOf(loc.amount);
         case COL_RESPAWN:
            return Integer.valueOf(loc.respawnTime);
         default:
            return null;
      }
   }

   public void setValueAt(Object value, int row, int col) {
      if (!(value instanceof Integer)) {
         return;
      }
      ItemLoc loc = visible.get(row);
      int v = ((Integer) value).intValue();
      switch (col) {
         case COL_X:
            loc.x = v;
            break;
         case COL_Y:
            loc.y = v;
            break;
         case COL_AMOUNT:
            loc.amount = v;
            break;
         case COL_RESPAWN:
            loc.respawnTime = v;
            break;
         default:
            return;
      }
      fireTableRowsUpdated(row, row);
   }
}
