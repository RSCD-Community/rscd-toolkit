package org.rscd.toolkit.modules.items;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.rscd.toolkit.io.defs.ItemDef;
import org.rscd.toolkit.io.defs.ItemWieldableDef;

/*
 * Editor for one ItemDef, with an embedded WieldablePanel that appears only
 * when this item id has an ItemWieldableDef entry. Every field writes
 * straight back into the live def object as the user types/toggles it --
 * there is no separate "commit" step, so switching the table selection can
 * never lose an edit.
 */
class ItemDetailPanel extends JPanel {

   private static final String CARD_NONE = "none";
   private static final String CARD_WIELDABLE = "wieldable";

   private final JLabel idLabel = new JLabel();
   private final JTextField name = new JTextField();
   private final JTextArea description = new JTextArea(3, 30);
   private final JTextField command = new JTextField();
   private final JSpinner sprite = intSpinner();
   private final JSpinner basePrice = intSpinner();
   private final JCheckBox stackable = new JCheckBox("Stackable");
   private final JCheckBox wieldable = new JCheckBox("Wieldable (ItemDef flag)");
   private final JSpinner pictureMask = intSpinner();
   private final JButton markUnused = new JButton("Reset to \"Unused\"");

   private final CardLayout wieldableCards = new CardLayout();
   private final JPanel wieldableCardHolder = new JPanel(wieldableCards);
   private final WieldablePanel wieldablePanel = new WieldablePanel();
   private final JButton addWieldable = new JButton("Add wieldable entry");
   private final JButton removeWieldable = new JButton("Remove wieldable entry");
   private final ItemIconPanel iconPanel = new ItemIconPanel();
   private final JTabbedPane tabs = new JTabbedPane();

   /*
    * Built lazily in setData() rather than at field-declaration time --
    * unlike wieldablePanel/iconPanel it needs an ItemsData reference (to
    * reach data.itemLocs(), same as SpawnTableModel's own constructor
    * injection over in NpcsModule) and ItemsData isn't available until
    * ItemsModule.ui() calls setData(), which runs after this constructor.
    */
   private ItemSpawnPanel itemSpawnPanel;

   private ItemsData data;
   private int currentId = -1;
   private boolean loading;
   private Runnable onChange;

   ItemDetailPanel() {
      super(new BorderLayout(8, 8));

      JPanel form = new JPanel(new GridBagLayout());
      GridBagConstraints c = new GridBagConstraints();
      c.insets = new Insets(2, 4, 2, 4);
      c.anchor = GridBagConstraints.WEST;
      c.fill = GridBagConstraints.HORIZONTAL;

      int row = 0;
      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel("Id"), c);
      c.gridx = 1; c.weightx = 1;
      form.add(idLabel, c);
      row++;

      row = textRow(form, c, row, "Name", name);
      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel("Description"), c);
      c.gridx = 1; c.weightx = 1;
      description.setLineWrap(true);
      description.setWrapStyleWord(true);
      form.add(new JScrollPane(description), c);
      row++;
      row = textRow(form, c, row, "Command", command);
      row = spinnerRow(form, c, row, "Sprite (inventory icon id)", sprite);
      row = spinnerRow(form, c, row, "Base price", basePrice);

      c.gridx = 0; c.gridy = row; c.gridwidth = 2; c.weightx = 1;
      form.add(stackable, c);
      row++;
      c.gridy = row;
      form.add(wieldable, c);
      row++;
      c.gridwidth = 1;

      row = spinnerRow(form, c, row, "Picture mask", pictureMask);

      c.gridx = 0; c.gridy = row; c.gridwidth = 2;
      form.add(markUnused, c);
      c.gridwidth = 1;

      JPanel wieldableSection = new JPanel(new BorderLayout(4, 4));
      wieldableSection.setBorder(BorderFactory.createTitledBorder("ItemWieldableDef"));

      JPanel noEntry = new JPanel(new BorderLayout());
      noEntry.add(new JLabel("No ItemWieldableDef entry for this item."), BorderLayout.NORTH);
      noEntry.add(addWieldable, BorderLayout.SOUTH);

      JPanel hasEntry = new JPanel(new BorderLayout(4, 4));
      hasEntry.add(wieldablePanel, BorderLayout.CENTER);
      hasEntry.add(removeWieldable, BorderLayout.SOUTH);

      wieldableCardHolder.add(noEntry, CARD_NONE);
      wieldableCardHolder.add(hasEntry, CARD_WIELDABLE);
      wieldableSection.add(wieldableCardHolder, BorderLayout.CENTER);

      JPanel top = new JPanel(new BorderLayout());
      top.add(form, BorderLayout.NORTH);

      tabs.addTab("Wieldable", wieldableSection);

      add(new JScrollPane(top), BorderLayout.NORTH);
      add(iconPanel, BorderLayout.EAST);
      add(tabs, BorderLayout.CENTER);

      wireListeners();
   }

   void setOnChange(Runnable onChange) {
      this.onChange = onChange;
      // Wrapped, not passed straight through: WieldablePanel edits an
      // ItemWieldableDef in place and has no way to mark it dirty itself
      // (it's only ever given the def, never the owning item id or data).
      // Without this, field edits on an EXISTING wieldable entry were never
      // recorded as dirty at all -- addWieldable/removeWieldable set the old
      // flag, but a plain field commit never did, so Save silently skipped
      // saveWieldables() and the edit was lost the moment the app closed.
      wieldablePanel.setOnChange(new Runnable() {
         public void run() {
            if (data != null && currentId >= 0) {
               data.markWieldableDirty(currentId);
            }
            if (onChange != null) {
               onChange.run();
            }
         }
      });
      iconPanel.setOnIconChanged(onChange);
      iconPanel.setOnSpriteReassigned(new Runnable() {
         public void run() {
            show(currentId); // re-read def.sprite into the spinner and re-show the icon
         }
      });
      if (itemSpawnPanel != null) {
         itemSpawnPanel.setOnChange(onChange);
      }
   }

   void setData(ItemsData data) {
      this.data = data;
      if (itemSpawnPanel == null) {
         itemSpawnPanel = new ItemSpawnPanel(data);
         itemSpawnPanel.setOnChange(onChange);
         tabs.addTab("Spawns", itemSpawnPanel);
      }
   }

   void show(int id) {
      loading = true;
      currentId = id;
      ItemDef def = data.item(id);
      idLabel.setText(String.valueOf(id));
      name.setText(def.name);
      description.setText(def.description);
      command.setText(def.command);
      sprite.setValue(Integer.valueOf(def.sprite));
      basePrice.setValue(Integer.valueOf(def.basePrice));
      stackable.setSelected(def.stackable);
      wieldable.setSelected(def.wieldable);
      pictureMask.setValue(Integer.valueOf(def.pictureMask));
      iconPanel.show(def, data);

      ItemWieldableDef wd = data.wieldableFor(id);
      if (wd == null) {
         wieldableCards.show(wieldableCardHolder, CARD_NONE);
      } else {
         wieldablePanel.show(wd);
         wieldableCards.show(wieldableCardHolder, CARD_WIELDABLE);
      }
      if (itemSpawnPanel != null) {
         itemSpawnPanel.show(id);
      }
      loading = false;
   }

   private void wireListeners() {
      name.getDocument().addDocumentListener(textCommitter());
      command.getDocument().addDocumentListener(textCommitter());
      description.getDocument().addDocumentListener(textCommitter());

      sprite.addChangeListener(new javax.swing.event.ChangeListener() {
         public void stateChanged(javax.swing.event.ChangeEvent e) { commit(); }
      });
      basePrice.addChangeListener(new javax.swing.event.ChangeListener() {
         public void stateChanged(javax.swing.event.ChangeEvent e) { commit(); }
      });
      pictureMask.addChangeListener(new javax.swing.event.ChangeListener() {
         public void stateChanged(javax.swing.event.ChangeEvent e) { commit(); }
      });
      stackable.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) { commit(); }
      });
      wieldable.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) { commit(); }
      });
      markUnused.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            if (currentId >= 0) {
               data.markUnused(currentId);
               show(currentId);
               if (onChange != null) {
                  onChange.run();
               }
            }
         }
      });
      addWieldable.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            if (currentId >= 0) {
               ItemWieldableDef fresh = data.addWieldable(currentId);
               wieldablePanel.show(fresh);
               wieldableCards.show(wieldableCardHolder, CARD_WIELDABLE);
               if (onChange != null) {
                  onChange.run();
               }
            }
         }
      });
      removeWieldable.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            if (currentId >= 0) {
               data.removeWieldable(currentId);
               wieldableCards.show(wieldableCardHolder, CARD_NONE);
               if (onChange != null) {
                  onChange.run();
               }
            }
         }
      });
   }

   private DocumentListener textCommitter() {
      return new DocumentListener() {
         public void insertUpdate(DocumentEvent e) { commit(); }
         public void removeUpdate(DocumentEvent e) { commit(); }
         public void changedUpdate(DocumentEvent e) { commit(); }
      };
   }

   private void commit() {
      if (loading || currentId < 0) {
         return;
      }
      ItemDef def = data.item(currentId);
      def.name = name.getText();
      def.description = description.getText();
      def.command = command.getText();
      def.sprite = ((Number) sprite.getValue()).intValue();
      def.basePrice = ((Number) basePrice.getValue()).intValue();
      def.stackable = stackable.isSelected();
      def.wieldable = wieldable.isSelected();
      def.pictureMask = ((Number) pictureMask.getValue()).intValue();
      data.markItemsDirty();
      iconPanel.show(def, data);
      if (onChange != null) {
         onChange.run();
      }
   }

   private static JSpinner intSpinner() {
      return new JSpinner(new SpinnerNumberModel(0, Integer.MIN_VALUE, Integer.MAX_VALUE, 1));
   }

   private static int textRow(JPanel form, GridBagConstraints c, int row, String label, JTextField field) {
      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel(label), c);
      c.gridx = 1; c.weightx = 1;
      form.add(field, c);
      return row + 1;
   }

   private static int spinnerRow(JPanel form, GridBagConstraints c, int row, String label, JSpinner field) {
      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel(label), c);
      c.gridx = 1; c.weightx = 1;
      form.add(field, c);
      return row + 1;
   }
}
