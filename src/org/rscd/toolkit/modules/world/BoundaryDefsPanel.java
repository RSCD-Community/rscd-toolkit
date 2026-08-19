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
import javax.swing.DefaultListModel;
import javax.swing.JButton;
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
import org.rscd.toolkit.io.defs.DoorDef;
import org.rscd.toolkit.project.ServerProject;

/*
 * The DoorDef editor -- boundaries: everything that occupies a tile EDGE
 * rather than a tile (doors, walls, fences, windows). Same append-only id
 * discipline as scenery (the id is the array position), and the ids here are
 * what the landscape's wall bytes point at: a tile's horizontal/vertical
 * wall byte is doorId + 1, a diagonal is doorId + 1 or doorId + 12001 --
 * the tile inspector prints that same convention.
 *
 * Boundaries have no .ob3 model to preview: the client draws them as
 * textured quads straight from the three modelVar numbers (front face,
 * back face, and which of the two is see-through). Save writes the server
 * file and its byte-identical cache twin Doors.xml.data together.
 */
final class BoundaryDefsPanel extends JPanel {

   private final ServerProject project;

   private final JTextField filter = new JTextField();
   private final DefaultListModel<String> listModel = new DefaultListModel<String>();
   private final JList<String> list = new JList<String>(listModel);
   private final List<Integer> visible = new ArrayList<Integer>();

   private final JTextField name = new JTextField(18);
   private final JTextField description = new JTextField(18);
   private final JTextField command1 = new JTextField(12);
   private final JTextField command2 = new JTextField(12);
   private final JSpinner doorType = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JSpinner unknown = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JSpinner modelVar1 = new JSpinner(new SpinnerNumberModel(0, -1, 65535, 1));
   private final JSpinner modelVar2 = new JSpinner(new SpinnerNumberModel(0, -1, 65535, 1));
   private final JSpinner modelVar3 = new JSpinner(new SpinnerNumberModel(0, -1, 65535, 1));
   private final JLabel idLabel = new JLabel(" ");
   private final JLabel status = new JLabel(" ");

   private List<DoorDef> defs;
   private int currentId = -1;
   private boolean dirty;
   private boolean updating;

   BoundaryDefsPanel(ServerProject project, DoorDef[] loaded) {
      super(new BorderLayout(4, 4));
      this.project = project;
      this.defs = new ArrayList<DoorDef>();
      for (DoorDef d : loaded) {
         defs.add(d);
      }
      buildUi();
      refreshList();
      if (!defs.isEmpty()) {
         list.setSelectedIndex(0);
      }
   }

   boolean dirty() {
      return dirty;
   }

   private void buildUi() {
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
      row = formRow(form, c, row, "doorType", doorType);
      row = formRow(form, c, row, "unknown", unknown);
      row = formRow(form, c, row, "modelVar1", modelVar1);
      row = formRow(form, c, row, "modelVar2", modelVar2);
      row = formRow(form, c, row, "modelVar3", modelVar3);
      c.gridx = 0;
      c.gridy = row;
      c.gridwidth = 2;
      c.weighty = 1;
      form.add(new JLabel(), c);

      hookCommit(name);
      hookCommit(description);
      hookCommit(command1);
      hookCommit(command2);
      javax.swing.event.ChangeListener spin = new javax.swing.event.ChangeListener() {
         public void stateChanged(javax.swing.event.ChangeEvent e) { commit(); }
      };
      doorType.addChangeListener(spin);
      unknown.addChangeListener(spin);
      modelVar1.addChangeListener(spin);
      modelVar2.addChangeListener(spin);
      modelVar3.addChangeListener(spin);

      JButton add = new JButton("Add boundary (append)...");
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

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, middle);
      split.setDividerLocation(230);
      add(split, BorderLayout.CENTER);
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
         String label = id + ": " + defs.get(id).name;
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
            return;
         }
         DoorDef d = defs.get(id);
         idLabel.setText(id + "   (wall byte " + (id + 1) + ", diagonal " + (id + 1) + " or " + (id + 12001) + ")");
         name.setText(d.name);
         description.setText(d.description);
         command1.setText(d.command1);
         command2.setText(d.command2);
         doorType.setValue(Integer.valueOf(d.doorType));
         unknown.setValue(Integer.valueOf(d.unknown));
         modelVar1.setValue(Integer.valueOf(d.modelVar1));
         modelVar2.setValue(Integer.valueOf(d.modelVar2));
         modelVar3.setValue(Integer.valueOf(d.modelVar3));
      } finally {
         updating = false;
      }
   }

   private void commit() {
      if (updating || currentId < 0 || currentId >= defs.size()) {
         return;
      }
      DoorDef d = defs.get(currentId);
      d.name = name.getText();
      d.description = description.getText();
      d.command1 = command1.getText();
      d.command2 = command2.getText();
      d.doorType = ((Number) doorType.getValue()).intValue();
      d.unknown = ((Number) unknown.getValue()).intValue();
      d.modelVar1 = ((Number) modelVar1.getValue()).intValue();
      d.modelVar2 = ((Number) modelVar2.getValue()).intValue();
      d.modelVar3 = ((Number) modelVar3.getValue()).intValue();
      dirty = true;
      int row = list.getSelectedIndex();
      if (row >= 0 && row < visible.size() && visible.get(row) == currentId) {
         listModel.set(row, currentId + ": " + d.name);
      }
   }

   private void addDef() {
      DoorDef fresh = new DoorDef();
      if (currentId >= 0 && currentId < defs.size()
            && JOptionPane.showConfirmDialog(this,
               "Start from a copy of " + currentId + ": " + defs.get(currentId).name + "?\n"
                  + "(No gives a blank definition)",
               "Add boundary", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
         DoorDef src = defs.get(currentId);
         fresh.name = src.name;
         fresh.description = src.description;
         fresh.command1 = src.command1;
         fresh.command2 = src.command2;
         fresh.doorType = src.doorType;
         fresh.unknown = src.unknown;
         fresh.modelVar1 = src.modelVar1;
         fresh.modelVar2 = src.modelVar2;
         fresh.modelVar3 = src.modelVar3;
      } else {
         fresh.name = "New boundary";
         fresh.description = "it's new";
         fresh.command1 = "WalkTo";
         fresh.command2 = "Examine";
      }
      defs.add(fresh);
      dirty = true;
      int id = defs.size() - 1;
      filter.setText("");
      refreshList();
      list.setSelectedIndex(id);
      list.ensureIndexIsVisible(id);
      status.setText("Appended as id " + id + " -- wall bytes referring to it are " + (id + 1));
   }

   private void removeNewest() {
      if (defs.isEmpty()) {
         return;
      }
      int id = defs.size() - 1;
      if (JOptionPane.showConfirmDialog(this,
            "Remove the newest definition, " + id + ": " + defs.get(id).name + "?\n"
               + "Only safe while no wall byte points at it -- this is undo, not deletion.",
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

   private void save() {
      try {
         new Defs(project).save(defs.toArray(new DoorDef[0]),
            project.def("DoorDef.xml.gz"),
            project.cache("Doors.xml.data"));
         dirty = false;
         status.setText("Saved " + defs.size() + " definitions (server + cache twin)");
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Save failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }
}
