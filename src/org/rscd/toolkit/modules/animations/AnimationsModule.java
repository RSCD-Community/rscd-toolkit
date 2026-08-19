package org.rscd.toolkit.modules.animations;

import java.awt.BorderLayout;
import java.awt.Color;
import java.io.IOException;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import org.rscd.toolkit.Module;
import org.rscd.toolkit.io.defs.AnimationDef;
import org.rscd.toolkit.project.ServerProject;

/*
 * AnimationDef editor tab. cache_data/Animations.xml.data is cache-only (see
 * README) -- there is no server-side twin to keep synchronised, unlike Items.
 *
 * Append-only, same as ItemsModule.newItem: the array is positional, and
 * every ItemWieldableDef.sprite after an insertion point would shift, so
 * this module offers no way to insert or delete, only append and duplicate.
 */
public class AnimationsModule implements Module {

   private AnimationsData data;
   private JComponent ui;

   public String name() {
      return "Animations";
   }

   public JComponent ui(ServerProject project) {
      if (ui != null) {
         return ui;
      }

      data = new AnimationsData(project);
      try {
         data.load();
      } catch (IOException e) {
         ui = new JLabel("Could not load Animations.xml.data: " + e.getMessage(), SwingConstants.CENTER);
         return ui;
      }
      try {
         data.loadUsedByIndex();
      } catch (IOException e) {
         // Non-fatal: the used-by panel just stays empty rather than blocking the tab.
         System.err.println("AnimationsModule: could not load items for used-by index: " + e);
      }

      final AnimationsTableModel tableModel = new AnimationsTableModel();
      tableModel.setAnimations(data.animations());

      final JTable table = new JTable(tableModel);
      table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      table.getColumnModel().getColumn(AnimationsTableModel.COL_COLOUR)
         .setCellRenderer(new ColourSwatchRenderer());

      final AnimationDetailPanel detail = new AnimationDetailPanel();
      final UsedByPanel usedBy = new UsedByPanel();
      final AnimationFramesPanel frames = new AnimationFramesPanel();
      final AnimationPreviewPanel preview = new AnimationPreviewPanel();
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
               data.refreshWieldableLinks();
               detail.show(row, tableModel.at(row));
               usedBy.show(row, data);
               frames.show(tableModel.at(row), data);
               preview.show(tableModel.at(row), data);
            }
         }
      });
      usedBy.setOnChange(new Runnable() {
         public void run() {
            preview.show(tableModel.at(table.getSelectedRow()), data);
         }
      });

      JButton newAnimation = new JButton("New animation");
      newAnimation.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            String name = JOptionPane.showInputDialog(ui, "Name for new animation:");
            if (name == null) {
               return;
            }
            data.appendNew(name);
            int newIndex = data.newIndex() - 1;
            tableModel.setAnimations(data.animations());
            selectIndex(table, tableModel, newIndex);
         }
      });

      JButton duplicate = new JButton("Duplicate selected as new colour variant");
      duplicate.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            int row = table.getSelectedRow();
            if (row < 0) {
               JOptionPane.showMessageDialog(ui, "Select an animation to duplicate first.");
               return;
            }
            Color current = new Color(tableModel.at(row).charColour);
            Color chosen = javax.swing.JColorChooser.showDialog(ui, "New colour variant", current);
            if (chosen == null) {
               return;
            }
            data.duplicateAsVariant(row, chosen.getRGB() & 0xFFFFFF);
            int newIndex = data.newIndex() - 1;
            tableModel.setAnimations(data.animations());
            selectIndex(table, tableModel, newIndex);
         }
      });

      JButton splitButton = new JButton("Split into own frames...");
      splitButton.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            int row = table.getSelectedRow();
            if (row < 0) {
               JOptionPane.showMessageDialog(ui, "Select an animation first.");
               return;
            }
            AnimationDef source = tableModel.at(row);
            if (!data.isShared(source)) {
               JOptionPane.showMessageDialog(ui,
                  "\"" + source.name + "\" doesn't share its frames with any other animation -- nothing to split.");
               return;
            }
            String name = JOptionPane.showInputDialog(ui,
               "\"" + source.name + "\" currently shares its frames with every other animation of that name.\n"
                  + "Give the split-off copy its own unique name -- from then on its frames are private:",
               source.name + "2");
            if (name == null) {
               return;
            }
            if (name.trim().isEmpty() || data.nameInUse(name)) {
               JOptionPane.showMessageDialog(ui, "Name is blank or already in use.", "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
               return;
            }
            AnimationDef fresh;
            try {
               fresh = data.splitIntoOwnBlock(source, name);
            } catch (IOException ex) {
               JOptionPane.showMessageDialog(ui, "Split failed: " + ex, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
               return;
            }
            int newIndex = data.newIndex() - 1;
            tableModel.setAnimations(data.animations());
            selectIndex(table, tableModel, newIndex);
            JOptionPane.showMessageDialog(ui,
               "Created \"" + fresh.name + "\" at animation index " + newIndex + " with its own copy of the frames.\n"
                  + "Editing its frames from here on no longer affects \"" + source.name + "\".\n\n"
                  + "To make an item actually use this instead of the old shared frames, open that item in\n"
                  + "Items -> Wieldable and set \"Animation index\" to " + (newIndex + 1) + ".",
               "rscd-toolkit", JOptionPane.INFORMATION_MESSAGE);
         }
      });

      JButton save = new JButton("Save");
      save.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            try {
               data.save();
               data.saveFrames();
               data.saveWieldableLinks();
               JOptionPane.showMessageDialog(ui, "Saved.", "rscd-toolkit", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
               JOptionPane.showMessageDialog(ui,
                  "Save failed: " + ex, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
            }
         }
      });

      JPanel buttons = new JPanel();
      buttons.add(newAnimation);
      buttons.add(duplicate);
      buttons.add(splitButton);

      JPanel left = new JPanel(new BorderLayout(4, 4));
      left.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
      left.add(new JScrollPane(table), BorderLayout.CENTER);
      left.add(buttons, BorderLayout.SOUTH);

      JTabbedPane tabs = new JTabbedPane();
      tabs.addTab("Frames", frames);
      tabs.addTab("Used by", usedBy);
      tabs.addTab("Preview", preview);

      JPanel right = new JPanel(new BorderLayout(4, 4));
      right.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
      right.add(detail, BorderLayout.NORTH);
      right.add(tabs, BorderLayout.CENTER);
      right.add(save, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
      split.setDividerLocation(500);
      ui = split;

      if (tableModel.getRowCount() > 0) {
         table.setRowSelectionInterval(0, 0);
      }
      return ui;
   }

   private static void selectIndex(JTable table, AnimationsTableModel tableModel, int index) {
      if (index >= 0 && index < tableModel.getRowCount()) {
         table.setRowSelectionInterval(index, index);
         table.scrollRectToVisible(table.getCellRect(index, 0, true));
      }
   }

   public boolean dirty() {
      return data != null && (data.dirty() || data.framesDirty() || data.wieldableLinksDirty());
   }

   /** For the headless smoke test -- the data model without any Swing construction. */
   AnimationsData data() {
      return data;
   }
}
