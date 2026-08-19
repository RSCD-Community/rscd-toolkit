package org.rscd.toolkit.modules.items;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import org.rscd.toolkit.io.defs.ItemWieldableDef;

/*
 * Editor for one ItemWieldableDef: on-character look plus combat/skill
 * stats. "sprite" is deliberately labelled "Animation index" here and
 * nowhere else in the codebase calls it that -- README's appearance-system
 * section is explicit that this field indexes the AnimationDef array, not
 * a sprite id, and every other module in this toolkit that touches sprite
 * ids means an actual sprite.
 */
class WieldablePanel extends JPanel {

   private final JSpinner animationIndex = intSpinner();
   private final JSpinner type = intSpinner();
   private final JSpinner wieldPos = intSpinner();
   private final JSpinner armourPoints = intSpinner();
   private final JSpinner weaponAimPoints = intSpinner();
   private final JSpinner weaponPowerPoints = intSpinner();
   private final JSpinner magicPoints = intSpinner();
   private final JSpinner prayerPoints = intSpinner();
   private final JSpinner rangePoints = intSpinner();
   private final JCheckBox femaleOnly = new JCheckBox("Female only");

   private final RequiredStatsTableModel statsModel = new RequiredStatsTableModel();
   private final JComboBox<String> newStatChoice;
   private final JSpinner newStatLevel = intSpinner();

   private ItemWieldableDef current;
   private Runnable onChange;
   private boolean loading;

   WieldablePanel() {
      super(new BorderLayout(8, 8));

      JPanel form = new JPanel(new GridBagLayout());
      GridBagConstraints c = new GridBagConstraints();
      c.insets = new Insets(2, 4, 2, 4);
      c.anchor = GridBagConstraints.WEST;
      int row = 0;
      row = addRow(form, c, row, "Animation index (into AnimationDef, not a sprite id)", animationIndex);
      row = addRow(form, c, row, "Type (equip-slot conflict bitmask, see ItemAffectedTypes)", type);
      row = addRow(form, c, row, "Wield position", wieldPos);
      row = addRow(form, c, row, "Armour points", armourPoints);
      row = addRow(form, c, row, "Weapon aim points", weaponAimPoints);
      row = addRow(form, c, row, "Weapon power points", weaponPowerPoints);
      row = addRow(form, c, row, "Magic points", magicPoints);
      row = addRow(form, c, row, "Prayer points", prayerPoints);
      row = addRow(form, c, row, "Range points", rangePoints);

      c.gridx = 0;
      c.gridy = row++;
      c.gridwidth = 2;
      form.add(femaleOnly, c);
      c.gridwidth = 1;

      newStatChoice = new JComboBox<String>(RscStats.NAMES);
      JPanel statsAdd = new JPanel();
      statsAdd.add(new JLabel("Add/edit:"));
      statsAdd.add(newStatChoice);
      statsAdd.add(new JLabel("level"));
      statsAdd.add(newStatLevel);
      JButton addStat = new JButton("Set");
      JButton removeStat = new JButton("Remove selected");
      statsAdd.add(addStat);
      statsAdd.add(removeStat);

      JTable statsTable = new JTable(statsModel);
      statsTable.setFillsViewportHeight(true);

      JPanel statsPanel = new JPanel(new BorderLayout(4, 4));
      statsPanel.setBorder(BorderFactory.createTitledBorder("Required stats"));
      statsPanel.add(new JScrollPane(statsTable), BorderLayout.CENTER);
      statsPanel.add(statsAdd, BorderLayout.SOUTH);

      add(form, BorderLayout.NORTH);
      add(statsPanel, BorderLayout.CENTER);

      addStat.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            statsModel.addRow(newStatChoice.getSelectedIndex(),
               ((Number) newStatLevel.getValue()).intValue());
            commitStats();
         }
      });
      removeStat.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            int r = statsTable.getSelectedRow();
            if (r >= 0) {
               statsModel.removeRow(r);
               commitStats();
            }
         }
      });
      statsModel.addTableModelListener(new javax.swing.event.TableModelListener() {
         public void tableChanged(javax.swing.event.TableModelEvent e) {
            if (!loading) {
               commitStats();
            }
         }
      });

      ChangeListener fieldListener = new ChangeListener() {
         public void stateChanged(ChangeEvent e) {
            if (!loading) {
               commit();
            }
         }
      };
      animationIndex.addChangeListener(fieldListener);
      type.addChangeListener(fieldListener);
      wieldPos.addChangeListener(fieldListener);
      armourPoints.addChangeListener(fieldListener);
      weaponAimPoints.addChangeListener(fieldListener);
      weaponPowerPoints.addChangeListener(fieldListener);
      magicPoints.addChangeListener(fieldListener);
      prayerPoints.addChangeListener(fieldListener);
      rangePoints.addChangeListener(fieldListener);
      femaleOnly.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            if (!loading) {
               commit();
            }
         }
      });
   }

   void setOnChange(Runnable onChange) {
      this.onChange = onChange;
   }

   void show(ItemWieldableDef def) {
      loading = true;
      current = def;
      animationIndex.setValue(Integer.valueOf(def.sprite));
      type.setValue(Integer.valueOf(def.type));
      wieldPos.setValue(Integer.valueOf(def.getWieldPos()));
      armourPoints.setValue(Integer.valueOf(def.armourPoints));
      weaponAimPoints.setValue(Integer.valueOf(def.weaponAimPoints));
      weaponPowerPoints.setValue(Integer.valueOf(def.weaponPowerPoints));
      magicPoints.setValue(Integer.valueOf(def.magicPoints));
      prayerPoints.setValue(Integer.valueOf(def.prayerPoints));
      rangePoints.setValue(Integer.valueOf(def.rangePoints));
      femaleOnly.setSelected(def.femaleOnly());
      statsModel.load(def.requiredStats);
      loading = false;
   }

   private void commit() {
      if (current == null) {
         return;
      }
      current.sprite = ((Number) animationIndex.getValue()).intValue();
      current.type = ((Number) type.getValue()).intValue();
      current.setWieldPos(((Number) wieldPos.getValue()).intValue());
      current.armourPoints = ((Number) armourPoints.getValue()).intValue();
      current.weaponAimPoints = ((Number) weaponAimPoints.getValue()).intValue();
      current.weaponPowerPoints = ((Number) weaponPowerPoints.getValue()).intValue();
      current.magicPoints = ((Number) magicPoints.getValue()).intValue();
      current.prayerPoints = ((Number) prayerPoints.getValue()).intValue();
      current.rangePoints = ((Number) rangePoints.getValue()).intValue();
      current.setFemaleOnly(femaleOnly.isSelected());
      if (onChange != null) {
         onChange.run();
      }
   }

   private void commitStats() {
      if (current == null) {
         return;
      }
      current.requiredStats = statsModel.toMap();
      if (onChange != null) {
         onChange.run();
      }
   }

   private static JSpinner intSpinner() {
      return new JSpinner(new SpinnerNumberModel(0, Integer.MIN_VALUE, Integer.MAX_VALUE, 1));
   }

   private static int addRow(JPanel form, GridBagConstraints c, int row, String label, JSpinner field) {
      c.gridx = 0;
      c.gridy = row;
      form.add(new JLabel(label), c);
      c.gridx = 1;
      form.add(field, c);
      return row + 1;
   }
}
