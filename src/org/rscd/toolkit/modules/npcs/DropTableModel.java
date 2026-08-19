package org.rscd.toolkit.modules.npcs;

import java.util.ArrayList;
import java.util.List;
import javax.swing.table.AbstractTableModel;
import org.rscd.toolkit.io.defs.ItemDef;
import org.rscd.toolkit.io.defs.ItemDropDef;
import org.rscd.toolkit.io.defs.NPCDef;

/*
 * One NPC's drop table. The semantics are read out of Npc.die() (rscd-server
 * model/Npc.java, around the "ItemDropDef[] drops = this.def.getDrops()" block)
 * and RareDropTable.java, not guessed from the field names:
 *
 *   - weight == 0 is a GUARANTEED drop. Npc.die() registers it unconditionally,
 *     before the weighted roll even runs, and it never contributes to anyone
 *     else's odds (bones is the weight-0 row on almost every table).
 *   - id == -2 is the Rare Drop Table sentinel. Winning that weighted slice
 *     calls RareDropTable.roll() instead of dropping an item of its own --
 *     -2 is never an item id and must never be looked up in ItemDef.
 *   - any other negative id (id == -1, e.g.) is an explicit "drop nothing"
 *     outcome that still occupies a weighted slice -- the only way to write
 *     down a specific miss chance (Man's documented 25%) without inflating
 *     every other row's rarity by padding the total.
 *   - DataConversions.random(0, total) is inclusive at both ends, so even with
 *     no negative rows at all there is one more possible roll (hit == total)
 *     than the rows cover -- an implicit miss with probability 1/(total+1).
 *     Shown here as a synthetic trailing row so an operator can see the true
 *     miss rate; it is not a real drops[] entry, so it is never editable and
 *     never written back.
 */
public class DropTableModel extends AbstractTableModel {

   public static final int RARE_DROP_TABLE = -2;

   private static final String[] COLUMNS = { "Item Id", "Item Name", "Amount", "Weight", "Chance" };
   private static final int COL_ID = 0;
   private static final int COL_NAME = 1;
   private static final int COL_AMOUNT = 2;
   private static final int COL_WEIGHT = 3;
   private static final int COL_CHANCE = 4;

   private ItemDef[] items = new ItemDef[0];
   private NPCDef npc;
   private final List<ItemDropDef> rows = new ArrayList<ItemDropDef>();

   /** For read-only name resolution; never mutated by this module. */
   public void setItems(ItemDef[] items) {
      this.items = items;
   }

   /** Load npc's drop table (or clear the table if npc is null). */
   public void setNpc(NPCDef npc) {
      this.npc = npc;
      rows.clear();
      if (npc != null && npc.drops != null) {
         for (ItemDropDef d : npc.drops) {
            rows.add(d);
         }
      }
      fireTableDataChanged();
   }

   public boolean isImplicitRow(int row) {
      return row >= rows.size();
   }

   /** True for the two sentinel outcomes and the synthetic implicit-miss row -- for renderer styling. */
   public boolean isSpecialRow(int row) {
      if (isImplicitRow(row)) {
         return true;
      }
      int id = rows.get(row).id;
      return id < 0;
   }

   private int totalWeight() {
      int total = 0;
      for (ItemDropDef d : rows) {
         total += d.weight;
      }
      return total;
   }

   public int getRowCount() {
      // The implicit miss only exists once there is a weighted pool to roll against --
      // an all-guaranteed table (every row weight 0) never runs the roll at all.
      return rows.size() + (totalWeight() > 0 ? 1 : 0);
   }

   public int getColumnCount() {
      return COLUMNS.length;
   }

   public String getColumnName(int c) {
      return COLUMNS[c];
   }

   public Class<?> getColumnClass(int c) {
      return c == COL_NAME || c == COL_CHANCE ? String.class : Integer.class;
   }

   public boolean isCellEditable(int row, int col) {
      return !isImplicitRow(row) && col != COL_NAME && col != COL_CHANCE;
   }

   public Object getValueAt(int row, int col) {
      if (isImplicitRow(row)) {
         if (col == COL_NAME) {
            return "« implicit miss »";
         }
         if (col == COL_CHANCE) {
            return pct(1, totalWeight() + 1);
         }
         return null;
      }
      ItemDropDef d = rows.get(row);
      switch (col) {
         case COL_ID:
            return Integer.valueOf(d.id);
         case COL_NAME:
            return nameFor(d);
         case COL_AMOUNT:
            return Integer.valueOf(d.amount);
         case COL_WEIGHT:
            return Integer.valueOf(d.weight);
         case COL_CHANCE:
            return chanceFor(d);
         default:
            return null;
      }
   }

   private String nameFor(ItemDropDef d) {
      String suffix = d.weight == 0 ? " (always)" : "";
      if (d.id == RARE_DROP_TABLE) {
         return "« rare drop table »" + suffix;
      }
      if (d.id < 0) {
         return "« nothing »" + suffix;
      }
      if (d.id >= 0 && d.id < items.length && items[d.id] != null) {
         String name = items[d.id].name;
         return (name == null ? "unnamed #" + d.id : name) + suffix;
      }
      return "unknown #" + d.id + suffix;
   }

   private String chanceFor(ItemDropDef d) {
      if (d.weight == 0) {
         return "always";
      }
      return pct(d.weight, totalWeight());
   }

   private static String pct(int numerator, int denominator) {
      if (denominator <= 0) {
         return "n/a";
      }
      double p = 100.0 * numerator / denominator;
      return p < 10 ? String.format("%.2f%%", Double.valueOf(p)) : String.format("%.1f%%", Double.valueOf(p));
   }

   public void setValueAt(Object value, int row, int col) {
      if (isImplicitRow(row) || !(value instanceof Integer)) {
         return;
      }
      ItemDropDef d = rows.get(row);
      int v = ((Integer) value).intValue();
      switch (col) {
         case COL_ID:
            d.id = v;
            break;
         case COL_AMOUNT:
            d.amount = v;
            break;
         case COL_WEIGHT:
            d.weight = v;
            break;
         default:
            return;
      }
      // A weight edit moves every other row's percentage and the implicit
      // miss row too, so repaint the whole table rather than one cell.
      fireTableDataChanged();
   }

   public void addRow(int id, int amount, int weight) {
      ItemDropDef d = new ItemDropDef();
      d.id = id;
      d.amount = amount;
      d.weight = weight;
      rows.add(d);
      syncToNpc();
      fireTableDataChanged();
   }

   public void removeRow(int row) {
      if (isImplicitRow(row)) {
         return;
      }
      rows.remove(row);
      syncToNpc();
      fireTableDataChanged();
   }

   /*
    * npc.drops is a plain array field; in-place edits to an ItemDropDef object
    * stay visible through it automatically, but add/remove change which
    * objects exist at all, so the array has to be rebuilt and reassigned.
    */
   private void syncToNpc() {
      if (npc != null) {
         npc.drops = rows.toArray(new ItemDropDef[rows.size()]);
      }
   }
}
