package org.rscd.toolkit.modules.npcs;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.io.IOException;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import org.rscd.toolkit.io.defs.AnimationDef;
import org.rscd.toolkit.io.defs.NPCDef;
import org.rscd.toolkit.modules.animations.AnimationsData;
import org.rscd.toolkit.modules.common.SpriteThumbnail;
import org.rscd.toolkit.project.ServerProject;

/*
 * The 12-slot NPCDef.sprites[] appearance array. Unlike a player's worn
 * items (ItemWieldableDef.sprite, stored on the wire as array-index-plus-one
 * -- see AnimationsData.usedByIds()'s own doc comment), mudclient.java's NPC
 * render path indexes this array straight into EntityHandler.getAnimationDef()
 * with no +/-1 at all (NPCDef.getSprite() is called directly, versus the
 * player path's "mob.animationCount[slot] - 1"). -1 is the real "nothing in
 * this slot" sentinel: every one of the 794 NPCDef entries in the live
 * checkout carries it on unused slots (confirmed against NPCDef.xml.gz),
 * never a missing/null array.
 *
 * Reuses AnimationsData wholesale rather than re-deriving frame lookups --
 * it already owns the AnimationDef table plus Sprites.xml.data access
 * (frameBase/frame), and this panel only ever reads through it, never saves
 * through it.
 */
class NpcSpritesPanel extends JPanel {

   private static final int SLOTS = 12;
   private static final int SCALE = 2;

   private final JPanel grid = new JPanel(new GridLayout(0, 4, 8, 8));
   private final JLabel status = new JLabel(" ");
   private final SlotRow[] rows = new SlotRow[SLOTS];

   private final ServerProject project;
   private AnimationsData animData;
   private NPCDef currentNpc;
   private boolean loading;
   private Runnable onChange;

   NpcSpritesPanel(ServerProject project) {
      super(new BorderLayout(4, 4));
      this.project = project;
      setBorder(BorderFactory.createTitledBorder("Appearance (NPCDef.sprites[], AnimationDef indices)"));

      for (int i = 0; i < SLOTS; i++) {
         rows[i] = new SlotRow(i);
         grid.add(rows[i].component);
      }

      add(new JScrollPane(grid), BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);
   }

   void setOnChange(Runnable onChange) {
      this.onChange = onChange;
   }

   /** def may be null (nothing selected) -- clears the panel without touching any spinner's value. */
   void show(NPCDef def) {
      currentNpc = def;
      if (def == null) {
         return;
      }
      try {
         ensureLoaded();
      } catch (IOException e) {
         status.setText("Could not load Animations.xml.data/Sprites.xml.data: " + e.getMessage());
         return;
      }
      status.setText(" ");
      loading = true;
      try {
         for (int i = 0; i < SLOTS; i++) {
            rows[i].show(def.sprites[i]);
         }
      } finally {
         loading = false;
      }
   }

   private void ensureLoaded() throws IOException {
      if (animData != null) {
         return;
      }
      animData = new AnimationsData(project);
      animData.load();
      animData.loadFrames();
   }

   private class SlotRow {
      final int slot;
      final JPanel component = new JPanel(new BorderLayout(2, 2));
      final JSpinner spinner = new JSpinner(new SpinnerNumberModel(-1, -1, Integer.MAX_VALUE, 1));
      final JLabel nameLabel = new JLabel(" ", SwingConstants.CENTER);
      final SpriteThumbnail thumb = new SpriteThumbnail(null, SCALE);

      SlotRow(int slot) {
         this.slot = slot;
         component.setBorder(BorderFactory.createTitledBorder("Slot " + slot));
         component.add(thumb, BorderLayout.CENTER);
         component.add(nameLabel, BorderLayout.NORTH);
         component.add(spinner, BorderLayout.SOUTH);

         spinner.addChangeListener(new javax.swing.event.ChangeListener() {
            public void stateChanged(javax.swing.event.ChangeEvent e) {
               if (loading || currentNpc == null) {
                  return;
               }
               int v = ((Number) spinner.getValue()).intValue();
               currentNpc.sprites[slot] = v;
               refreshPreview(v);
               if (onChange != null) {
                  onChange.run();
               }
            }
         });
      }

      void show(int value) {
         spinner.setValue(Integer.valueOf(value));
         refreshPreview(value);
      }

      void refreshPreview(int index) {
         AnimationDef[] animations = animData.animations();
         if (index < 0 || index >= animations.length) {
            nameLabel.setText(index < 0 ? "(none)" : "out of range");
            thumb.setSprite(null);
            return;
         }
         AnimationDef def = animations[index];
         nameLabel.setText(def.name);
         int base = animData.frameBase(def);
         thumb.setSprite(animData.frame(base));
      }
   }
}
