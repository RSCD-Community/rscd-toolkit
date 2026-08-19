package org.rscd.toolkit.modules.npcs;

import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import org.rscd.toolkit.io.defs.ItemDropDef;
import org.rscd.toolkit.io.defs.NPCDef;

/*
 * "Add NPC" -- name the new definition and choose what it starts out looking
 * like. Everything else (stats, drops, spawns, per-slot appearance) is edited
 * in the module's own panes straight afterwards, so this dialog deliberately
 * asks only what cannot sensibly be defaulted.
 *
 * THE ID IS THE ARRAY POSITION, so a new NPC is an APPEND and its id is
 * whatever the array length happens to be -- there is no id to choose and none
 * is offered. See NpcListModel's class comment for why inserting anywhere else
 * is not on the table.
 *
 * THE CEILING IS 1024, and it is a wire format limit rather than a storage
 * one: NpcPositionPacketBuilder writes the npc type as
 * "packet.addBits(n.getID(), 10)" and mudclient reads the same 10 bits back
 * ("DataOperations.getIntFromByteArray(data, newNpcOffset, 10)"). An id of
 * 1024 or above would be truncated on the way out and arrive as a different
 * monster entirely, silently -- nothing throws, the player just sees the wrong
 * thing. So the module refuses the append rather than letting the document
 * grow past what the protocol can address.
 *
 * BLANK IS "A MAN". A definition whose 12 sprite slots are all -1 renders as
 * nothing at all, which is a miserable thing to hand somebody as a starting
 * point, so the blank option copies the appearance numbers of NPCDef #24 --
 * both because it is the plainest human in the document and because the client
 * already treats 24 as its fallback for a type it cannot resolve ("if (type >=
 * EntityHandler.npcCount()) type = 24"). A player on a stale cache therefore
 * sees a new NPC as an ordinary man rather than a crash.
 */
final class NewNpcDialog {

   /** Exclusive upper bound on npc ids: the wire field is 10 bits. See the class comment. */
   static final int MAX_NPCS = 1024;

   private NewNpcDialog() {
   }

   /**
    * Ask for a new NPC. Returns the definition to append, or null if the
    * operator cancelled or gave it no name.
    *
    * template may be null (nothing selected in the list), in which case the
    * copy option is not offered at all.
    */
   static NPCDef show(Component parent, int newId, NPCDef template, String templateLabel) {
      JTextField nameField = new JTextField(24);
      JTextField descriptionField = new JTextField(24);
      JTextField commandField = new JTextField(24);

      JRadioButton blankOption = new JRadioButton("A plain human (NPCDef #24's appearance), no drops");
      JRadioButton copyOption = new JRadioButton("A copy of " + templateLabel);
      ButtonGroup group = new ButtonGroup();
      group.add(blankOption);
      group.add(copyOption);
      // Copying whatever is selected is the common case by a distance: quest
      // NPCs are nearly always "another one of those, with a different name".
      if (template != null) {
         copyOption.setSelected(true);
      } else {
         blankOption.setSelected(true);
      }

      JPanel panel = new JPanel(new GridBagLayout());
      GridBagConstraints gc = new GridBagConstraints();
      gc.insets = new Insets(2, 4, 2, 4);
      gc.anchor = GridBagConstraints.WEST;

      int row = 0;
      addRow(panel, gc, row++, "Name", nameField);
      addRow(panel, gc, row++, "Description", descriptionField);
      addRow(panel, gc, row++, "Command", commandField);

      JPanel start = new JPanel(new GridBagLayout());
      start.setBorder(BorderFactory.createTitledBorder("Start from"));
      GridBagConstraints sc = new GridBagConstraints();
      sc.gridx = 0;
      sc.anchor = GridBagConstraints.WEST;
      sc.gridy = 0;
      if (template != null) {
         start.add(copyOption, sc);
         sc.gridy = 1;
      }
      start.add(blankOption, sc);

      gc.gridx = 0;
      gc.gridy = row++;
      gc.gridwidth = 3;
      gc.fill = GridBagConstraints.HORIZONTAL;
      panel.add(start, gc);

      gc.gridy = row++;
      panel.add(idNote(newId), gc);
      gc.gridwidth = 1;

      int choice = JOptionPane.showConfirmDialog(parent, panel, "Add NPC",
         JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
      if (choice != JOptionPane.OK_OPTION) {
         return null;
      }

      String name = nameField.getText().trim();
      if (name.length() == 0) {
         JOptionPane.showMessageDialog(parent,
            "An NPC needs a name -- it is what the player sees on the right-click menu.",
            "Add NPC", JOptionPane.WARNING_MESSAGE);
         return null;
      }

      NPCDef def = copyOption.isSelected() && template != null ? copyOf(template) : plainHuman();
      def.name = name;
      def.description = descriptionField.getText().trim();
      def.command = commandField.getText().trim();
      return def;
   }

   /**
    * The id the append will produce, plus how much of the protocol's address
    * space is left. Shown rather than asked for: quest code refers to NPCs by
    * this number, so it is the one thing an operator has to write down.
    */
   private static JPanel idNote(int newId) {
      JPanel note = new JPanel(new GridBagLayout());
      GridBagConstraints gc = new GridBagConstraints();
      gc.gridx = 0;
      gc.anchor = GridBagConstraints.WEST;
      gc.gridy = 0;
      note.add(new JLabel("This NPC's id will be " + newId + "."), gc);
      gc.gridy = 1;
      note.add(new JLabel((MAX_NPCS - newId - 1) + " ids left after it ("
         + MAX_NPCS + " is the protocol's limit)."), gc);
      return note;
   }

   private static void addRow(JPanel p, GridBagConstraints gc, int row, String label, JTextField field) {
      gc.gridx = 0;
      gc.gridy = row;
      gc.gridwidth = 1;
      gc.fill = GridBagConstraints.NONE;
      gc.weightx = 0;
      p.add(new JLabel(label + ":"), gc);

      gc.gridx = 1;
      gc.gridwidth = 2;
      gc.fill = GridBagConstraints.HORIZONTAL;
      gc.weightx = 1;
      p.add(field, gc);
   }

   /*
    * A DEEP copy, and it has to be: sprites[] and drops[] are mutable arrays
    * hanging off the definition, so a shallow copy would leave the new NPC and
    * its template editing the same appearance and the same drop table. That
    * bug would not surface until somebody changed one of them and watched the
    * other change with it.
    */
   private static NPCDef copyOf(NPCDef src) {
      NPCDef def = new NPCDef();
      def.attack = src.attack;
      def.strength = src.strength;
      def.hits = src.hits;
      def.defense = src.defense;
      def.attackable = src.attackable;
      def.aggressive = src.aggressive;
      def.respawnTime = src.respawnTime;
      def.hairColour = src.hairColour;
      def.topColour = src.topColour;
      def.bottomColour = src.bottomColour;
      def.skinColour = src.skinColour;
      def.camera1 = src.camera1;
      def.camera2 = src.camera2;
      def.walkModel = src.walkModel;
      def.combatModel = src.combatModel;
      def.combatSprite = src.combatSprite;

      def.sprites = new int[12];
      for (int i = 0; i < def.sprites.length; i++) {
         def.sprites[i] = src.sprites != null && i < src.sprites.length ? src.sprites[i] : -1;
      }

      // 21 of the 794 real records carry no <drops> tag at all, so a null here
      // is a shape the documents genuinely use -- but Npc.die() iterates
      // def.getDrops() with no null check, so a null table on anything
      // attackable is an NPE waiting for the first kill. New definitions get an
      // empty table instead; it round-trips as <drops></drops> and is safe
      // whether or not the operator later ticks "Attackable".
      int count = src.drops == null ? 0 : src.drops.length;
      def.drops = new ItemDropDef[count];
      for (int i = 0; i < count; i++) {
         ItemDropDef copy = new ItemDropDef();
         copy.id = src.drops[i].id;
         copy.amount = src.drops[i].amount;
         copy.weight = src.drops[i].weight;
         def.drops[i] = copy;
      }
      return def;
   }

   /*
    * NPCDef #24 "Man"'s numbers, read out of NPCDef.xml.gz. Copied rather than
    * looked up by id so that a server whose document has been renumbered still
    * gets a human-shaped default instead of whatever now sits at 24.
    */
   private static NPCDef plainHuman() {
      NPCDef def = new NPCDef();
      def.attack = 30;
      def.strength = 30;
      def.hits = 30;
      def.defense = 30;
      def.attackable = false;
      def.aggressive = false;
      def.respawnTime = 5;
      def.sprites = new int[] { 0, 1, 2, -1, -1, -1, -1, -1, -1, -1, -1, -1 };
      def.hairColour = 1;
      def.topColour = 16711680;
      def.bottomColour = 3;
      def.skinColour = 15523536;
      def.camera1 = 145;
      def.camera2 = 220;
      def.walkModel = 6;
      def.combatModel = 6;
      def.combatSprite = 5;
      def.drops = new ItemDropDef[0];
      return def;
   }
}
