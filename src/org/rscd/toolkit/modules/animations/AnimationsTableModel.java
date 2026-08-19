package org.rscd.toolkit.modules.animations;

import javax.swing.table.AbstractTableModel;
import org.rscd.toolkit.io.defs.AnimationDef;

/*
 * Read-mostly table over the AnimationDef array. The index column is the
 * row number itself, not a stored field -- position IS identity here (see
 * README), so it can never drift from what the array actually holds.
 */
public class AnimationsTableModel extends AbstractTableModel {

   static final int COL_INDEX = 0;
   static final int COL_NAME = 1;
   static final int COL_COLOUR = 2;
   static final int COL_GENDER = 3;
   static final int COL_HAS_A = 4;
   static final int COL_HAS_F = 5;
   static final int COL_NUMBER = 6;

   private static final String[] COLUMNS = {
      "Index", "Name", "Colour", "Gender model", "hasA", "hasF", "Number"
   };

   private AnimationDef[] animations = new AnimationDef[0];

   public void setAnimations(AnimationDef[] animations) {
      this.animations = animations;
      fireTableDataChanged();
   }

   public AnimationDef at(int row) {
      return animations[row];
   }

   public int getRowCount() {
      return animations.length;
   }

   public int getColumnCount() {
      return COLUMNS.length;
   }

   public String getColumnName(int column) {
      return COLUMNS[column];
   }

   public Class<?> getColumnClass(int column) {
      switch (column) {
         case COL_HAS_A:
         case COL_HAS_F:
            return Boolean.class;
         case COL_INDEX:
         case COL_COLOUR:
         case COL_GENDER:
         case COL_NUMBER:
            return Integer.class;
         default:
            return String.class;
      }
   }

   public Object getValueAt(int row, int column) {
      AnimationDef a = animations[row];
      switch (column) {
         case COL_INDEX:
            return Integer.valueOf(row);
         case COL_NAME:
            return a.name;
         case COL_COLOUR:
            return Integer.valueOf(a.charColour);
         case COL_GENDER:
            return Integer.valueOf(a.genderModel);
         case COL_HAS_A:
            return Boolean.valueOf(a.hasA);
         case COL_HAS_F:
            return Boolean.valueOf(a.hasF);
         case COL_NUMBER:
            return Integer.valueOf(a.number);
         default:
            return null;
      }
   }

   /** Repaint one row after an out-of-band edit made through the detail panel. */
   public void refreshRowAt(int row) {
      fireTableRowsUpdated(row, row);
   }
}
