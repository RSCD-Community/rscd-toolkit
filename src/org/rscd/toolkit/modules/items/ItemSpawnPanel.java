package org.rscd.toolkit.modules.items;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import org.rscd.toolkit.io.defs.ItemLoc;

/*
 * Ground-item spawns for one item -- the ItemLoc.xml.gz equivalent of
 * NpcsModule's own "Spawns" tab (see its buildSpawnPanel()), just packaged
 * as its own component like WieldablePanel/ItemIconPanel rather than built
 * inline, since ItemDetailPanel (unlike NpcsModule) already composes its
 * detail view out of standalone sub-panels.
 */
class ItemSpawnPanel extends JPanel {

   private final ItemsData data;
   private final ItemSpawnTableModel model;
   private final JTable table;
   private final JButton add = new JButton("Add spawn");
   private final JButton remove = new JButton("Remove spawn");

   private int currentId = -1;
   private Runnable onChange;

   ItemSpawnPanel(ItemsData data) {
      super(new BorderLayout(4, 4));
      this.data = data;
      model = new ItemSpawnTableModel(data.itemLocs());
      table = new JTable(model);

      add.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            if (currentId < 0) {
               return;
            }
            int row = table.getSelectedRow();
            ItemLoc template = row >= 0 ? model.rowAt(row)
               : (model.getRowCount() > 0 ? model.rowAt(0) : null);
            model.addSpawn(template);
         }
      });
      remove.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            int row = table.getSelectedRow();
            if (row >= 0) {
               model.removeSpawn(row);
            }
         }
      });
      /*
       * Marks dirty on real edits (cell updates, add, remove) but NOT on
       * setItemId()'s own fireTableDataChanged() when the user just selects a
       * different item -- that event carries lastRow == MAX_VALUE, unlike
       * every real mutation's finite row range, which is otherwise
       * indistinguishable and would falsely dirty the module on every click.
       */
      model.addTableModelListener(new javax.swing.event.TableModelListener() {
         public void tableChanged(javax.swing.event.TableModelEvent e) {
            if (currentId >= 0 && e.getLastRow() != Integer.MAX_VALUE) {
               fireChanged();
            }
         }
      });

      JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
      buttons.add(add);
      buttons.add(remove);

      add(new JScrollPane(table), BorderLayout.CENTER);
      add(buttons, BorderLayout.SOUTH);
   }

   void setOnChange(Runnable onChange) {
      this.onChange = onChange;
   }

   void show(int itemId) {
      currentId = itemId;
      model.setItemId(itemId);
   }

   private void fireChanged() {
      data.markItemLocsDirty();
      if (onChange != null) {
         onChange.run();
      }
   }
}
