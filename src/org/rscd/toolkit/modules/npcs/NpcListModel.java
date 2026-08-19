package org.rscd.toolkit.modules.npcs;

import java.util.ArrayList;
import java.util.List;
import javax.swing.table.AbstractTableModel;
import org.rscd.toolkit.io.defs.NPCDef;

/*
 * The master list of all NPCDefs. An NPCDef carries no id field of its own --
 * EntityHandler.getNpcDef(id) (rscd-server entityhandling/EntityHandler.java)
 * is a straight "npcs[id]" array index into the same NPCDef[] this loads from
 * NPCDef.xml.gz -- so the "Id" column shown here, and the id every NPCLoc
 * spawn and every quest reference points at, IS the array position.
 *
 * That is also why nothing in this module inserts into the middle of the
 * NPCDef array, or removes from it: renumbering an index would silently
 * repoint every spawn and every piece of quest logic at a different monster.
 * Appending past the last element is the one structural edit that changes no
 * existing id, so it is the only one offered -- the same "append, never
 * insert" rule the Animations module documents for AnimationDef, and for the
 * same reason. (The drop table and the spawn list are genuinely unordered
 * collections and support add/remove freely.)
 */
public class NpcListModel extends AbstractTableModel {

   private static final String[] COLUMNS = { "Id", "Name" };

   private NPCDef[] all;
   private final List<Integer> visible = new ArrayList<Integer>();
   /** The live filter, kept so a structural change can re-apply it rather than clearing it. */
   private String filter = "";

   public NpcListModel(NPCDef[] all) {
      this.all = all;
      setFilter("");
   }

   /** Substring match on either the array index or the name, case-insensitive. */
   public void setFilter(String text) {
      String needle = text == null ? "" : text.trim().toLowerCase();
      filter = needle;
      visible.clear();
      for (int i = 0; i < all.length; i++) {
         if (matches(i, needle)) {
            visible.add(Integer.valueOf(i));
         }
      }
      fireTableDataChanged();
   }

   private boolean matches(int id, String needle) {
      if (needle.length() == 0) {
         return true;
      }
      if (String.valueOf(id).contains(needle)) {
         return true;
      }
      String name = all[id].name;
      return name != null && name.toLowerCase().contains(needle);
   }

   /** The id an append would produce: the array length, since the id IS the index. */
   public int nextId() {
      return all.length;
   }

   /**
    * Append def and hand back the grown array, so the caller can repoint its
    * own reference at it -- an array cannot grow in place, and the module's
    * npcDefs field is what actually gets written on save.
    *
    * Only ever at the end; see the class comment for why the middle is closed.
    */
   public NPCDef[] append(NPCDef def) {
      NPCDef[] grown = new NPCDef[all.length + 1];
      System.arraycopy(all, 0, grown, 0, all.length);
      grown[all.length] = def;
      all = grown;
      setFilter(filter);
      return all;
   }

   /**
    * Drop the highest id, returning the shrunk array. Nothing below it moves,
    * so no id is renumbered -- this exists so a mistaken append can be taken
    * back before it is saved, not as general deletion. The module is what
    * enforces that it is only ever offered on a definition added this session.
    */
   public NPCDef[] removeLast() {
      NPCDef[] shrunk = new NPCDef[all.length - 1];
      System.arraycopy(all, 0, shrunk, 0, shrunk.length);
      all = shrunk;
      setFilter(filter);
      return all;
   }

   public int idAt(int row) {
      return visible.get(row).intValue();
   }

   public NPCDef defAt(int row) {
      return all[idAt(row)];
   }

   /** Row of a given npc id in the CURRENT filtered view, or -1 if filtered out. */
   public int rowOf(int id) {
      return visible.indexOf(Integer.valueOf(id));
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
      return c == 0 ? Integer.class : String.class;
   }

   public Object getValueAt(int row, int col) {
      int id = idAt(row);
      return col == 0 ? Integer.valueOf(id) : all[id].name;
   }

   /** The detail pane edited this npc's name in place; repaint its row without losing selection. */
   public void nameChanged(int id) {
      int row = rowOf(id);
      if (row >= 0) {
         fireTableRowsUpdated(row, row);
      }
   }
}
