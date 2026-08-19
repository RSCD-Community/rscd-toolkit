package org.rscd.toolkit.modules.npcs;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.DefaultTableCellRenderer;
import org.rscd.toolkit.Module;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.ItemDef;
import org.rscd.toolkit.io.defs.NPCDef;
import org.rscd.toolkit.io.defs.NPCLoc;
import org.rscd.toolkit.project.ServerProject;

/*
 * NPCs + drop tables + spawns, all three because they are one editing task in
 * practice: a monster's stats, what it drops, and where it stands are looked
 * at together every time a server operator touches one.
 *
 * Two documents, twinned on save exactly as README.md and Defs.save() require:
 *   - NPCDef.xml.gz (server) + NPCs.xml.data (cache_data) -- drift between
 *     these is a real player-visible crash class, so one save writes both.
 *   - NpcLoc.xml + NpcLoc.xml.gz (both live in conf/server/locs/) -- both
 *     exist on disk today and both get written together for the same reason.
 *
 * NPCDef's own array is never reordered here, and grows only at the end --
 * see NpcListModel's class comment for why an id is an array index, not a
 * stored field, and NewNpcDialog's for the 1024-id protocol ceiling that
 * bounds the append.
 */
public class NpcsModule implements Module {

   private ServerProject project;
   private Defs defs;
   private JComponent root;

   private NPCDef[] npcDefs;
   private List<NPCLoc> npcLocs;
   private ItemDef[] itemDefs;

   private NpcListModel listModel;
   private DropTableModel dropModel;
   private SpawnTableModel spawnModel;
   private NpcSpritesPanel spritesPanel;

   private JTable npcTable;
   private JTable dropTable;
   private JTable spawnTable;

   private JTextField filterField;
   private JButton removeNpcButton;
   /**
    * How many definitions the document had when it was loaded. Anything at or
    * above this index was appended in this session and can still be taken back;
    * anything below it is real content and is never offered for deletion.
    */
   private int loadedNpcCount;

   private JTextField nameField;
   private JTextField descriptionField;
   private JTextField commandField;
   private JSpinner attackSpinner;
   private JSpinner strengthSpinner;
   private JSpinner hitsSpinner;
   private JSpinner defenseSpinner;
   private JSpinner respawnSpinner;
   private JCheckBox attackableBox;
   private JCheckBox aggressiveBox;
   private JLabel status;

   private NPCDef currentNpc;
   private int currentId = -1;
   private boolean populating; // true while fields are being set FROM a selection, not by the user
   private boolean defsDirty;
   private boolean locsDirty;

   public String name() {
      return "NPCs";
   }

   public JComponent ui(ServerProject project) {
      if (root != null) {
         return root; // ui() is documented to build once; a second call is idempotent
      }
      this.project = project;
      try {
         load();
      } catch (Exception e) {
         // A load failure must not take the rest of Main's tab loop down with it.
         root = new JLabel("NPCs: could not load " + project.root().getAbsolutePath() + " -- " + e, SwingConstants.CENTER);
         return root;
      }
      root = build();
      return root;
   }

   public boolean dirty() {
      return defsDirty || locsDirty;
   }

   private void load() throws IOException {
      defs = new Defs(project);
      npcDefs = (NPCDef[]) defs.load(project.def("NPCDef.xml.gz"));
      itemDefs = (ItemDef[]) defs.load(project.def("ItemDef.xml.gz"));

      @SuppressWarnings("unchecked")
      List<Object> rawLocs = (List<Object>) defs.load(project.loc("NpcLoc.xml.gz"));
      npcLocs = new ArrayList<NPCLoc>(rawLocs.size());
      for (Object o : rawLocs) {
         npcLocs.add((NPCLoc) o);
      }

      loadedNpcCount = npcDefs.length;
      listModel = new NpcListModel(npcDefs);
      dropModel = new DropTableModel();
      dropModel.setItems(itemDefs);
      spawnModel = new SpawnTableModel(npcLocs);
   }

   private JComponent build() {
      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, buildListPanel(), buildDetailPanel());
      split.setDividerLocation(260);
      split.setResizeWeight(0.0);
      return split;
   }

   // ---- master list ----------------------------------------------------

   private JComponent buildListPanel() {
      filterField = new JTextField();
      npcTable = new JTable(listModel);
      npcTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      npcTable.getColumnModel().getColumn(0).setPreferredWidth(45);
      npcTable.getColumnModel().getColumn(0).setMaxWidth(60);
      npcTable.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (!e.getValueIsAdjusting()) {
               selectNpc(npcTable.getSelectedRow());
            }
         }
      });

      filterField.getDocument().addDocumentListener(docListener(new Runnable() {
         public void run() {
            int keepId = currentId;
            listModel.setFilter(filterField.getText());
            int row = keepId < 0 ? -1 : listModel.rowOf(keepId);
            if (row >= 0) {
               npcTable.getSelectionModel().setSelectionInterval(row, row);
            }
         }
      }));

      JPanel filterRow = new JPanel(new BorderLayout(4, 0));
      filterRow.add(new JLabel("Filter (id/name):"), BorderLayout.WEST);
      filterRow.add(filterField, BorderLayout.CENTER);
      filterRow.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

      JButton addNpc = new JButton("Add NPC...");
      addNpc.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            addNpc();
         }
      });
      removeNpcButton = new JButton("Remove NPC");
      removeNpcButton.setEnabled(false);
      removeNpcButton.setToolTipText(
         "Only the NPC added most recently in this session, and only while it has no spawns");
      removeNpcButton.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            removeNpc();
         }
      });

      JPanel listButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
      listButtons.add(addNpc);
      listButtons.add(removeNpcButton);

      JPanel panel = new JPanel(new BorderLayout());
      panel.add(filterRow, BorderLayout.NORTH);
      panel.add(new JScrollPane(npcTable), BorderLayout.CENTER);
      panel.add(listButtons, BorderLayout.SOUTH);
      panel.setPreferredSize(new Dimension(260, 0));
      return panel;
   }

   // ---- adding and un-adding definitions --------------------------------

   /*
    * Append a definition and select it. The id it lands on is the one quest
    * code and NpcLoc entries will refer to, so it is reported back explicitly
    * rather than left to be read off the list.
    */
   private void addNpc() {
      if (npcDefs.length >= NewNpcDialog.MAX_NPCS) {
         JOptionPane.showMessageDialog(root,
            "This server already has " + npcDefs.length + " NPC definitions, which is the most\n"
               + "the game protocol can address: an npc's type travels in a 10-bit field, so\n"
               + "id " + NewNpcDialog.MAX_NPCS + " and above would arrive at the client as a different monster.\n\n"
               + "Reuse an existing definition instead.",
            "Cannot add NPC", JOptionPane.ERROR_MESSAGE);
         return;
      }

      String label = currentNpc == null ? null
         : "\"" + currentNpc.name + "\" (#" + currentId + ")";
      NPCDef fresh = NewNpcDialog.show(root, npcDefs.length, currentNpc, label);
      if (fresh == null) {
         return;
      }

      int id = npcDefs.length;
      npcDefs = listModel.append(fresh);
      defsDirty = true;
      updateStatus();

      // A filter that hides the new row would make the append look like it did
      // nothing at all, so clear it before selecting. (Clearing re-runs the
      // filter listener, which is harmless -- selectById has the last word.)
      filterField.setText("");
      selectById(id);

      JOptionPane.showMessageDialog(root,
         "\"" + fresh.name + "\" was added as NPC id " + id + ".\n\n"
            + "Give it spawns on the Spawns tab, then save both NPC definitions and\n"
            + "NPC spawns. Players need the new cache before they can see it.",
         "NPC added", JOptionPane.INFORMATION_MESSAGE);
   }

   /*
    * Undo of the last append, and nothing more. Restricted to a definition
    * added this session (id >= loadedNpcCount) that is also the highest id, so
    * that removing it renumbers nothing; and refused while spawns still point
    * at it, since those would silently come to mean whatever id is appended
    * next.
    */
   private void removeNpc() {
      if (currentId < loadedNpcCount || currentId != npcDefs.length - 1) {
         return;
      }
      if (spawnModel.getRowCount() > 0) {
         JOptionPane.showMessageDialog(root,
            "\"" + currentNpc.name + "\" still has " + spawnModel.getRowCount() + " spawn(s).\n"
               + "Remove those first -- a spawn left behind would point at whichever\n"
               + "NPC is added next, not at nothing.",
            "Cannot remove NPC", JOptionPane.WARNING_MESSAGE);
         return;
      }
      int confirm = JOptionPane.showConfirmDialog(root,
         "Remove NPC " + currentId + ", \"" + currentNpc.name + "\"?",
         "Remove NPC", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
      if (confirm != JOptionPane.YES_OPTION) {
         return;
      }

      npcTable.clearSelection();
      npcDefs = listModel.removeLast();
      defsDirty = true;
      updateStatus();
      selectNpc(-1);
   }

   private void selectById(int id) {
      int row = listModel.rowOf(id);
      if (row >= 0) {
         npcTable.getSelectionModel().setSelectionInterval(row, row);
         npcTable.scrollRectToVisible(npcTable.getCellRect(row, 0, true));
      }
   }

   private void updateRemoveEnabled() {
      removeNpcButton.setEnabled(currentId >= loadedNpcCount && currentId == npcDefs.length - 1);
   }

   // ---- detail pane: basic fields + drops + spawns + save ----

   private JComponent buildDetailPanel() {
      JPanel panel = new JPanel(new BorderLayout(4, 4));
      panel.add(buildBasicPanel(), BorderLayout.NORTH);

      JTabbedPane tabs = new JTabbedPane();
      tabs.addTab("Drop table", buildDropPanel());
      tabs.addTab("Spawns", buildSpawnPanel());
      tabs.addTab("Sprites", buildSpritesPanel());
      panel.add(tabs, BorderLayout.CENTER);

      panel.add(buildSavePanel(), BorderLayout.SOUTH);
      return panel;
   }

   private JComponent buildBasicPanel() {
      nameField = new JTextField();
      descriptionField = new JTextField();
      commandField = new JTextField();
      attackSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 999, 1));
      strengthSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 999, 1));
      hitsSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 999, 1));
      defenseSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 999, 1));
      respawnSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 100000, 1));
      attackableBox = new JCheckBox("Attackable");
      aggressiveBox = new JCheckBox("Aggressive (only bites if also attackable)");

      nameField.getDocument().addDocumentListener(docListener(new Runnable() {
         public void run() {
            if (!populating && currentNpc != null) {
               currentNpc.name = nameField.getText();
               defsDirty = true;
               listModel.nameChanged(currentId);
               updateStatus();
            }
         }
      }));
      descriptionField.getDocument().addDocumentListener(docListener(new Runnable() {
         public void run() {
            if (!populating && currentNpc != null) {
               currentNpc.description = descriptionField.getText();
               defsDirty = true;
               updateStatus();
            }
         }
      }));
      commandField.getDocument().addDocumentListener(docListener(new Runnable() {
         public void run() {
            if (!populating && currentNpc != null) {
               currentNpc.command = commandField.getText();
               defsDirty = true;
               updateStatus();
            }
         }
      }));
      attackSpinner.addChangeListener(intSpinnerListener(new IntSetter() {
         public void set(int v) {
            currentNpc.attack = v;
         }
      }));
      strengthSpinner.addChangeListener(intSpinnerListener(new IntSetter() {
         public void set(int v) {
            currentNpc.strength = v;
         }
      }));
      hitsSpinner.addChangeListener(intSpinnerListener(new IntSetter() {
         public void set(int v) {
            currentNpc.hits = v;
         }
      }));
      defenseSpinner.addChangeListener(intSpinnerListener(new IntSetter() {
         public void set(int v) {
            currentNpc.defense = v;
         }
      }));
      respawnSpinner.addChangeListener(intSpinnerListener(new IntSetter() {
         public void set(int v) {
            currentNpc.respawnTime = v;
         }
      }));
      attackableBox.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (!populating && currentNpc != null) {
               currentNpc.attackable = attackableBox.isSelected();
               defsDirty = true;
               updateStatus();
            }
         }
      });
      aggressiveBox.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (!populating && currentNpc != null) {
               currentNpc.aggressive = aggressiveBox.isSelected();
               defsDirty = true;
               updateStatus();
            }
         }
      });

      JPanel p = new JPanel(new GridBagLayout());
      p.setBorder(BorderFactory.createTitledBorder("Basic"));
      GridBagConstraints gc = new GridBagConstraints();
      gc.insets = new Insets(2, 4, 2, 4);
      gc.anchor = GridBagConstraints.WEST;

      int row = 0;
      addRow(p, gc, row++, "Name", nameField);
      addRow(p, gc, row++, "Description", descriptionField);
      addRow(p, gc, row++, "Command", commandField);
      addRow(p, gc, row++, "Attack", small(attackSpinner));
      addRow(p, gc, row++, "Strength", small(strengthSpinner));
      addRow(p, gc, row++, "Hits", small(hitsSpinner));
      addRow(p, gc, row++, "Defense", small(defenseSpinner));
      addRow(p, gc, row++, "Respawn time", small(respawnSpinner));

      gc.gridx = 1;
      gc.gridy = row++;
      gc.gridwidth = 2;
      p.add(attackableBox, gc);
      gc.gridy = row++;
      p.add(aggressiveBox, gc);

      setBasicFieldsEnabled(false);
      return p;
   }

   private static JComponent small(JSpinner spinner) {
      spinner.setPreferredSize(new Dimension(80, spinner.getPreferredSize().height));
      JPanel wrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      wrap.add(spinner);
      return wrap;
   }

   private static void addRow(JPanel p, GridBagConstraints gc, int row, String label, JComponent field) {
      gc.gridx = 0;
      gc.gridy = row;
      gc.gridwidth = 1;
      gc.fill = GridBagConstraints.NONE;
      gc.weightx = 0;
      p.add(new JLabel(label + ":"), gc);

      gc.gridx = 1;
      gc.gridwidth = 2;
      gc.fill = field == null ? GridBagConstraints.NONE : GridBagConstraints.HORIZONTAL;
      gc.weightx = 1;
      p.add(field, gc);
   }

   private void setBasicFieldsEnabled(boolean enabled) {
      nameField.setEnabled(enabled);
      descriptionField.setEnabled(enabled);
      commandField.setEnabled(enabled);
      attackSpinner.setEnabled(enabled);
      strengthSpinner.setEnabled(enabled);
      hitsSpinner.setEnabled(enabled);
      defenseSpinner.setEnabled(enabled);
      respawnSpinner.setEnabled(enabled);
      attackableBox.setEnabled(enabled);
      aggressiveBox.setEnabled(enabled);
   }

   // ---- drop table ----

   private JComponent buildDropPanel() {
      dropTable = new JTable(dropModel);
      dropTable.setDefaultRenderer(String.class, new SentinelRenderer());
      dropTable.setDefaultRenderer(Integer.class, new SentinelRenderer());

      JButton add = new JButton("Add drop");
      add.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (currentNpc != null) {
               dropModel.addRow(0, 1, 1);
               defsDirty = true;
               updateStatus();
            }
         }
      });
      JButton addRdt = new JButton("Add rare-drop-table row");
      addRdt.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (currentNpc != null) {
               dropModel.addRow(DropTableModel.RARE_DROP_TABLE, 0, 1);
               defsDirty = true;
               updateStatus();
            }
         }
      });
      JButton remove = new JButton("Remove drop");
      remove.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            int row = dropTable.getSelectedRow();
            if (row >= 0 && !dropModel.isImplicitRow(row)) {
               dropModel.removeRow(row);
               defsDirty = true;
               updateStatus();
            }
         }
      });

      JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
      buttons.add(add);
      buttons.add(addRdt);
      buttons.add(remove);

      // Any edit to id/amount/weight goes through Defs' backing array via
      // DropTableModel; mark the session dirty from here so every path is covered.
      dropModel.addTableModelListener(new javax.swing.event.TableModelListener() {
         public void tableChanged(javax.swing.event.TableModelEvent e) {
            if (!populating && currentNpc != null) {
               defsDirty = true;
               updateStatus();
            }
         }
      });

      JPanel panel = new JPanel(new BorderLayout());
      panel.add(new JScrollPane(dropTable), BorderLayout.CENTER);
      panel.add(buttons, BorderLayout.SOUTH);
      return panel;
   }

   /** Italicises the rare-drop-table / nothing / implicit-miss rows so they never read as a broken item id. */
   private class SentinelRenderer extends DefaultTableCellRenderer {
      public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
            boolean hasFocus, int row, int column) {
         Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
         boolean special = dropModel.isSpecialRow(table.convertRowIndexToModel(row));
         c.setFont(c.getFont().deriveFont(special ? Font.ITALIC : Font.PLAIN));
         return c;
      }
   }

   // ---- spawns ----

   private JComponent buildSpawnPanel() {
      spawnTable = new JTable(spawnModel);

      JButton add = new JButton("Add spawn");
      add.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (currentId < 0) {
               return;
            }
            int row = spawnTable.getSelectedRow();
            NPCLoc template = row >= 0 ? spawnModel.rowAt(row)
               : (spawnModel.getRowCount() > 0 ? spawnModel.rowAt(0) : null);
            spawnModel.addSpawn(template);
            locsDirty = true;
            updateStatus();
         }
      });
      JButton remove = new JButton("Remove spawn");
      remove.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            int row = spawnTable.getSelectedRow();
            if (row >= 0) {
               spawnModel.removeSpawn(row);
               locsDirty = true;
               updateStatus();
            }
         }
      });

      spawnModel.addTableModelListener(new javax.swing.event.TableModelListener() {
         public void tableChanged(javax.swing.event.TableModelEvent e) {
            if (!populating && currentId >= 0) {
               locsDirty = true;
               updateStatus();
            }
         }
      });

      JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
      buttons.add(add);
      buttons.add(remove);

      JPanel panel = new JPanel(new BorderLayout());
      panel.add(new JScrollPane(spawnTable), BorderLayout.CENTER);
      panel.add(buttons, BorderLayout.SOUTH);
      return panel;
   }

   // ---- sprites ----

   private JComponent buildSpritesPanel() {
      spritesPanel = new NpcSpritesPanel(project);
      spritesPanel.setOnChange(new Runnable() {
         public void run() {
            defsDirty = true;
            updateStatus();
         }
      });
      return spritesPanel;
   }

   // ---- save ----

   private JComponent buildSavePanel() {
      JButton saveDefs = new JButton("Save NPC definitions");
      saveDefs.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            try {
               defs.save(npcDefs, project.def("NPCDef.xml.gz"), project.cache("NPCs.xml.data"));
               defsDirty = false;
               updateStatus();
            } catch (Exception ex) {
               showSaveError("NPC definitions", ex);
            }
         }
      });
      JButton saveLocs = new JButton("Save NPC spawns");
      saveLocs.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            try {
               defs.save(npcLocs, project.loc("NpcLoc.xml"), project.loc("NpcLoc.xml.gz"));
               locsDirty = false;
               updateStatus();
            } catch (Exception ex) {
               showSaveError("NPC spawns", ex);
            }
         }
      });

      status = new JLabel(" ");
      JPanel panel = new JPanel(new BorderLayout());
      JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
      buttons.add(saveDefs);
      buttons.add(saveLocs);
      panel.add(buttons, BorderLayout.WEST);
      panel.add(status, BorderLayout.CENTER);
      return panel;
   }

   private void showSaveError(String what, Exception ex) {
      JOptionPane.showMessageDialog(root,
         "Could not save " + what + ":\n" + ex,
         "Save failed", JOptionPane.ERROR_MESSAGE);
   }

   private void updateStatus() {
      StringBuilder sb = new StringBuilder();
      if (defsDirty) {
         sb.append("NPC definitions have unsaved edits. ");
      }
      if (locsDirty) {
         sb.append("NPC spawns have unsaved edits.");
      }
      status.setText(sb.length() == 0 ? " " : sb.toString());
   }

   // ---- selection ----

   private void selectNpc(int row) {
      if (row < 0) {
         currentId = -1;
         currentNpc = null;
         setBasicFieldsEnabled(false);
         dropModel.setNpc(null);
         spawnModel.setNpcId(-1);
         spritesPanel.show(null);
         updateRemoveEnabled();
         return;
      }
      populating = true;
      try {
         currentId = listModel.idAt(row);
         currentNpc = listModel.defAt(row);
         nameField.setText(currentNpc.name);
         descriptionField.setText(currentNpc.description);
         commandField.setText(currentNpc.command);
         attackSpinner.setValue(Integer.valueOf(currentNpc.attack));
         strengthSpinner.setValue(Integer.valueOf(currentNpc.strength));
         hitsSpinner.setValue(Integer.valueOf(currentNpc.hits));
         defenseSpinner.setValue(Integer.valueOf(currentNpc.defense));
         respawnSpinner.setValue(Integer.valueOf(currentNpc.respawnTime));
         attackableBox.setSelected(currentNpc.attackable);
         aggressiveBox.setSelected(currentNpc.aggressive);
         setBasicFieldsEnabled(true);
         dropModel.setNpc(currentNpc);
         spawnModel.setNpcId(currentId);
         spritesPanel.show(currentNpc);
         updateRemoveEnabled();
      } finally {
         populating = false;
      }
   }

   // ---- small listener helpers ----

   private interface IntSetter {
      void set(int v);
   }

   private ChangeListener intSpinnerListener(final IntSetter setter) {
      return new ChangeListener() {
         public void stateChanged(ChangeEvent e) {
            if (!populating && currentNpc != null) {
               setter.set(((Number) ((JSpinner) e.getSource()).getValue()).intValue());
               defsDirty = true;
               updateStatus();
            }
         }
      };
   }

   private static DocumentListener docListener(final Runnable r) {
      return new DocumentListener() {
         public void insertUpdate(DocumentEvent e) {
            r.run();
         }

         public void removeUpdate(DocumentEvent e) {
            r.run();
         }

         public void changedUpdate(DocumentEvent e) {
            r.run();
         }
      };
   }

   // ---- test-only hooks (package-private; not part of the frozen Module API) ----

   int npcCountForTest() {
      return npcDefs.length;
   }

   int spawnCountForTest() {
      return npcLocs.size();
   }

   NpcListModel listModelForTest() {
      return listModel;
   }

   DropTableModel dropModelForTest() {
      return dropModel;
   }

   SpawnTableModel spawnModelForTest() {
      return spawnModel;
   }
}
