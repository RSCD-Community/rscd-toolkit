package org.rscd.toolkit.modules.world;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.GameObjectDef;
import org.rscd.toolkit.project.ServerProject;

/*
 * The GameObjectDef editor -- every scenery definition (trees, rocks,
 * furnaces, the lot): name, examine text, both commands, pathing type,
 * footprint, and which .ob3 model the client draws. This was the toolkit's
 * last big definition gap; until it existed, adding a new object meant
 * editing GameObjectDef.xml.gz by hand.
 *
 * The id rule is the NPC module's, for the same reason: an object's id IS
 * its array position (EntityHandler.getObjectDef is objects[id], server and
 * client alike), so definitions are append-only and only the newest one --
 * while nothing yet stands on it -- can be removed again. There is no 10-bit
 * wire ceiling here: scenery ids travel as full shorts.
 *
 * Save writes the server file and the client cache twin
 * (Objects.xml.data) in one call, Defs.save's standing anti-drift rule.
 * The cache twin is what players download, so a new object needs a cache
 * deploy before their clients can name it -- same story as new NPCs.
 */
final class SceneryDefsPanel extends JPanel {

   interface Listener {
      /** Defs changed on disk -- the placement palette must re-read them. */
      void defsSaved(GameObjectDef[] defs);
   }

   private final ServerProject project;
   private final Listener listener;
   private final ModelPreviewPanel preview = new ModelPreviewPanel();

   private final JTextField filter = new JTextField();
   private final DefaultListModel<String> listModel = new DefaultListModel<String>();
   private final JList<String> list = new JList<String>(listModel);
   private final List<Integer> visible = new ArrayList<Integer>(); // list row -> def id

   private final JTextField name = new JTextField(18);
   private final JTextField description = new JTextField(18);
   private final JTextField command1 = new JTextField(12);
   private final JTextField command2 = new JTextField(12);
   private final JComboBox<String> type = new JComboBox<String>(new String[]{
      "0 -- blocks the tile", "1 -- open / walkable"});
   private final JSpinner width = new JSpinner(new SpinnerNumberModel(1, 1, 8, 1));
   private final JSpinner height = new JSpinner(new SpinnerNumberModel(1, 1, 8, 1));
   private final JSpinner groundItemVar = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JComboBox<String> objectModel = new JComboBox<String>();
   private final JLabel idLabel = new JLabel(" ");
   private final JLabel status = new JLabel(" ");

   private List<GameObjectDef> defs;
   private int currentId = -1;
   private boolean dirty;
   private boolean updating; // guards the field listeners during show()

   SceneryDefsPanel(ServerProject project, GameObjectDef[] loaded, JagModels models, Listener listener) {
      super(new BorderLayout(4, 4));
      this.project = project;
      this.listener = listener;
      this.defs = new ArrayList<GameObjectDef>();
      for (GameObjectDef d : loaded) {
         defs.add(d);
      }
      objectModel.setEditable(true);
      objectModel.setModel(new DefaultComboBoxModel<String>(models.modelNames()));
      preview.setModels(models);

      buildUi();
      refreshList();
      if (!defs.isEmpty()) {
         list.setSelectedIndex(0);
      }
   }

   boolean dirty() {
      return dirty;
   }

   GameObjectDef[] defsArray() {
      return defs.toArray(new GameObjectDef[0]);
   }

   private void buildUi() {
      // Left: filter + id list.
      JPanel left = new JPanel(new BorderLayout(2, 2));
      left.add(filter, BorderLayout.NORTH);
      list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      left.add(new JScrollPane(list), BorderLayout.CENTER);
      filter.getDocument().addDocumentListener(new DocumentListener() {
         public void insertUpdate(DocumentEvent e) { refreshList(); }
         public void removeUpdate(DocumentEvent e) { refreshList(); }
         public void changedUpdate(DocumentEvent e) { refreshList(); }
      });
      list.addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (!e.getValueIsAdjusting()) {
               int row = list.getSelectedIndex();
               show(row >= 0 && row < visible.size() ? visible.get(row) : -1);
            }
         }
      });

      // Middle: the form.
      JPanel form = new JPanel(new GridBagLayout());
      GridBagConstraints c = new GridBagConstraints();
      c.insets = new Insets(2, 4, 2, 4);
      c.anchor = GridBagConstraints.WEST;
      int row = 0;
      row = formRow(form, c, row, "Id", idLabel);
      row = formRow(form, c, row, "Name", name);
      row = formRow(form, c, row, "Examine", description);
      row = formRow(form, c, row, "Command 1", command1);
      row = formRow(form, c, row, "Command 2", command2);
      row = formRow(form, c, row, "Type", type);
      row = formRow(form, c, row, "Width", width);
      row = formRow(form, c, row, "Height", height);
      row = formRow(form, c, row, "groundItemVar", groundItemVar);
      row = formRow(form, c, row, "Model (.ob3)", objectModel);
      c.gridx = 0;
      c.gridy = row;
      c.gridwidth = 2;
      c.weighty = 1;
      form.add(new JLabel(), c);

      hookCommit(name);
      hookCommit(description);
      hookCommit(command1);
      hookCommit(command2);
      ActionListener commit = new ActionListener() {
         public void actionPerformed(ActionEvent e) { commit(); }
      };
      type.addActionListener(commit);
      objectModel.addActionListener(commit);
      javax.swing.event.ChangeListener spin = new javax.swing.event.ChangeListener() {
         public void stateChanged(javax.swing.event.ChangeEvent e) { commit(); }
      };
      width.addChangeListener(spin);
      height.addChangeListener(spin);
      groundItemVar.addChangeListener(spin);

      // Buttons.
      JButton add = new JButton("Add object (append)...");
      add.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { addDef(); }
      });
      JButton removeNewest = new JButton("Remove newest");
      removeNewest.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { removeNewest(); }
      });
      JButton save = new JButton("Save defs");
      save.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { save(); }
      });
      JPanel buttons = new JPanel();
      buttons.add(add);
      buttons.add(removeNewest);
      buttons.add(save);

      JPanel middle = new JPanel(new BorderLayout());
      middle.add(form, BorderLayout.CENTER);
      middle.add(buttons, BorderLayout.SOUTH);

      // Right: the live model preview.
      preview.setPreferredSize(new java.awt.Dimension(300, 300));
      JPanel right = new JPanel(new BorderLayout());
      right.setBorder(BorderFactory.createTitledBorder("Model preview"));
      right.add(preview, BorderLayout.CENTER);

      JSplitPane inner = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, middle, right);
      inner.setResizeWeight(0.4);
      JSplitPane outer = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, inner);
      outer.setDividerLocation(230);
      add(outer, BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);
   }

   private int formRow(JPanel form, GridBagConstraints c, int row, String label, JComponent field) {
      c.gridx = 0;
      c.gridy = row;
      c.gridwidth = 1;
      c.weightx = 0;
      c.weighty = 0;
      form.add(new JLabel(label + ":"), c);
      c.gridx = 1;
      c.weightx = 1;
      c.fill = GridBagConstraints.HORIZONTAL;
      form.add(field, c);
      c.fill = GridBagConstraints.NONE;
      return row + 1;
   }

   private void hookCommit(JTextField f) {
      f.getDocument().addDocumentListener(new DocumentListener() {
         public void insertUpdate(DocumentEvent e) { commit(); }
         public void removeUpdate(DocumentEvent e) { commit(); }
         public void changedUpdate(DocumentEvent e) { commit(); }
      });
   }

   private void refreshList() {
      String q = filter.getText().trim().toLowerCase();
      listModel.clear();
      visible.clear();
      for (int id = 0; id < defs.size(); id++) {
         GameObjectDef d = defs.get(id);
         String label = id + ": " + d.name;
         if (q.isEmpty() || label.toLowerCase().contains(q)) {
            listModel.addElement(label);
            visible.add(id);
         }
      }
   }

   private void show(int id) {
      updating = true;
      try {
         currentId = id;
         if (id < 0 || id >= defs.size()) {
            idLabel.setText(" ");
            preview.showByName(null, "(nothing selected)");
            return;
         }
         GameObjectDef d = defs.get(id);
         idLabel.setText(String.valueOf(id));
         name.setText(d.name);
         description.setText(d.description);
         command1.setText(d.command1);
         command2.setText(d.command2);
         type.setSelectedIndex(d.type == 1 ? 1 : 0);
         width.setValue(Integer.valueOf(Math.max(1, d.width)));
         height.setValue(Integer.valueOf(Math.max(1, d.height)));
         groundItemVar.setValue(Integer.valueOf(d.groundItemVar));
         objectModel.setSelectedItem(d.objectModel);
         preview.showByName(d.objectModel, id + ": " + d.name + "  (" + d.objectModel + ".ob3)");
      } finally {
         updating = false;
      }
   }

   private void commit() {
      if (updating || currentId < 0 || currentId >= defs.size()) {
         return;
      }
      GameObjectDef d = defs.get(currentId);
      d.name = name.getText();
      d.description = description.getText();
      d.command1 = command1.getText();
      d.command2 = command2.getText();
      d.type = type.getSelectedIndex();
      d.width = ((Number) width.getValue()).intValue();
      d.height = ((Number) height.getValue()).intValue();
      d.groundItemVar = ((Number) groundItemVar.getValue()).intValue();
      Object model = objectModel.getSelectedItem();
      d.objectModel = model == null ? "" : model.toString();
      dirty = true;
      int row = list.getSelectedIndex();
      if (row >= 0 && row < visible.size() && visible.get(row) == currentId) {
         listModel.set(row, currentId + ": " + d.name);
      }
      preview.showByName(d.objectModel, currentId + ": " + d.name + "  (" + d.objectModel + ".ob3)");
   }

   private void addDef() {
      GameObjectDef fresh = new GameObjectDef();
      if (currentId >= 0 && currentId < defs.size()
            && JOptionPane.showConfirmDialog(this,
               "Start from a copy of " + currentId + ": " + defs.get(currentId).name + "?\n"
                  + "(No gives a blank definition)",
               "Add object", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
         GameObjectDef src = defs.get(currentId);
         fresh.name = src.name;
         fresh.description = src.description;
         fresh.command1 = src.command1;
         fresh.command2 = src.command2;
         fresh.type = src.type;
         fresh.width = src.width;
         fresh.height = src.height;
         fresh.groundItemVar = src.groundItemVar;
         fresh.objectModel = src.objectModel;
      } else {
         fresh.name = "New object";
         fresh.description = "it's new";
         fresh.command1 = "WalkTo";
         fresh.command2 = "Examine";
         fresh.type = 1;
         fresh.width = 1;
         fresh.height = 1;
         fresh.groundItemVar = 0;
         fresh.objectModel = "tree";
      }
      defs.add(fresh);
      dirty = true;
      int id = defs.size() - 1;
      filter.setText("");
      refreshList();
      list.setSelectedIndex(id);
      list.ensureIndexIsVisible(id);
      status.setText("Appended as id " + id + " -- that number is what GameObjectLoc and code refer to");
   }

   private void removeNewest() {
      if (defs.isEmpty()) {
         return;
      }
      int id = defs.size() - 1;
      String standing = placements(id);
      if (standing != null) {
         JOptionPane.showMessageDialog(this,
            "Cannot remove " + id + ": " + defs.get(id).name + " -- " + standing + "\n"
               + "Remove those placements in the World tab first.",
            "Remove newest", JOptionPane.WARNING_MESSAGE);
         return;
      }
      if (JOptionPane.showConfirmDialog(this,
            "Remove the newest definition, " + id + ": " + defs.get(id).name + "?\n"
               + "Nothing in GameObjectLoc stands on it, but code may still name it -- this is undo, not deletion.",
            "Remove newest", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
         return;
      }
      defs.remove(id);
      dirty = true;
      refreshList();
      if (!defs.isEmpty()) {
         list.setSelectedIndex(Math.min(id, defs.size() - 1));
      }
   }

   /**
    * A live reference check against locs/GameObjectLoc.xml.gz: null when
    * nothing stands on the id, otherwise a human summary of the placements.
    * Read fresh on every call -- the World tab may have saved since we loaded.
    */
   private String placements(int id) {
      try {
         // The locs document is a <linked-list>, unlike the def arrays.
         Iterable<?> locs = (Iterable<?>) new Defs(project).load(project.loc("GameObjectLoc.xml.gz"));
         int count = 0;
         String first = null;
         for (Object o : locs) {
            org.rscd.toolkit.io.defs.GameObjectLoc loc = (org.rscd.toolkit.io.defs.GameObjectLoc) o;
            if (loc.id == id) {
               count++;
               if (first == null) {
                  first = "(" + loc.x + ", " + loc.y + ")";
               }
            }
         }
         return count == 0 ? null
            : count + " placement" + (count == 1 ? "" : "s") + " in GameObjectLoc, first at " + first;
      } catch (Exception e) {
         return "could not read GameObjectLoc.xml.gz to verify (" + e + ")";
      }
   }

   private void save() {
      try {
         new Defs(project).save(defsArray(),
            project.def("GameObjectDef.xml.gz"),
            project.cache("Objects.xml.data"));
         dirty = false;
         status.setText("Saved " + defs.size() + " definitions (server + cache twin)");
         if (listener != null) {
            listener.defsSaved(defsArray());
         }
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Save failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }
}
