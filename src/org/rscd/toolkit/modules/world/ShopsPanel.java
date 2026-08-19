package org.rscd.toolkit.modules.world;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.AbstractTableModel;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.ItemDef;
import org.rscd.toolkit.io.defs.ShopDef;
import org.rscd.toolkit.io.defs.ShopInvItem;
import org.rscd.toolkit.project.ServerProject;

/*
 * Full CRUD over locs/Shops.xml.gz -- see ShopDef for the shape and the
 * items/restockRates parallelism this table hides (one row = one stock
 * line = one restock rate). Shops are a plain list, not an id-indexed
 * array, so unlike the def panels adding and removing anywhere is safe.
 *
 * Server-only: the client learns stock over the wire, so Save needs a
 * server restart and no cache deploy. Prices can't go dynamic without a
 * protocol change (rsc-shop-table memory) -- sell/buyModifier and
 * stockSensitivity here are the knobs the real system has.
 */
final class ShopsPanel extends JPanel {

   private final ServerProject project;
   private final Defs defs;
   private final LinkedList<Object> shops = new LinkedList<Object>();
   private ItemDef[] itemDefs;

   private final DefaultListModel<String> listModel = new DefaultListModel<String>();
   private final JList<String> list = new JList<String>(listModel);
   private final JTextField name = new JTextField(18);
   private final JCheckBox general = new JCheckBox("general store (buys anything)");
   private final JSpinner sellModifier = new JSpinner(new SpinnerNumberModel(40, 0, 1000, 1));
   private final JSpinner buyModifier = new JSpinner(new SpinnerNumberModel(130, 0, 1000, 1));
   private final JSpinner stockSensitivity = new JSpinner(new SpinnerNumberModel(3, 0, 100, 1));
   private final JSpinner respawnRate = new JSpinner(new SpinnerNumberModel(15000, 0, 10000000, 1000));
   private final JSpinner declineOption = new JSpinner(new SpinnerNumberModel(1, 0, 10, 1));
   private final JTextField greeting = new JTextField(18);
   private final JTextField option1 = new JTextField(18);
   private final JTextField option2 = new JTextField(18);
   private final JSpinner minX = new JSpinner(new SpinnerNumberModel(0, 0, 999, 1));
   private final JSpinner maxX = new JSpinner(new SpinnerNumberModel(0, 0, 999, 1));
   private final JSpinner minY = new JSpinner(new SpinnerNumberModel(0, 0, 3999, 1));
   private final JSpinner maxY = new JSpinner(new SpinnerNumberModel(0, 0, 3999, 1));
   private final StockModel stock = new StockModel();
   private final JTable stockTable = new JTable(stock);
   private final JLabel status = new JLabel(" ");

   private ShopDef current;
   private boolean dirty;
   private boolean showing;
   private String loadError;

   ShopsPanel(ServerProject project) {
      super(new BorderLayout(4, 4));
      this.project = project;
      this.defs = new Defs(project);
      try {
         List<?> loaded = (List<?>) defs.load(project.loc("Shops.xml.gz"));
         shops.addAll(loaded);
         itemDefs = (ItemDef[]) defs.load(project.def("ItemDef.xml.gz"));
      } catch (Exception e) {
         loadError = String.valueOf(e);
         itemDefs = new ItemDef[0];
      }

      list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      list.addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (!e.getValueIsAdjusting()) {
               showSelected();
            }
         }
      });

      JPanel form = new JPanel(new GridBagLayout());
      GridBagConstraints c = new GridBagConstraints();
      c.insets = new Insets(1, 4, 1, 4);
      c.anchor = GridBagConstraints.WEST;
      int row = 0;
      row = formRow(form, c, row, "Name", name);
      c.gridx = 1;
      c.gridy = row++;
      form.add(general, c);
      row = formRow(form, c, row, "Sell modifier (shop pays %)", sellModifier);
      row = formRow(form, c, row, "Buy modifier (shop charges %)", buyModifier);
      row = formRow(form, c, row, "Stock sensitivity", stockSensitivity);
      row = formRow(form, c, row, "Respawn rate (ms)", respawnRate);
      row = formRow(form, c, row, "Decline option index", declineOption);
      row = formRow(form, c, row, "Greeting", greeting);
      row = formRow(form, c, row, "Option 1", option1);
      row = formRow(form, c, row, "Option 2", option2);
      row = formRow(form, c, row, "minX / maxX", pair(minX, maxX));
      row = formRow(form, c, row, "minY / maxY", pair(minY, maxY));

      JButton applyBtn = btn("Apply fields", new Runnable() {
         public void run() { applyFields(); }
      });
      JButton addRow = btn("Add stock line...", new Runnable() {
         public void run() { addStockRow(); }
      });
      JButton delRow = btn("Remove stock line", new Runnable() {
         public void run() { removeStockRow(); }
      });
      JButton addShop = btn("Add shop...", new Runnable() {
         public void run() { addShop(); }
      });
      JButton delShop = btn("Remove shop...", new Runnable() {
         public void run() { removeShop(); }
      });
      JButton save = btn("Save", new Runnable() {
         public void run() { save(); }
      });

      JPanel tableButtons = new JPanel();
      tableButtons.add(applyBtn);
      tableButtons.add(addRow);
      tableButtons.add(delRow);
      tableButtons.add(addShop);
      tableButtons.add(delShop);
      tableButtons.add(save);

      stockTable.setFillsViewportHeight(true);
      JScrollPane tableScroll = new JScrollPane(stockTable);
      tableScroll.setPreferredSize(new java.awt.Dimension(400, 220));

      JPanel right = new JPanel(new BorderLayout(4, 4));
      right.setBorder(BorderFactory.createTitledBorder("Shop"));
      right.add(new JScrollPane(form), BorderLayout.NORTH);
      right.add(tableScroll, BorderLayout.CENTER);
      right.add(tableButtons, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(list), right);
      split.setDividerLocation(240);
      add(split, BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);

      refreshList(0);
      if (loadError != null) {
         status.setText("Shops: " + loadError);
      }
   }

   boolean dirty() {
      return dirty;
   }

   private JButton btn(String label, final Runnable action) {
      JButton b = new JButton(label);
      b.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { action.run(); }
      });
      return b;
   }

   private static JComponent pair(JComponent a, JComponent b) {
      JPanel p = new JPanel();
      p.add(a);
      p.add(b);
      return p;
   }

   private int formRow(JPanel form, GridBagConstraints c, int row, String label, JComponent field) {
      c.gridx = 0;
      c.gridy = row;
      c.weightx = 0;
      form.add(new JLabel(label + ":"), c);
      c.gridx = 1;
      c.weightx = 1;
      form.add(field, c);
      return row + 1;
   }

   private void refreshList(int select) {
      listModel.clear();
      for (Object o : shops) {
         listModel.addElement(((ShopDef) o).name);
      }
      if (select >= 0 && select < shops.size()) {
         list.setSelectedIndex(select);
         list.ensureIndexIsVisible(select);
      }
      status.setText(shops.size() + " shops (server-only file: Save then restart the server)");
   }

   private void showSelected() {
      int row = list.getSelectedIndex();
      current = row >= 0 && row < shops.size() ? (ShopDef) shops.get(row) : null;
      showing = true;
      try {
         if (current == null) {
            stock.setShop(null);
            return;
         }
         name.setText(current.name);
         general.setSelected(current.general);
         sellModifier.setValue(Integer.valueOf(current.sellModifier));
         buyModifier.setValue(Integer.valueOf(current.buyModifier));
         stockSensitivity.setValue(Integer.valueOf(current.stockSensitivity));
         respawnRate.setValue(Integer.valueOf(current.respawnRate));
         declineOption.setValue(Integer.valueOf(current.declineOption));
         greeting.setText(current.greeting == null ? "" : current.greeting);
         option1.setText(current.options != null && current.options.length > 0 ? current.options[0] : "");
         option2.setText(current.options != null && current.options.length > 1 ? current.options[1] : "");
         minX.setValue(Integer.valueOf(current.minX));
         maxX.setValue(Integer.valueOf(current.maxX));
         minY.setValue(Integer.valueOf(current.minY));
         maxY.setValue(Integer.valueOf(current.maxY));
         stock.setShop(current);
      } finally {
         showing = false;
      }
   }

   private void applyFields() {
      if (current == null || showing) {
         status.setText("Select a shop first");
         return;
      }
      current.name = name.getText().trim();
      current.general = general.isSelected();
      current.sellModifier = num(sellModifier);
      current.buyModifier = num(buyModifier);
      current.stockSensitivity = num(stockSensitivity);
      current.respawnRate = num(respawnRate);
      current.declineOption = num(declineOption);
      current.greeting = greeting.getText();
      current.options = new String[] { option1.getText(), option2.getText() };
      current.minX = num(minX);
      current.maxX = num(maxX);
      current.minY = num(minY);
      current.maxY = num(maxY);
      dirty = true;
      refreshList(list.getSelectedIndex());
      status.setText("Applied -- Save to write Shops.xml.gz");
   }

   private static int num(JSpinner s) {
      return ((Number) s.getValue()).intValue();
   }

   private String itemName(int id) {
      return id >= 0 && id < itemDefs.length && itemDefs[id] != null
         ? itemDefs[id].name : "??";
   }

   private void addStockRow() {
      if (current == null) {
         status.setText("Select a shop first");
         return;
      }
      String s = JOptionPane.showInputDialog(this, "Item id to stock:", "");
      if (s == null) {
         return;
      }
      int id;
      try {
         id = Integer.parseInt(s.trim());
      } catch (NumberFormatException bad) {
         status.setText("Not an item id: " + s);
         return;
      }
      if (id < 0 || id >= itemDefs.length) {
         status.setText("No item " + id + " (0-" + (itemDefs.length - 1) + ")");
         return;
      }
      ShopInvItem line = new ShopInvItem();
      line.id = id;
      line.amount = 1;
      if (current.items == null) {
         current.items = new ArrayList<Object>();
      }
      current.items.add(line);
      current.restockRates = appended(current.restockRates, current.respawnRate, current.items.size());
      dirty = true;
      stock.fireTableDataChanged();
      status.setText("Added " + itemName(id) + " -- edit amount/restock in the table");
   }

   /** Grow (or size-correct) the parallel restock array; new lines get the shop default. */
   private static int[] appended(int[] rates, int fallback, int wanted) {
      int[] out = new int[wanted];
      for (int i = 0; i < wanted; i++) {
         out[i] = rates != null && i < rates.length ? rates[i] : fallback;
      }
      return out;
   }

   private void removeStockRow() {
      int row = stockTable.getSelectedRow();
      if (current == null || row < 0 || current.items == null || row >= current.items.size()) {
         status.setText("Select a stock line first");
         return;
      }
      current.items.remove(row);
      int[] rates = new int[current.items.size()];
      for (int i = 0, j = 0; j < rates.length; i++, j++) {
         if (i == row) {
            i++;
         }
         rates[j] = current.restockRates != null && i < current.restockRates.length
            ? current.restockRates[i] : current.respawnRate;
      }
      current.restockRates = rates;
      dirty = true;
      stock.fireTableDataChanged();
      status.setText("Removed line " + row);
   }

   private void addShop() {
      String n = JOptionPane.showInputDialog(this, "Shop name:", "");
      if (n == null || n.trim().isEmpty()) {
         return;
      }
      ShopDef shop = new ShopDef();
      shop.name = n.trim();
      shop.general = false;
      shop.sellModifier = 40;
      shop.buyModifier = 130;
      shop.stockSensitivity = 3;
      shop.respawnRate = 15000;
      shop.declineOption = 1;
      shop.greeting = "Can I help you at all?";
      shop.options = new String[] { "Yes Please. What are you selling?", "No thanks" };
      shop.items = new ArrayList<Object>();
      shop.restockRates = new int[0];
      shops.add(shop);
      dirty = true;
      refreshList(shops.size() - 1);
      status.setText("Added " + shop.name + " -- set its rectangle (minX/maxX/minY/maxY) or players"
         + " can never keep its screen open");
   }

   private void removeShop() {
      int row = list.getSelectedIndex();
      if (row < 0) {
         return;
      }
      ShopDef shop = (ShopDef) shops.get(row);
      if (JOptionPane.showConfirmDialog(this,
            "Remove \"" + shop.name + "\"?\n(Any ShopKeeper npc handler pointing at it by name"
               + " will fail to open it.)",
            "Remove shop", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
         return;
      }
      shops.remove(row);
      dirty = true;
      refreshList(Math.min(row, shops.size() - 1));
   }

   private void save() {
      if (current != null) {
         applyFields();
      }
      try {
         defs.save(shops, project.loc("Shops.xml.gz"));
         dirty = false;
         status.setText("Saved Shops.xml.gz -- server-only, restart the server to ship it");
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Save failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   /** items + restockRates as one table: id, name (derived), amount, restock ms. */
   private final class StockModel extends AbstractTableModel {
      private ShopDef shop;

      void setShop(ShopDef shop) {
         this.shop = shop;
         fireTableDataChanged();
      }

      public int getRowCount() {
         return shop == null || shop.items == null ? 0 : shop.items.size();
      }

      public int getColumnCount() {
         return 4;
      }

      public String getColumnName(int col) {
         return new String[] { "Item id", "Name", "Amount", "Restock (ms)" }[col];
      }

      public boolean isCellEditable(int row, int col) {
         return col != 1;
      }

      public Object getValueAt(int row, int col) {
         ShopInvItem line = (ShopInvItem) shop.items.get(row);
         switch (col) {
            case 0: return Integer.valueOf(line.id);
            case 1: return itemName(line.id);
            case 2: return Integer.valueOf(line.amount);
            default:
               return Integer.valueOf(shop.restockRates != null && row < shop.restockRates.length
                  ? shop.restockRates[row] : shop.respawnRate);
         }
      }

      public void setValueAt(Object value, int row, int col) {
         int v;
         try {
            v = Integer.parseInt(String.valueOf(value).trim());
         } catch (NumberFormatException bad) {
            return;
         }
         ShopInvItem line = (ShopInvItem) shop.items.get(row);
         if (col == 0) {
            if (v < 0 || v >= itemDefs.length) {
               status.setText("No item " + v);
               return;
            }
            line.id = v;
         } else if (col == 2) {
            line.amount = Math.max(0, v);
         } else if (col == 3) {
            shop.restockRates = appended(shop.restockRates, shop.respawnRate, shop.items.size());
            shop.restockRates[row] = Math.max(0, v);
         }
         dirty = true;
         fireTableRowsUpdated(row, row);
      }
   }
}
