package org.rscd.toolkit.modules.defs;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.DefaultTableModel;

/*
 * The building blocks of the extras editors: a ValueEditor is a Swing
 * component that shows one value and can build it back from the UI. The
 * factory composes them recursively from a def class's declared fields --
 * scalars become text fields (booleans checkboxes), flat record collections
 * become tables, and a collection whose element itself holds a collection
 * (only ObjectFishingDef[] today) becomes a list with a nested record form.
 *
 * ArrayList fields erase their element type, so the ELEMENT table below maps
 * "Class#field" to the element class for the three loot-list shapes.
 */
final class ValueEditors {

   interface ValueEditor {
      JComponent ui();

      void show(Object value);

      /** Build the value back from the UI. Throws with a human message on bad input. */
      Object take() throws Exception;
   }

   private static final Map<String, Class<?>> ELEMENT = new HashMap<String, Class<?>>();
   static {
      ELEMENT.put("NpcPickpocketDef#loot", org.rscd.toolkit.io.defs.extras.ThievingLoot.class);
      ELEMENT.put("ObjectChestDef#loot", org.rscd.toolkit.io.defs.extras.ThievingLoot.class);
      ELEMENT.put("ObjectStallDef#loot", org.rscd.toolkit.io.defs.extras.ThievingLoot.class);
      ELEMENT.put("ChestLootDef#items", org.rscd.toolkit.io.defs.ItemDropDef.class);
      ELEMENT.put("ChestLootDef#choice", org.rscd.toolkit.io.defs.ItemDropDef.class);
   }

   private ValueEditors() {
   }

   static List<Field> fieldsOf(Class<?> type) {
      List<Field> out = new ArrayList<Field>();
      for (Field f : type.getDeclaredFields()) {
         if (!Modifier.isStatic(f.getModifiers())) {
            f.setAccessible(true);
            out.add(f);
         }
      }
      return out;
   }

   private static boolean scalar(Class<?> t) {
      return t == int.class || t == double.class || t == boolean.class || t == String.class;
   }

   private static boolean flat(Class<?> record) {
      for (Field f : fieldsOf(record)) {
         if (!scalar(f.getType())) {
            return false;
         }
      }
      return true;
   }

   /** Editor for one field of a record. */
   static ValueEditor forField(Class<?> owner, Field f) {
      Class<?> t = f.getType();
      if (t == int.class || t == double.class || t == String.class) {
         return new TextEditor(t);
      }
      if (t == boolean.class) {
         return new BoolEditor();
      }
      Class<?> element;
      boolean asArray = t.isArray();
      if (asArray) {
         element = t.getComponentType();
      } else {
         element = ELEMENT.get(owner.getSimpleName() + "#" + f.getName());
         if (element == null) {
            throw new IllegalArgumentException(owner.getSimpleName() + "." + f.getName()
               + ": no element class registered");
         }
      }
      if (element == int.class) {
         return new IntListEditor();
      }
      return flat(element)
         ? new TableEditor(element, asArray)
         : new DeepListEditor(element, asArray);
   }

   /** int or String in a text field. */
   static final class TextEditor implements ValueEditor {
      private final Class<?> type;
      private final JTextField field = new JTextField(14);

      TextEditor(Class<?> type) {
         this.type = type;
      }

      public JComponent ui() {
         return field;
      }

      public void show(Object v) {
         field.setText(v == null ? "" : String.valueOf(v));
      }

      public Object take() {
         String text = field.getText().trim();
         if (type == int.class) {
            return Integer.valueOf(text);
         }
         if (type == double.class) {
            return Double.valueOf(text);
         }
         return field.getText();
      }
   }

   static final class BoolEditor implements ValueEditor {
      private final JCheckBox box = new JCheckBox();

      public JComponent ui() {
         return box;
      }

      public void show(Object v) {
         box.setSelected(Boolean.TRUE.equals(v));
      }

      public Object take() {
         return Boolean.valueOf(box.isSelected());
      }
   }

   /** int[] as comma-separated text (ItemAffectedTypes values). */
   static final class IntListEditor implements ValueEditor {
      private final JTextField field = new JTextField(20);

      public JComponent ui() {
         return field;
      }

      public void show(Object v) {
         if (v == null) {
            field.setText("");
            return;
         }
         StringBuilder sb = new StringBuilder();
         for (int i = 0; i < Array.getLength(v); i++) {
            if (sb.length() > 0) {
               sb.append(", ");
            }
            sb.append(Array.getInt(v, i));
         }
         field.setText(sb.toString());
      }

      public Object take() {
         String text = field.getText().trim();
         if (text.isEmpty()) {
            return new int[0];
         }
         String[] parts = text.split(",");
         int[] out = new int[parts.length];
         for (int i = 0; i < parts.length; i++) {
            out[i] = Integer.parseInt(parts[i].trim());
         }
         return out;
      }
   }

   /** A record with only scalar fields, or a collection of them, as a table. */
   static final class TableEditor implements ValueEditor {
      private final Class<?> element;
      private final boolean asArray;
      private final List<Field> fields;
      private final DefaultTableModel model;
      private final JTable table;
      private final JPanel panel = new JPanel(new BorderLayout(2, 2));

      TableEditor(Class<?> element, boolean asArray) {
         this.element = element;
         this.asArray = asArray;
         this.fields = fieldsOf(element);
         String[] cols = new String[fields.size()];
         for (int i = 0; i < cols.length; i++) {
            cols[i] = fields.get(i).getName();
         }
         model = new DefaultTableModel(cols, 0);
         table = new JTable(model);
         table.setPreferredScrollableViewportSize(new java.awt.Dimension(320, 90));
         JPanel buttons = new JPanel();
         buttons.setLayout(new BoxLayout(buttons, BoxLayout.X_AXIS));
         buttons.add(smallButton("+ row", new Runnable() {
            public void run() {
               Object[] blank = new Object[fields.size()];
               for (int i = 0; i < blank.length; i++) {
                  blank[i] = fields.get(i).getType() == String.class ? "" : "0";
               }
               model.addRow(blank);
            }
         }));
         buttons.add(smallButton("- row", new Runnable() {
            public void run() {
               int row = table.getSelectedRow();
               if (row < 0) {
                  row = model.getRowCount() - 1;
               }
               if (row >= 0) {
                  if (table.isEditing()) {
                     table.getCellEditor().stopCellEditing();
                  }
                  model.removeRow(row);
               }
            }
         }));
         buttons.add(Box.createHorizontalGlue());
         panel.add(new JScrollPane(table), BorderLayout.CENTER);
         panel.add(buttons, BorderLayout.SOUTH);
      }

      public JComponent ui() {
         return panel;
      }

      public void show(Object v) {
         model.setRowCount(0);
         if (v == null) {
            return;
         }
         List<Object> items = new ArrayList<Object>();
         if (v.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(v); i++) {
               items.add(Array.get(v, i));
            }
         } else {
            items.addAll((java.util.Collection<?>) v);
         }
         for (Object item : items) {
            Object[] row = new Object[fields.size()];
            for (int i = 0; i < row.length; i++) {
               try {
                  row[i] = String.valueOf(fields.get(i).get(item));
               } catch (Exception e) {
                  row[i] = "";
               }
            }
            model.addRow(row);
         }
      }

      public Object take() throws Exception {
         if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
         }
         List<Object> out = new ArrayList<Object>();
         for (int r = 0; r < model.getRowCount(); r++) {
            Object item = element.getDeclaredConstructor().newInstance();
            for (int c = 0; c < fields.size(); c++) {
               Field f = fields.get(c);
               String text = String.valueOf(model.getValueAt(r, c)).trim();
               if (f.getType() == int.class) {
                  f.setInt(item, Integer.parseInt(text));
               } else if (f.getType() == double.class) {
                  f.setDouble(item, Double.parseDouble(text));
               } else if (f.getType() == boolean.class) {
                  f.setBoolean(item, Boolean.parseBoolean(text));
               } else {
                  f.set(item, text);
               }
            }
            out.add(item);
         }
         if (!asArray) {
            return new ArrayList<Object>(out);
         }
         Object arr = Array.newInstance(element, out.size());
         for (int i = 0; i < out.size(); i++) {
            Array.set(arr, i, out.get(i));
         }
         return arr;
      }
   }

   /** A full form for one record: label + field editor per declared field. */
   static final class RecordEditor implements ValueEditor {
      private final Class<?> type;
      private final List<Field> fields;
      private final List<ValueEditor> editors = new ArrayList<ValueEditor>();
      private final JPanel panel = new JPanel(new GridBagLayout());

      RecordEditor(Class<?> type) {
         this.type = type;
         this.fields = fieldsOf(type);
         GridBagConstraints c = new GridBagConstraints();
         c.insets = new Insets(2, 4, 2, 4);
         c.anchor = GridBagConstraints.NORTHWEST;
         for (int i = 0; i < fields.size(); i++) {
            ValueEditor editor = forField(type, fields.get(i));
            editors.add(editor);
            c.gridx = 0;
            c.gridy = i;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            panel.add(new JLabel(fields.get(i).getName() + ":"), c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            panel.add(editor.ui(), c);
         }
         c.gridx = 0;
         c.gridy = fields.size();
         c.gridwidth = 2;
         c.weighty = 1;
         panel.add(new JLabel(" "), c);
      }

      public JComponent ui() {
         return panel;
      }

      public void show(Object v) {
         for (int i = 0; i < fields.size(); i++) {
            try {
               editors.get(i).show(v == null ? null : fields.get(i).get(v));
            } catch (Exception e) {
               editors.get(i).show(null);
            }
         }
      }

      public Object take() throws Exception {
         Object out = type.getDeclaredConstructor().newInstance();
         for (int i = 0; i < fields.size(); i++) {
            Field f = fields.get(i);
            try {
               f.set(out, editors.get(i).take());
            } catch (Exception e) {
               throw new IllegalArgumentException(f.getName() + ": " + e.getMessage());
            }
         }
         return out;
      }
   }

   /**
    * A collection whose element has non-scalar fields (ObjectFishingDef[]):
    * a list of elements on the left, a nested RecordEditor on the right.
    */
   static final class DeepListEditor implements ValueEditor {
      private final Class<?> element;
      private final boolean asArray;
      private final RecordEditor form;
      private final List<Object> items = new ArrayList<Object>();
      private final DefaultListModel<String> listModel = new DefaultListModel<String>();
      private final JList<String> list = new JList<String>(listModel);
      private final JPanel panel = new JPanel(new BorderLayout(4, 4));
      private int shown = -1;

      DeepListEditor(Class<?> element, boolean asArray) {
         this.element = element;
         this.asArray = asArray;
         this.form = new RecordEditor(element);
         list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
         list.addListSelectionListener(new ListSelectionListener() {
            public void valueChanged(ListSelectionEvent e) {
               if (!e.getValueIsAdjusting()) {
                  select(list.getSelectedIndex());
               }
            }
         });
         JPanel buttons = new JPanel();
         buttons.setLayout(new BoxLayout(buttons, BoxLayout.X_AXIS));
         buttons.add(smallButton("+ " + element.getSimpleName(), new Runnable() {
            public void run() {
               try {
                  items.add(element.getDeclaredConstructor().newInstance());
                  refresh(items.size() - 1);
               } catch (Exception ignored) {
               }
            }
         }));
         buttons.add(smallButton("- selected", new Runnable() {
            public void run() {
               int i = list.getSelectedIndex();
               if (i >= 0) {
                  shown = -1;
                  items.remove(i);
                  refresh(Math.min(i, items.size() - 1));
               }
            }
         }));
         buttons.add(Box.createHorizontalGlue());
         JPanel left = new JPanel(new BorderLayout(2, 2));
         JScrollPane scroll = new JScrollPane(list);
         scroll.setPreferredSize(new java.awt.Dimension(140, 120));
         left.add(scroll, BorderLayout.CENTER);
         left.add(buttons, BorderLayout.SOUTH);
         panel.setBorder(BorderFactory.createEtchedBorder());
         panel.add(left, BorderLayout.WEST);
         panel.add(form.ui(), BorderLayout.CENTER);
      }

      public JComponent ui() {
         return panel;
      }

      private void select(int i) {
         if (shown >= 0 && shown < items.size()) {
            try {
               items.set(shown, form.take());
            } catch (Exception keepOldValue) {
            }
         }
         shown = i;
         form.show(i >= 0 && i < items.size() ? items.get(i) : null);
      }

      private void refresh(int select) {
         listModel.clear();
         for (int i = 0; i < items.size(); i++) {
            listModel.addElement(element.getSimpleName() + " " + i);
         }
         if (select >= 0) {
            list.setSelectedIndex(select);
         } else {
            shown = -1;
            form.show(null);
         }
      }

      public void show(Object v) {
         shown = -1;
         items.clear();
         if (v != null) {
            for (int i = 0; i < Array.getLength(v); i++) {
               items.add(Array.get(v, i));
            }
         }
         refresh(items.isEmpty() ? -1 : 0);
      }

      public Object take() throws Exception {
         if (shown >= 0 && shown < items.size()) {
            items.set(shown, form.take());
         }
         if (!asArray) {
            return new ArrayList<Object>(items);
         }
         Object arr = Array.newInstance(element, items.size());
         for (int i = 0; i < items.size(); i++) {
            Array.set(arr, i, items.get(i));
         }
         return arr;
      }
   }

   static JButton smallButton(String label, final Runnable action) {
      JButton b = new JButton(label);
      b.setMargin(new Insets(1, 4, 1, 4));
      b.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            action.run();
         }
      });
      return b;
   }
}
