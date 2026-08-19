package org.rscd.toolkit.modules.animations;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.rscd.toolkit.io.defs.ItemDef;

/*
 * Which items wear this animation index -- and, since a world can't actually
 * be built without pointing new items at their animations, the place to
 * link/unlink that from. ItemWieldableDef.sprite is an index into this very
 * array (README's appearance-system section); linking sets it, unlinking
 * clears it back to 0 ("nothing equipped").
 *
 * Writes go through AnimationsData.linkItemToAnimation()/unlinkItem(), which
 * merge onto the CURRENT on-disk ItemWieldableDef.xml.gz at save time rather
 * than overwriting it wholesale -- Items' own WieldablePanel edits this same
 * file independently, see that method's doc comment.
 */
class UsedByPanel extends JPanel {

   private static final String[] SLOT_LABELS = {
      "0 (head)", "1 (body)", "2 (legs)", "3", "4", "5", "6", "7", "8", "9", "10", "11"
   };

   private final DefaultListModel<String> usedByModel = new DefaultListModel<String>();
   private final JList<String> usedByList = new JList<String>(usedByModel);
   private final JButton unlink = new JButton("Unlink selected");

   private final JTextField itemFilter = new JTextField();
   private final DefaultListModel<String> matchModel = new DefaultListModel<String>();
   private final JList<String> matchList = new JList<String>(matchModel);
   private final JComboBox<String> slotPicker = new JComboBox<String>(SLOT_LABELS);
   private final JButton link = new JButton("Link selected item to this animation");

   private AnimationsData data;
   private int animationIndex = -1;
   private int[] currentItemIds = new int[0];
   private Runnable onChange;

   UsedByPanel() {
      super(new BorderLayout(4, 4));
      setBorder(BorderFactory.createTitledBorder("Used by (ItemWieldableDef.sprite - 1 == this index)"));

      usedByList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      JPanel usedByPanel = new JPanel(new BorderLayout(4, 4));
      usedByPanel.add(new JScrollPane(usedByList), BorderLayout.CENTER);
      usedByPanel.add(unlink, BorderLayout.SOUTH);

      matchList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      JPanel linkControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
      linkControls.add(new JLabel("Wield slot:"));
      linkControls.add(slotPicker);
      linkControls.add(link);

      JPanel linkPanel = new JPanel(new BorderLayout(4, 4));
      linkPanel.setBorder(BorderFactory.createTitledBorder("Link an item"));
      linkPanel.add(itemFilter, BorderLayout.NORTH);
      linkPanel.add(new JScrollPane(matchList), BorderLayout.CENTER);
      linkPanel.add(linkControls, BorderLayout.SOUTH);

      add(usedByPanel, BorderLayout.CENTER);
      add(linkPanel, BorderLayout.SOUTH);

      itemFilter.getDocument().addDocumentListener(new DocumentListener() {
         public void insertUpdate(DocumentEvent e) { refreshMatches(); }
         public void removeUpdate(DocumentEvent e) { refreshMatches(); }
         public void changedUpdate(DocumentEvent e) { refreshMatches(); }
      });

      unlink.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            int row = usedByList.getSelectedIndex();
            if (row < 0 || row >= currentItemIds.length) {
               return;
            }
            data.unlinkItem(currentItemIds[row]);
            refresh();
            fireChange();
         }
      });

      link.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            doLink();
         }
      });
   }

   void setOnChange(Runnable onChange) {
      this.onChange = onChange;
   }

   void show(int animationIndex, AnimationsData data) {
      this.data = data;
      this.animationIndex = animationIndex;
      itemFilter.setText("");
      refresh();
   }

   private void refresh() {
      currentItemIds = data.usedByIds(animationIndex);
      usedByModel.clear();
      if (currentItemIds.length == 0) {
         usedByModel.addElement("(no items)");
      } else {
         for (int id : currentItemIds) {
            usedByModel.addElement(id + "  " + data.itemName(id));
         }
      }
      refreshMatches();
   }

   private void refreshMatches() {
      matchModel.clear();
      if (data == null) {
         return;
      }
      ItemDef[] items = data.items();
      if (items == null) {
         return;
      }
      String query = itemFilter.getText().trim().toLowerCase();
      List<String> matches = new ArrayList<String>();
      for (int id = 0; id < items.length; id++) {
         String name = items[id].name;
         if (name == null || "Unused".equals(name)) {
            continue;
         }
         if (query.isEmpty() || name.toLowerCase().contains(query)) {
            matches.add(id + "  " + name);
            if (matches.size() >= 200) {
               break; // plain UI cap, not a data limit -- narrow the search to find more
            }
         }
      }
      for (String m : matches) {
         matchModel.addElement(m);
      }
   }

   private void doLink() {
      String selected = matchList.getSelectedValue();
      if (selected == null) {
         JOptionPane.showMessageDialog(this, "Pick an item to link first.");
         return;
      }
      int itemId = Integer.parseInt(selected.substring(0, selected.indexOf(' ')));

      Integer existing = data.currentAnimationIndexFor(itemId);
      if (existing != null && existing.intValue() != animationIndex) {
         String existingName = existing.intValue() < data.animations().length
            ? data.animations()[existing.intValue()].name : "?";
         int choice = JOptionPane.showConfirmDialog(this,
            data.itemName(itemId) + " is currently linked to animation " + existing
               + " (\"" + existingName + "\"). Reassign it to this animation instead?",
            "rscd-toolkit", JOptionPane.YES_NO_OPTION);
         if (choice != JOptionPane.YES_OPTION) {
            return;
         }
      }

      data.linkItemToAnimation(itemId, animationIndex, slotPicker.getSelectedIndex());
      refresh();
      fireChange();
   }

   private void fireChange() {
      if (onChange != null) {
         onChange.run();
      }
   }
}
