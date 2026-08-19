package org.rscd.toolkit.modules.world;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.rscd.toolkit.io.defs.GameObjectDef;
import org.rscd.toolkit.io.defs.GameObjectLoc;

/*
 * Place/remove/edit GameObjectLoc entries -- the scenery (trees, rocks,
 * fences...) and wall/door objects that were previously only viewable as a
 * read-only overlay (WorldModule.loadObjectLocs()). direction/type ranges
 * mirror what World.java's registerObject()/registerDoor() actually accept
 * (type 0 == scenery, direction 0/2/4/6; type 1 == wall/door, direction
 * 0/1/2/3) -- not a full range picker, since anything outside those values
 * is silently ignored by the server at load time anyway.
 */
final class ObjectPlacementPanel extends JPanel {

   private static final String[] SCENERY_DIRECTIONS = {"0", "2", "4", "6"};
   private static final String[] WALL_DIRECTIONS = {"0", "1", "2", "3"};

   /*
    * WorldModule owns the clicked-tile coordinate (this panel never sees map
    * clicks), so placement itself is pulled via the selectedDefId()/
    * selectedDirection()/selectedType() getters below rather than pushed
    * through this interface -- only the two actions this panel's own
    * controls can trigger without a tile in hand are callbacks.
    */
   interface Listener {
      void removeSelected();

      void directionEdited(int newDirection);
   }

   private final JTextField defFilter = new JTextField();
   private final DefaultListModel<String> defModel = new DefaultListModel<String>();
   private final JList<String> defList = new JList<String>(defModel);
   private final JCheckBox wallType = new JCheckBox("Wall/door object (type 1)");
   private final JComboBox<String> placeDirection = new JComboBox<String>(SCENERY_DIRECTIONS);
   private final JToggleButton placeMode = new JToggleButton("Place mode -- click the map to add");

   private final JLabel selLabel = new JLabel("(click a placed object on the map to select it)");
   private final JComboBox<String> selDirection = new JComboBox<String>(SCENERY_DIRECTIONS);
   private final JButton removeButton = new JButton("Remove selected object");

   private GameObjectDef[] defs;
   private boolean loadingSelection;
   private Listener listener;

   ObjectPlacementPanel() {
      super(new BorderLayout(4, 4));
      setBorder(BorderFactory.createTitledBorder("Objects (GameObjectLoc)"));

      defList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      JPanel palette = new JPanel(new BorderLayout(4, 4));
      palette.setBorder(BorderFactory.createTitledBorder("Place an object"));
      palette.add(defFilter, BorderLayout.NORTH);
      palette.add(new JScrollPane(defList), BorderLayout.CENTER);

      JPanel placeControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
      placeControls.add(wallType);
      placeControls.add(new JLabel("Direction:"));
      placeControls.add(placeDirection);
      JPanel placeBottom = new JPanel(new BorderLayout(4, 4));
      placeBottom.add(placeControls, BorderLayout.NORTH);
      placeBottom.add(placeMode, BorderLayout.SOUTH);
      palette.add(placeBottom, BorderLayout.SOUTH);

      JPanel selection = new JPanel(new BorderLayout(4, 4));
      selection.setBorder(BorderFactory.createTitledBorder("Selected object"));
      selection.add(selLabel, BorderLayout.NORTH);
      JPanel selControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
      selControls.add(new JLabel("Direction:"));
      selControls.add(selDirection);
      selControls.add(removeButton);
      selection.add(selControls, BorderLayout.SOUTH);

      add(palette, BorderLayout.CENTER);
      add(selection, BorderLayout.SOUTH);

      defFilter.getDocument().addDocumentListener(new DocumentListener() {
         public void insertUpdate(DocumentEvent e) { refreshMatches(); }
         public void removeUpdate(DocumentEvent e) { refreshMatches(); }
         public void changedUpdate(DocumentEvent e) { refreshMatches(); }
      });
      wallType.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            placeDirection.setModel(new javax.swing.DefaultComboBoxModel<String>(
               wallType.isSelected() ? WALL_DIRECTIONS : SCENERY_DIRECTIONS));
         }
      });

      selDirection.setEnabled(false);
      removeButton.setEnabled(false);
      selDirection.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (loadingSelection || listener == null) {
               return;
            }
            String v = (String) selDirection.getSelectedItem();
            if (v != null) {
               listener.directionEdited(Integer.parseInt(v));
            }
         }
      });
      removeButton.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (listener != null) {
               listener.removeSelected();
            }
         }
      });
   }

   void setListener(Listener listener) {
      this.listener = listener;
   }

   void setDefs(GameObjectDef[] defs) {
      this.defs = defs;
      refreshMatches();
   }

   boolean isPlaceModeActive() {
      return placeMode.isSelected();
   }

   /** -1 if nothing is picked in the palette list. */
   int selectedDefId() {
      String selected = defList.getSelectedValue();
      if (selected == null) {
         return -1;
      }
      return Integer.parseInt(selected.substring(0, selected.indexOf(' ')));
   }

   int selectedDirection() {
      String v = (String) placeDirection.getSelectedItem();
      return v == null ? 0 : Integer.parseInt(v);
   }

   int selectedType() {
      return wallType.isSelected() ? 1 : 0;
   }

   /** Called after a successful place/remove/edit so the map's selection highlight stays in sync. */
   void showSelected(GameObjectLoc loc) {
      loadingSelection = true;
      try {
         if (loc == null) {
            selLabel.setText("(click a placed object on the map to select it)");
            selDirection.setEnabled(false);
            removeButton.setEnabled(false);
            return;
         }
         String name = nameFor(loc.id);
         selLabel.setText(loc.id + "  " + name + "   at (" + loc.x + ", " + loc.y + ")"
            + "   type " + loc.type);
         String[] range = loc.type == 1 ? WALL_DIRECTIONS : SCENERY_DIRECTIONS;
         selDirection.setModel(new javax.swing.DefaultComboBoxModel<String>(range));
         selDirection.setSelectedItem(String.valueOf(loc.direction));
         selDirection.setEnabled(true);
         removeButton.setEnabled(true);
      } finally {
         loadingSelection = false;
      }
   }

   private String nameFor(int id) {
      if (defs == null || id < 0 || id >= defs.length || defs[id].name == null) {
         return "?";
      }
      return defs[id].name;
   }

   private void refreshMatches() {
      defModel.clear();
      if (defs == null) {
         return;
      }
      String query = defFilter.getText().trim().toLowerCase();
      List<String> matches = new ArrayList<String>();
      for (int id = 0; id < defs.length; id++) {
         String name = defs[id].name;
         if (name == null) {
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
         defModel.addElement(m);
      }
   }
}
