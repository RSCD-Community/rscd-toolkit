package org.rscd.toolkit.modules.animations;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.rscd.toolkit.io.defs.AnimationDef;

/*
 * Editor for one AnimationDef entry. Fields write back into the live def
 * object immediately, same pattern as ItemDetailPanel in the Items module --
 * no separate commit step to forget.
 */
class AnimationDetailPanel extends JPanel {

   private final JLabel indexLabel = new JLabel();
   private final JTextField name = new JTextField();
   private final JSpinner charColour = new JSpinner(new SpinnerNumberModel(0, -16777216, 16777215, 1));
   private final JLabel swatch = new JLabel(" ");
   private final JButton pickColour = new JButton("Pick...");
   private final JSpinner genderModel = intSpinner();
   private final JCheckBox hasA = new JCheckBox("hasA (+3 sprite slots)");
   private final JCheckBox hasF = new JCheckBox("hasF (+9 combat sprite slots)");
   private final JSpinner number = intSpinner();

   private AnimationDef current;
   private boolean loading;
   private Runnable onChange;

   AnimationDetailPanel() {
      super(new BorderLayout());

      JPanel form = new JPanel(new GridBagLayout());
      GridBagConstraints c = new GridBagConstraints();
      c.insets = new Insets(2, 4, 2, 4);
      c.anchor = GridBagConstraints.WEST;
      c.fill = GridBagConstraints.HORIZONTAL;
      int row = 0;

      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel("Index"), c);
      c.gridx = 1; c.weightx = 1;
      form.add(indexLabel, c);
      row++;

      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel("Name"), c);
      c.gridx = 1; c.weightx = 1;
      form.add(name, c);
      row++;

      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel("Colour (charColour, packed RGB)"), c);
      JPanel colourRow = new JPanel(new BorderLayout(4, 0));
      swatch.setOpaque(true);
      swatch.setPreferredSize(new java.awt.Dimension(24, 20));
      swatch.setBorder(BorderFactory.createLineBorder(Color.GRAY));
      colourRow.add(charColour, BorderLayout.CENTER);
      colourRow.add(swatch, BorderLayout.WEST);
      colourRow.add(pickColour, BorderLayout.EAST);
      c.gridx = 1; c.weightx = 1;
      form.add(colourRow, c);
      row++;

      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel("Gender model"), c);
      c.gridx = 1; c.weightx = 1;
      form.add(genderModel, c);
      row++;

      c.gridx = 0; c.gridy = row; c.gridwidth = 2;
      form.add(hasA, c);
      row++;
      c.gridy = row;
      form.add(hasF, c);
      row++;
      c.gridwidth = 1;

      c.gridx = 0; c.gridy = row; c.weightx = 0;
      form.add(new JLabel("Number"), c);
      c.gridx = 1; c.weightx = 1;
      form.add(number, c);
      row++;

      add(form, BorderLayout.NORTH);

      wireListeners();
   }

   void setOnChange(Runnable onChange) {
      this.onChange = onChange;
   }

   void show(int index, AnimationDef def) {
      loading = true;
      current = def;
      indexLabel.setText(String.valueOf(index));
      name.setText(def.name);
      charColour.setValue(Integer.valueOf(def.charColour));
      updateSwatch(def.charColour);
      genderModel.setValue(Integer.valueOf(def.genderModel));
      hasA.setSelected(def.hasA);
      hasF.setSelected(def.hasF);
      number.setValue(Integer.valueOf(def.number));
      loading = false;
   }

   private void wireListeners() {
      name.getDocument().addDocumentListener(new DocumentListener() {
         public void insertUpdate(DocumentEvent e) { commit(); }
         public void removeUpdate(DocumentEvent e) { commit(); }
         public void changedUpdate(DocumentEvent e) { commit(); }
      });
      charColour.addChangeListener(new ChangeListener() {
         public void stateChanged(ChangeEvent e) {
            updateSwatch(((Number) charColour.getValue()).intValue());
            commit();
         }
      });
      genderModel.addChangeListener(new ChangeListener() {
         public void stateChanged(ChangeEvent e) { commit(); }
      });
      number.addChangeListener(new ChangeListener() {
         public void stateChanged(ChangeEvent e) { commit(); }
      });
      hasA.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) { commit(); }
      });
      hasF.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) { commit(); }
      });
      pickColour.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            Color chosen = JColorChooser.showDialog(
               AnimationDetailPanel.this, "Choose colour", new Color(((Number) charColour.getValue()).intValue()));
            if (chosen != null) {
               charColour.setValue(Integer.valueOf(chosen.getRGB() & 0xFFFFFF));
            }
         }
      });
   }

   private void updateSwatch(int rgb) {
      swatch.setBackground(new Color(rgb));
   }

   private void commit() {
      if (loading || current == null) {
         return;
      }
      current.name = name.getText();
      current.charColour = ((Number) charColour.getValue()).intValue();
      current.genderModel = ((Number) genderModel.getValue()).intValue();
      current.hasA = hasA.isSelected();
      current.hasF = hasF.isSelected();
      current.number = ((Number) number.getValue()).intValue();
      if (onChange != null) {
         onChange.run();
      }
   }

   private static JSpinner intSpinner() {
      return new JSpinner(new SpinnerNumberModel(0, Integer.MIN_VALUE, Integer.MAX_VALUE, 1));
   }
}
