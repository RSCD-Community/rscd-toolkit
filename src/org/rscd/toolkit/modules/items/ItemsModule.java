package org.rscd.toolkit.modules.items;

import java.awt.BorderLayout;
import java.io.IOException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import org.rscd.toolkit.Module;
import org.rscd.toolkit.project.ServerProject;

/*
 * Item + wieldable-stats editor tab. See README's "no second master" section
 * for why ItemDef saves three files and ItemWieldableDef saves two.
 */
public class ItemsModule implements Module {

   private ItemsData data;
   private JComponent ui;

   public String name() {
      return "Items";
   }

   public JComponent ui(ServerProject project) {
      if (ui != null) {
         return ui;
      }

      data = new ItemsData(project);
      try {
         data.load();
      } catch (IOException e) {
         JLabel error = new JLabel(
            "Could not load ItemDef/ItemWieldableDef: " + e.getMessage(), SwingConstants.CENTER);
         ui = error;
         return ui;
      }

      final ItemsTableModel tableModel = new ItemsTableModel();
      tableModel.setItems(data.items());

      final JTable table = new JTable(tableModel);
      table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      table.getColumnModel().getColumn(0).setPreferredWidth(50);
      table.getColumnModel().getColumn(1).setPreferredWidth(200);

      final JTextField filter = new JTextField();
      filter.getDocument().addDocumentListener(new DocumentListener() {
         public void insertUpdate(DocumentEvent e) { applyFilter(); }
         public void removeUpdate(DocumentEvent e) { applyFilter(); }
         public void changedUpdate(DocumentEvent e) { applyFilter(); }
         private void applyFilter() { tableModel.setFilter(filter.getText()); }
      });

      final ItemDetailPanel detail = new ItemDetailPanel();
      detail.setData(data);
      detail.setOnChange(new Runnable() {
         public void run() {
            int row = table.getSelectedRow();
            if (row >= 0) {
               tableModel.refreshRowAt(row);
            }
         }
      });

      table.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (e.getValueIsAdjusting()) {
               return;
            }
            int row = table.getSelectedRow();
            if (row >= 0) {
               detail.show(tableModel.idAt(row));
            }
         }
      });

      JButton newItem = new JButton("New item");
      newItem.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            data.appendItem();
            int id = data.newItemId() - 1;
            filter.setText("");
            tableModel.setItems(data.items());
            int row = tableModel.rowForId(id);
            if (row >= 0) {
               table.setRowSelectionInterval(row, row);
               table.scrollRectToVisible(table.getCellRect(row, 0, true));
            }
         }
      });

      JButton save = new JButton("Save");
      save.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            try {
               if (data.itemsDirty()) {
                  data.saveItems();
               }
               if (data.wieldablesDirty()) {
                  data.saveWieldables();
               }
               if (data.itemLocsDirty()) {
                  data.saveItemLocs();
               }
               data.saveIcons();
               JOptionPane.showMessageDialog(ui, "Saved.", "rscd-toolkit", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
               JOptionPane.showMessageDialog(ui,
                  "Save failed: " + ex, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
            }
         }
      });

      JPanel left = new JPanel(new BorderLayout(4, 4));
      left.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
      left.add(filter, BorderLayout.NORTH);
      left.add(new JScrollPane(table), BorderLayout.CENTER);
      left.add(newItem, BorderLayout.SOUTH);

      JPanel right = new JPanel(new BorderLayout(4, 4));
      right.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
      right.add(detail, BorderLayout.CENTER);
      right.add(save, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
      split.setDividerLocation(300);
      ui = split;

      if (tableModel.getRowCount() > 0) {
         table.setRowSelectionInterval(0, 0);
      }
      return ui;
   }

   public boolean dirty() {
      return data != null && data.dirty();
   }

   /** For the headless smoke test -- the data model without any Swing construction. */
   ItemsData data() {
      return data;
   }
}
