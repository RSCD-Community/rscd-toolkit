package org.rscd.toolkit.modules.defs;

import java.awt.BorderLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.TreeMap;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.XmlWriter;
import org.rscd.toolkit.project.ServerProject;

/*
 * Generic editor for the <map> documents in conf/server/defs/extras: an
 * int-keyed map of some value shape (a record, a plain int, or an int
 * array). Unlike the array documents, map keys are real game ids -- any
 * entry can be added or removed freely, no append-only rule.
 *
 * These documents are server-only (the client never loads extras), so Save
 * writes one file and needs a server restart, no cache deploy. Two caveats
 * the status line owns: XML comments in the hand-written originals are NOT
 * preserved by a rewrite, and entries are re-ordered by key on save.
 */
final class MapDefsPanel extends JPanel {

   private final ServerProject project;
   private final Defs defs;
   private final String file;
   private final Names names;
   private final Names.Kind keyKind;
   private final ValueEditors.ValueEditor editor;
   private final String what;

   private HashMap<Object, Object> doc = new HashMap<Object, Object>();
   private List<Integer> keys = new ArrayList<Integer>();
   private boolean dirty;

   private final DefaultListModel<String> listModel = new DefaultListModel<String>();
   private final JList<String> list = new JList<String>(listModel);
   private final JLabel status = new JLabel(" ");

   @SuppressWarnings("unchecked")
   MapDefsPanel(ServerProject project, String what, String file,
         Names names, Names.Kind keyKind, ValueEditors.ValueEditor editor) {
      super(new BorderLayout(4, 4));
      this.project = project;
      this.defs = new Defs(project);
      this.what = what;
      this.file = file;
      this.names = names;
      this.keyKind = keyKind;
      this.editor = editor;

      String loadError = null;
      try {
         doc = (HashMap<Object, Object>) defs.load(project.defExtra(file));
      } catch (Exception e) {
         loadError = String.valueOf(e);
      }

      list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      list.addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (!e.getValueIsAdjusting()) {
               int i = list.getSelectedIndex();
               MapDefsPanel.this.editor.show(i >= 0 && i < keys.size() ? doc.get(keys.get(i)) : null);
            }
         }
      });

      JPanel buttons = new JPanel();
      buttons.add(ValueEditors.smallButton("Apply", new Runnable() {
         public void run() { apply(); }
      }));
      buttons.add(ValueEditors.smallButton("Add entry...", new Runnable() {
         public void run() { addEntry(); }
      }));
      buttons.add(ValueEditors.smallButton("Remove entry...", new Runnable() {
         public void run() { removeEntry(); }
      }));
      buttons.add(ValueEditors.smallButton("Save", new Runnable() {
         public void run() { save(); }
      }));

      JPanel right = new JPanel(new BorderLayout(4, 4));
      right.setBorder(BorderFactory.createTitledBorder(what));
      right.add(new JScrollPane(editor.ui()), BorderLayout.CENTER);
      right.add(buttons, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(list), right);
      split.setDividerLocation(240);
      add(split, BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);

      refresh(0);
      if (loadError != null) {
         status.setText(what + ": " + loadError);
      }
   }

   boolean dirty() {
      return dirty;
   }

   private String label(int key) {
      String name = names.name(keyKind, key);
      return key + (name.isEmpty() ? "" : "  " + name);
   }

   private void refresh(int select) {
      keys.clear();
      for (Object k : doc.keySet()) {
         keys.add((Integer) k);
      }
      Collections.sort(keys);
      listModel.clear();
      for (Integer k : keys) {
         listModel.addElement(label(k));
      }
      if (select >= 0 && select < keys.size()) {
         list.setSelectedIndex(select);
         list.ensureIndexIsVisible(select);
      } else {
         editor.show(null);
      }
      status.setText(doc.size() + " entries -- keys are game ids, add/remove freely");
   }

   private void apply() {
      int i = list.getSelectedIndex();
      if (i < 0 || i >= keys.size()) {
         status.setText("Select an entry first");
         return;
      }
      try {
         doc.put(keys.get(i), editor.take());
      } catch (Exception e) {
         status.setText("Bad value: " + e.getMessage());
         return;
      }
      dirty = true;
      status.setText("Applied to " + label(keys.get(i)) + " -- Save to keep it");
   }

   private void addEntry() {
      String answer = JOptionPane.showInputDialog(this,
         "New key (the " + keyKind.name().toLowerCase() + " id this entry is for):");
      if (answer == null) {
         return;
      }
      int key;
      try {
         key = Integer.parseInt(answer.trim());
      } catch (NumberFormatException e) {
         status.setText("Not a number: " + answer);
         return;
      }
      if (doc.containsKey(key)) {
         status.setText("Key " + key + " already exists -- select it in the list");
         return;
      }
      // Deep-copy the selected (or first) entry as the starting value, via
      // an XML round trip -- the same serializer Save uses.
      Object template = null;
      int i = list.getSelectedIndex();
      if (i >= 0 && i < keys.size()) {
         template = doc.get(keys.get(i));
      } else if (!keys.isEmpty()) {
         template = doc.get(keys.get(0));
      }
      if (template == null) {
         status.setText("Nothing to copy from -- the document is empty");
         return;
      }
      Object copy = defs.xml().read(new XmlWriter(defs.xml()).write(template));
      doc.put(key, copy);
      dirty = true;
      refresh(newIndexOf(key));
      status.setText("Added " + label(key) + " as a copy -- edit and Apply");
   }

   private int newIndexOf(int key) {
      List<Integer> sorted = new ArrayList<Integer>();
      for (Object k : doc.keySet()) {
         sorted.add((Integer) k);
      }
      Collections.sort(sorted);
      return sorted.indexOf(key);
   }

   private void removeEntry() {
      int i = list.getSelectedIndex();
      if (i < 0 || i >= keys.size()) {
         status.setText("Select an entry first");
         return;
      }
      int key = keys.get(i);
      if (JOptionPane.showConfirmDialog(this,
            "Remove entry " + label(key) + "?",
            "Remove entry", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
         return;
      }
      doc.remove(key);
      dirty = true;
      refresh(Math.min(i, doc.size() - 1));
   }

   private void save() {
      try {
         defs.save(sortable(), project.defExtra(file));
         dirty = false;
         status.setText("Saved " + file + " (server-only: restart the server; "
            + "comments in the original file are not kept)");
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Save failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   private TreeMap<Integer, Object> sortable() {
      TreeMap<Integer, Object> sorted = new TreeMap<Integer, Object>();
      for (java.util.Map.Entry<Object, Object> e : doc.entrySet()) {
         sorted.put((Integer) e.getKey(), e.getValue());
      }
      return sorted;
   }
}
