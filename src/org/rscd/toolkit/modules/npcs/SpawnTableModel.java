package org.rscd.toolkit.modules.npcs;

import java.util.ArrayList;
import java.util.List;
import javax.swing.table.AbstractTableModel;
import org.rscd.toolkit.io.defs.NPCLoc;

/*
 * The spawns for one NPC id, filtered live out of the full NpcLoc list. Every
 * NPCLoc carries its own id -- unlike NPCDef, whose id is an implicit array
 * index, NpcLoc.xml.gz is a <linked-list> (confirmed by reading the document
 * itself: "gzip -dc conf/server/locs/NpcLoc.xml.gz | head") and is genuinely
 * unordered: one id can appear any number of times, in no particular order,
 * once per spawn point. That is what makes deleting a spawn safe -- it is
 * List.remove(that one object), and nothing else shifts or gets renumbered.
 */
public class SpawnTableModel extends AbstractTableModel {

   private static final String[] COLUMNS = { "Start X", "Start Y", "Min X", "Max X", "Min Y", "Max Y", "Wander box" };
   private static final int COL_STARTX = 0;
   private static final int COL_STARTY = 1;
   private static final int COL_MINX = 2;
   private static final int COL_MAXX = 3;
   private static final int COL_MINY = 4;
   private static final int COL_MAXY = 5;
   private static final int COL_BOX = 6;

   /** The full, shared NpcLoc list loaded by the module -- add/remove touch this directly. */
   private final List<NPCLoc> all;
   private final List<NPCLoc> visible = new ArrayList<NPCLoc>();
   private int npcId = -1;

   public SpawnTableModel(List<NPCLoc> all) {
      this.all = all;
   }

   public void setNpcId(int id) {
      this.npcId = id;
      visible.clear();
      for (NPCLoc loc : all) {
         if (loc.id == id) {
            visible.add(loc);
         }
      }
      fireTableDataChanged();
   }

   public NPCLoc rowAt(int row) {
      return visible.get(row);
   }

   /**
    * Add a spawn for the current npc id. If template is non-null (the caller's
    * selected row, or failing that this npc's first existing spawn) the new
    * row starts as a copy of it; otherwise it starts as a single-tile box at
    * the origin, which is a deliberately obvious "edit me" default rather than
    * a guess at where this monster belongs.
    */
   public void addSpawn(NPCLoc template) {
      NPCLoc fresh = template != null
         ? new NPCLoc(npcId, template.startX, template.startY, template.minX, template.maxX, template.minY, template.maxY)
         : new NPCLoc(npcId, 0, 0, 0, 0, 0, 0);
      all.add(fresh);
      visible.add(fresh);
      int row = visible.size() - 1;
      fireTableRowsInserted(row, row);
   }

   public void removeSpawn(int row) {
      NPCLoc loc = visible.remove(row);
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
      return c == COL_BOX ? String.class : Integer.class;
   }

   public boolean isCellEditable(int row, int col) {
      return col != COL_BOX;
   }

   public Object getValueAt(int row, int col) {
      NPCLoc loc = visible.get(row);
      switch (col) {
         case COL_STARTX:
            return Integer.valueOf(loc.startX);
         case COL_STARTY:
            return Integer.valueOf(loc.startY);
         case COL_MINX:
            return Integer.valueOf(loc.minX);
         case COL_MAXX:
            return Integer.valueOf(loc.maxX);
         case COL_MINY:
            return Integer.valueOf(loc.minY);
         case COL_MAXY:
            return Integer.valueOf(loc.maxY);
         case COL_BOX:
            // Derived live from the current min/max, never stored -- inclusive
            // tile count in each direction, e.g. minX==maxX is a 1-wide box.
            return (loc.maxX - loc.minX + 1) + "×" + (loc.maxY - loc.minY + 1);
         default:
            return null;
      }
   }

   public void setValueAt(Object value, int row, int col) {
      if (!(value instanceof Integer)) {
         return;
      }
      NPCLoc loc = visible.get(row);
      int v = ((Integer) value).intValue();
      switch (col) {
         case COL_STARTX:
            loc.startX = v;
            break;
         case COL_STARTY:
            loc.startY = v;
            break;
         case COL_MINX:
            loc.minX = v;
            break;
         case COL_MAXX:
            loc.maxX = v;
            break;
         case COL_MINY:
            loc.minY = v;
            break;
         case COL_MAXY:
            loc.maxY = v;
            break;
         default:
            return;
      }
      // Any bound edit can change the derived box column, so repaint the row.
      fireTableRowsUpdated(row, row);
   }
}
