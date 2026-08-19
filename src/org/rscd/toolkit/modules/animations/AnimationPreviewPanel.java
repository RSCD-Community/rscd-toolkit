package org.rscd.toolkit.modules.animations;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.image.BufferedImage;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import org.rscd.toolkit.io.defs.AnimationDef;
import org.rscd.toolkit.io.defs.NPCDef;
import org.rscd.toolkit.sprite.RscSprite;

/*
 * Preview of how the selected animation looks composited onto a standing
 * player, against a solid black canvas -- the same colour mudclient.java
 * itself clears to every frame (GameImage.method211(), with
 * Sprite.TRANSPARENT == Color.BLACK.getRGB() making black do double duty as
 * both clear colour and the transparency sentinel there). Rotates slowly on
 * its own, or drag the canvas left/right to hold any of the 8 directions.
 *
 * The layer order, direction table, palettes and per-pixel recolour rule
 * below are copied verbatim from the real client's rendering path --
 * mudclient.method52() (the player draw routine) and
 * GameImage.spriteClip4()/spritePlotTransparent() -- not reimplemented from
 * a guess. Two things are deliberately NOT reproduced:
 *
 *  - Perspective scaling. method52 scales every layer by the ratio between
 *    its own natural size and the base layer's, so a mob drawn smaller in
 *    the distance still lines up. This preview always draws at 1:1 native
 *    pixel size, so that scale factor is fixed at 1 and only the small
 *    fixed pixel nudges (k4/i5 below) are applied.
 *
 *  - The mob's real screen anchor (i,j in method52 -- its world position
 *    projected by the camera). Offline, there is no world/camera to project
 *    from, so this preview approximates it: every layer shares one anchor
 *    point, placed so the previewed def's own frame is roughly centered and
 *    standing on the canvas. Real xOffset/yOffset/fullWidth/fullHeight
 *    values (RscSprite's "requiresShift" fields) are what then position
 *    each individual layer relative to that shared anchor, exactly as
 *    GameImage.spriteClip4() does -- see AnimationFramesPanel's class
 *    comment for what those fields mean and how a resize can leave them
 *    stale. The offset controls below edit exactly those fields, on
 *    whichever exact frame (archive id) is on screen for the direction
 *    currently showing -- turn off auto-rotate or drag to hold the angle
 *    you're correcting.
 *
 * Pose (Standing/Walking/Fighting) reproduces the three distinct frame-offset
 * formulas method52 actually uses -- WALK_MODEL/FIGHT_MODEL below are its
 * walkModel/npcCombatModelArray1 tables verbatim. This exists because those
 * three poses are NOT just the same frame at different speeds: Fighting
 * forces a fixed octant (l1=2, i2=5) regardless of which way the mob is
 * actually facing, and the two held-item layers (slot 3/4) read TWO
 * walk-cycle steps ahead of every other layer while turning -- even at a
 * dead stop, since a standing mob's real stepCount is fixed at 0, landing on
 * WALK_MODEL[2] rather than WALK_MODEL[0]. An item that looks right in the
 * (previously only available) standing pose can still visibly misalign once
 * actually walked in-game; this is what catches that before it ships.
 *
 * Previewing a monster/NPC-only animation (one no ItemWieldableDef links to)
 * replaces the whole 12-slot rig with that NPC's own sprites[] array, copied
 * from mudclient.method45 -- not the default player base layers plus this
 * one animation. NPCDef's colour fields are also read differently than the
 * player's own: method45 passes NPCDef.getHairColour() etc. straight through
 * as an already-packed RGB value, with no HAIR_COLOURS-style palette lookup
 * the way the player's colourHairType index gets one in method52.
 */
public class AnimationPreviewPanel extends JPanel {

   // mudclient.java: characterTopBottomColours (used for both top and
   // bottom/trouser -- there is only one such table).
   private static final int[] TOP_BOTTOM_COLOURS = {
      16711680, 16744448, 16769024, 10543104, 57344, 32768, 41088, 45311,
      33023, 12528, 14680288, 3158064, 6307840, 8409088, 16777215
   };
   // mudclient.java: characterHairColours.
   private static final int[] HAIR_COLOURS = {
      16760880, 16752704, 8409136, 6307872, 3158064, 16736288, 16728064, 16777215, 65280, 65535
   };
   // mudclient.java: characterSkinColours.
   private static final int[] SKIN_COLOURS = {15523536, 13415270, 11766848, 10056486, 9461792};

   // mudclient.java: npcAnimationArray -- 8 raw octants (l1) x 12 equipment
   // slots, each entry the slot index drawn at that position in the layer
   // order for that direction.
   private static final int[][] LAYER_ORDER = {
      {11, 2, 9, 7, 1, 6, 10, 0, 5, 8, 3, 4},
      {11, 2, 9, 7, 1, 6, 10, 0, 5, 8, 3, 4},
      {11, 3, 2, 9, 7, 1, 6, 10, 0, 5, 8, 4},
      {3, 4, 2, 9, 7, 1, 6, 10, 8, 11, 0, 5},
      {3, 4, 2, 9, 7, 1, 6, 10, 8, 11, 0, 5},
      {4, 3, 2, 9, 7, 1, 6, 10, 8, 11, 0, 5},
      {11, 4, 2, 9, 7, 1, 6, 10, 0, 5, 8, 3},
      {11, 2, 9, 7, 1, 6, 10, 0, 5, 8, 4, 3}
   };

   // rscd-server's Formulae.headSprites/bodySprites (1-based AnimationDef
   // indices) -- mirrored here rather than referenced because Formulae.java
   // is server-side and this module only depends on rscd-toolkit.
   private static final int[] HEAD_SPRITES = {1, 4, 6, 7, 8};
   private static final int[] BODY_SPRITES = {2, 5};
   private static final int LEGS_SPRITE = 3;

   private static final int MALE_BIT = 4;
   private static final int FEMALE_BIT = 8;

   private static final String[] SLOT_LABELS = {
      "Auto", "0 (head)", "1 (body)", "2 (legs)", "3", "4", "5", "6", "7", "8", "9", "10", "11"
   };

   private static final int DRAG_PIXELS_PER_STEP = 18;

   // mudclient.java: walkModel -- the 4-phase standing/walking sub-frame
   // cycle (indexed by stepCount/6 % 4, not a plain linear 0/1/2 count).
   private static final int[] WALK_MODEL = {0, 1, 2, 1};
   // mudclient.java: npcCombatModelArray1 -- the fighting-pose sub-frame
   // cycle for the currentSprite==8 swing (the other swing, ==9, mirrors
   // horizontally via npcCombatModelArray2 and isn't reproduced here).
   private static final int[] FIGHT_MODEL = {0, 1, 2, 1, 0, 0, 0, 0};
   // (2 + stepCount/6) % 4 with stepCount fixed at 0 -- see class comment.
   private static final int WALK_MODEL_RESTING_INDEX = 2;

   private AnimationsData data;
   private AnimationDef current;
   private int currentIndex = -1;
   /** Set by resolveSlots() when the current animation previews as a monster rather than a player. */
   private NPCDef previewingNpc;

   private final CanvasComponent canvas = new CanvasComponent();
   private final JLabel status = new JLabel(" ");
   private final Timer timer;
   private final Timer poseTimer;
   private int octant = 0;
   private boolean male = true;
   private int walkPhase = 0;
   private int fightPhase = 0;

   private final JCheckBox autoRotate = new JCheckBox("Auto-rotate", true);
   private final JComboBox<String> slotOverride = new JComboBox<String>(SLOT_LABELS);
   private final JRadioButton poseStanding = new JRadioButton("Standing", true);
   private final JRadioButton poseWalking = new JRadioButton("Walking");
   private final JRadioButton poseFighting = new JRadioButton("Fighting");
   private final JCheckBox poseAutoPlay = new JCheckBox("Auto-play", true);
   private final JButton poseStepBack = new JButton("< Step");
   private final JButton poseStepForward = new JButton("Step >");
   private final JLabel poseFrameLabel = new JLabel(" ");

   private final JSpinner xOffsetSpinner = new JSpinner(new SpinnerNumberModel(0, -200, 500, 1));
   private final JSpinner yOffsetSpinner = new JSpinner(new SpinnerNumberModel(0, -200, 500, 1));
   private final JSpinner fullWidthSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 1000, 1));
   private final JSpinner fullHeightSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 1000, 1));
   private final JLabel offsetFrameLabel = new JLabel(" ");
   private boolean updatingControls = false;

   /** The exact frame archive id/sprite currently on screen for `current` -- what the offset spinners edit. */
   private int editableArchiveId = -1;
   private RscSprite editableSprite = null;

   private boolean dragging = false;
   private int dragStartX;
   private int dragStartOctant;

   private static final double ZOOM_MIN = 0.25;
   private static final double ZOOM_MAX = 8.0;
   private static final double ZOOM_STEP = 1.1;
   private double zoom = 1.0;
   private final JLabel zoomLabel = new JLabel("100%");

   public AnimationPreviewPanel() {
      setLayout(new BorderLayout(4, 4));
      setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

      JRadioButton maleButton = new JRadioButton("Male", true);
      JRadioButton femaleButton = new JRadioButton("Female", false);
      ButtonGroup group = new ButtonGroup();
      group.add(maleButton);
      group.add(femaleButton);
      maleButton.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            male = true;
            canvas.repaint();
         }
      });
      femaleButton.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            male = false;
            canvas.repaint();
         }
      });

      autoRotate.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (autoRotate.isSelected()) {
               timer.start();
            } else {
               timer.stop();
            }
         }
      });

      slotOverride.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            canvas.repaint();
         }
      });

      ButtonGroup poseGroup = new ButtonGroup();
      poseGroup.add(poseStanding);
      poseGroup.add(poseWalking);
      poseGroup.add(poseFighting);
      ActionListener poseListener = new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            walkPhase = 0;
            fightPhase = 0;
            updatePoseControlsEnabled();
            updatePoseTimerState();
            updatePoseFrameLabel();
            canvas.repaint();
         }
      };
      poseStanding.addActionListener(poseListener);
      poseWalking.addActionListener(poseListener);
      poseFighting.addActionListener(poseListener);

      poseAutoPlay.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            updatePoseTimerState();
         }
      });
      poseStepBack.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            stepPose(-1);
         }
      });
      poseStepForward.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            stepPose(1);
         }
      });

      JButton resetZoom = new JButton("Reset zoom");
      resetZoom.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            zoom = 1.0;
            zoomLabel.setText("100%");
            canvas.repaint();
         }
      });

      JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
      controls.add(maleButton);
      controls.add(femaleButton);
      controls.add(autoRotate);
      controls.add(new JLabel("Preview slot:"));
      controls.add(slotOverride);
      controls.add(new JLabel("Pose:"));
      controls.add(poseStanding);
      controls.add(poseWalking);
      controls.add(poseFighting);
      controls.add(poseAutoPlay);
      controls.add(poseStepBack);
      controls.add(poseFrameLabel);
      controls.add(poseStepForward);
      controls.add(new JLabel("Zoom (scroll on canvas):"));
      controls.add(zoomLabel);
      controls.add(resetZoom);

      JPanel offsetPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
      offsetPanel.setBorder(BorderFactory.createTitledBorder("Manual offset override (this frame only)"));
      offsetPanel.add(offsetFrameLabel);
      offsetPanel.add(new JLabel("xOffset"));
      offsetPanel.add(xOffsetSpinner);
      offsetPanel.add(new JLabel("yOffset"));
      offsetPanel.add(yOffsetSpinner);
      offsetPanel.add(new JLabel("fullWidth"));
      offsetPanel.add(fullWidthSpinner);
      offsetPanel.add(new JLabel("fullHeight"));
      offsetPanel.add(fullHeightSpinner);
      ChangeListener applyOffsetEdit = new ChangeListener() {
         public void stateChanged(ChangeEvent e) {
            if (updatingControls || editableSprite == null || data == null) {
               return;
            }
            editableSprite.xOffset = ((Number) xOffsetSpinner.getValue()).intValue();
            editableSprite.yOffset = ((Number) yOffsetSpinner.getValue()).intValue();
            editableSprite.fullWidth = ((Number) fullWidthSpinner.getValue()).intValue();
            editableSprite.fullHeight = ((Number) fullHeightSpinner.getValue()).intValue();
            data.replaceFrame(editableArchiveId, editableSprite);
            canvas.repaint();
         }
      };
      xOffsetSpinner.addChangeListener(applyOffsetEdit);
      yOffsetSpinner.addChangeListener(applyOffsetEdit);
      fullWidthSpinner.addChangeListener(applyOffsetEdit);
      fullHeightSpinner.addChangeListener(applyOffsetEdit);
      setOffsetControlsEnabled(false);

      JPanel top = new JPanel();
      top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
      top.add(controls);
      top.add(offsetPanel);
      top.add(status);

      add(top, BorderLayout.NORTH);
      add(canvas, BorderLayout.CENTER);

      canvas.addMouseListener(new MouseAdapter() {
         public void mousePressed(MouseEvent e) {
            dragging = true;
            dragStartX = e.getX();
            dragStartOctant = octant;
            if (autoRotate.isSelected()) {
               autoRotate.setSelected(false);
               timer.stop();
            }
         }

         public void mouseReleased(MouseEvent e) {
            dragging = false;
         }
      });
      canvas.addMouseMotionListener(new MouseMotionAdapter() {
         public void mouseDragged(MouseEvent e) {
            if (!dragging) {
               return;
            }
            int steps = (e.getX() - dragStartX) / DRAG_PIXELS_PER_STEP;
            octant = ((dragStartOctant + steps) % 8 + 8) % 8;
            canvas.repaint();
         }
      });
      canvas.addMouseWheelListener(new MouseWheelListener() {
         public void mouseWheelMoved(MouseWheelEvent e) {
            // Scroll up (negative rotation, away from the user) zooms in --
            // the usual convention.
            double factor = Math.pow(ZOOM_STEP, -e.getWheelRotation());
            zoom = Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, zoom * factor));
            zoomLabel.setText(Math.round(zoom * 100) + "%");
            canvas.repaint();
         }
      });

      timer = new Timer(120, new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            octant = (octant + 1) % 8;
            canvas.repaint();
         }
      });

      // Only runs while Walking/Fighting is selected AND Auto-play is
      // checked (updatePoseTimerState governs both) -- otherwise the only
      // way phase advances is the Step buttons, so a specific frame can be
      // dialed in and held instead of scrubbing past it every 150ms.
      poseTimer = new Timer(150, new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            stepPose(1);
         }
      });
      updatePoseControlsEnabled();
      updatePoseTimerState();
      updatePoseFrameLabel();
   }

   private void stepPose(int direction) {
      if (poseFighting.isSelected()) {
         fightPhase = ((fightPhase + direction) % FIGHT_MODEL.length + FIGHT_MODEL.length) % FIGHT_MODEL.length;
      } else if (poseWalking.isSelected()) {
         walkPhase = ((walkPhase + direction) % WALK_MODEL.length + WALK_MODEL.length) % WALK_MODEL.length;
      }
      updatePoseFrameLabel();
      canvas.repaint();
   }

   private void updatePoseControlsEnabled() {
      boolean steppable = poseWalking.isSelected() || poseFighting.isSelected();
      poseAutoPlay.setEnabled(steppable);
      poseStepBack.setEnabled(steppable);
      poseStepForward.setEnabled(steppable);
   }

   private void updatePoseTimerState() {
      boolean steppable = poseWalking.isSelected() || poseFighting.isSelected();
      if (steppable && poseAutoPlay.isSelected()) {
         if (!poseTimer.isRunning()) {
            poseTimer.start();
         }
      } else {
         poseTimer.stop();
      }
   }

   private void updatePoseFrameLabel() {
      if (poseFighting.isSelected()) {
         poseFrameLabel.setText("fight frame " + (fightPhase + 1) + "/" + FIGHT_MODEL.length);
      } else if (poseWalking.isSelected()) {
         poseFrameLabel.setText("walk frame " + (walkPhase + 1) + "/" + WALK_MODEL.length);
      } else {
         poseFrameLabel.setText("(standing has no frames to step)");
      }
   }

   public void show(AnimationDef def, AnimationsData data) {
      this.data = data;
      this.current = def;
      try {
         data.loadFrames();
      } catch (java.io.IOException e) {
         status.setText("Could not load Sprites.xml.data: " + e.getMessage());
      }
      AnimationDef[] all = data.animations();
      currentIndex = -1;
      for (int i = 0; i < all.length; i++) {
         if (all[i] == def) {
            currentIndex = i;
            break;
         }
      }
      // A femaleOnly item can't be worn by the male model at all -- switch
      // once on selection so the preview isn't just blank/wrong by default.
      // Deliberately NOT re-checked on every repaint, so a manual Male
      // toggle afterwards (e.g. to double check it really can't be shown on
      // male) sticks instead of being fought back to female each frame.
      if (currentIndex >= 0) {
         int[] items = data.usedByIds(currentIndex);
         if (items.length > 0 && data.isFemaleOnly(items[0])) {
            male = false;
         }
      }
      slotOverride.setSelectedIndex(0);
      if (autoRotate.isSelected() && !timer.isRunning()) {
         timer.start();
      }
      canvas.repaint();
   }

   private void setOffsetControlsEnabled(boolean enabled) {
      xOffsetSpinner.setEnabled(enabled);
      yOffsetSpinner.setEnabled(enabled);
      fullWidthSpinner.setEnabled(enabled);
      fullHeightSpinner.setEnabled(enabled);
   }

   private class CanvasComponent extends JComponent {
      CanvasComponent() {
         setPreferredSize(new Dimension(220, 280));
      }

      protected void paintComponent(Graphics g0) {
         Graphics2D g = (Graphics2D) g0;
         int w = getWidth();
         int h = getHeight();
         g.setColor(Color.BLACK);
         g.fillRect(0, 0, w, h);
         if (data == null || current == null || currentIndex < 0) {
            status.setText(" ");
            return;
         }
         try {
            render(g, w, h);
         } catch (Exception ex) {
            status.setText("Preview error: " + ex);
         }
      }
   }

   private void render(Graphics2D g, int canvasW, int canvasH) {
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

      // Zoom around the character's feet (bottom-center, matching anchorY's
      // own "-12" margin below) rather than the canvas center, so scaling up
      // doesn't send it drifting off the top of frame.
      g.translate(canvasW / 2.0, canvasH - 12.0);
      g.scale(zoom, zoom);
      g.translate(-canvasW / 2.0, -(canvasH - 12.0));

      int[] slots = resolveSlots();

      // l1: the raw octant this rotation is currently showing (0-7).
      // i2/flag: the actual rendered angle (0-4) and whether it's a
      // mirrored reuse of one of those five -- mudclient.method52's own
      // switch, copied verbatim.
      Pose pose = computePose(octant, poseFighting.isSelected(), poseWalking.isSelected(), walkPhase, fightPhase);
      int l1 = pose.l1;
      boolean flag = pose.flag;
      int i2 = pose.i2;
      int j2 = pose.j2;

      // Approximate shared screen anchor -- see class comment. Reference
      // fullWidth/fullHeight taken from the previewed def's own base frame
      // if available, else a plain guess.
      int refFullWidth = 64;
      int refFullHeight = 100;
      RscSprite refFrame = frameFor(current, j2);
      if (refFrame != null && refFrame.requiresShift()) {
         refFullWidth = refFrame.fullWidth;
         refFullHeight = refFrame.fullHeight;
      }
      int anchorX = canvasW / 2 - refFullWidth / 2;
      int anchorY = canvasH - refFullHeight - 12;

      int hairColour;
      int topColour;
      int bottomColour;
      int skinColour;
      if (previewingNpc != null) {
         // method45 passes these straight through as already-packed RGB --
         // NOT palette indices like the player's own colourHairType/etc, so
         // no HAIR_COLOURS/TOP_BOTTOM_COLOURS/SKIN_COLOURS lookup here.
         hairColour = previewingNpc.hairColour;
         topColour = previewingNpc.topColour;
         bottomColour = previewingNpc.bottomColour;
         skinColour = previewingNpc.skinColour;
      } else {
         hairColour = HAIR_COLOURS[0];
         topColour = TOP_BOTTOM_COLOURS[0];
         bottomColour = TOP_BOTTOM_COLOURS[0];
         skinColour = SKIN_COLOURS[0];
      }

      RscSprite currentSprite = null;
      int currentArchiveId = -1;

      int drawn = 0;
      for (int k2 = 0; k2 < 12; k2++) {
         int l2 = LAYER_ORDER[l1][k2];
         int spriteIndex = slots[l2]; // 1-based AnimationDef index, 0 = empty
         if (spriteIndex <= 0 || spriteIndex > data.animations().length) {
            continue;
         }
         AnimationDef def = data.animations()[spriteIndex - 1];

         Nudge nudge = computeNudge(l2, i2, flag, def.hasF, j2, poseWalking.isSelected(), walkPhase);
         int k4 = nudge.k4;
         int i5 = nudge.i5;
         int j5 = nudge.j5;

         // i2 never reaches 5 here (that's the melee swing pose, driven by
         // combat state this offline preview doesn't simulate), so hasA is
         // never actually consulted -- kept for parity with method52 anyway.
         if (i2 == 5 && !def.hasA) {
            continue;
         }

         int archiveId = data.frameBase(def) + j5;
         RscSprite sprite = frameFor(def, j5);
         if (sprite == null) {
            continue;
         }
         if (spriteIndex - 1 == currentIndex) {
            currentSprite = sprite;
            currentArchiveId = archiveId;
         }

         int colour = def.charColour;
         if (colour == 1) {
            colour = hairColour;
         } else if (colour == 2) {
            colour = topColour;
         } else if (colour == 3) {
            colour = bottomColour;
         }
         if (colour == 0) {
            colour = 0xFFFFFF;
         }

         BufferedImage img = tint(sprite, colour, skinColour);

         int drawX;
         int drawY;
         if (sprite.requiresShift()) {
            int usedXOffset = flag ? (sprite.fullWidth - sprite.width - sprite.xOffset) : sprite.xOffset;
            drawX = anchorX + usedXOffset + k4;
            drawY = anchorY + sprite.yOffset + i5;
         } else {
            drawX = anchorX + k4;
            drawY = anchorY + i5;
         }

         if (flag) {
            g.drawImage(img, drawX + sprite.width, drawY, -sprite.width, sprite.height, null);
         } else {
            g.drawImage(img, drawX, drawY, null);
         }
         drawn++;
      }

      updateOffsetControls(currentSprite, currentArchiveId);

      String npcPrefix = previewingNpc != null ? ("monster \"" + previewingNpc.name + "\" -- ") : "";
      status.setText(npcPrefix + "octant " + l1 + " (angle " + i2 + (flag ? ", mirrored" : "") + ") -- " + drawn + " layer(s) drawn"
            + (lastUnresolvedNote == null ? "" : " -- " + lastUnresolvedNote));
   }

   private void updateOffsetControls(RscSprite sprite, int archiveId) {
      editableSprite = sprite;
      editableArchiveId = archiveId;
      if (sprite == null) {
         setOffsetControlsEnabled(false);
         offsetFrameLabel.setText("(no frame on screen for this direction)");
         return;
      }
      setOffsetControlsEnabled(true);
      offsetFrameLabel.setText("archive " + archiveId + (sprite.requiresShift() ? "" : "  [requiresShift=false -- offset has no effect]") + ":");
      updatingControls = true;
      try {
         xOffsetSpinner.setValue(Integer.valueOf(sprite.xOffset));
         yOffsetSpinner.setValue(Integer.valueOf(sprite.yOffset));
         fullWidthSpinner.setValue(Integer.valueOf(Math.max(sprite.fullWidth, 1)));
         fullHeightSpinner.setValue(Integer.valueOf(Math.max(sprite.fullHeight, 1)));
      } finally {
         updatingControls = false;
      }
   }

   /** l1/i2/flag/j2 as computed by mudclient.method52's own octant switch plus this preview's pose selector. */
   private static final class Pose {
      final int l1;
      final int i2;
      final boolean flag;
      final int j2;

      Pose(int l1, int i2, boolean flag, int j2) {
         this.l1 = l1;
         this.i2 = i2;
         this.flag = flag;
         this.j2 = j2;
      }
   }

   /**
    * Standalone (no instance state) so it can be exercised directly against
    * hand-computed expected values from mudclient.method52/method45 -- see
    * computePoseForTest below.
    */
   private static Pose computePose(int octant, boolean fighting, boolean walking, int walkPhase, int fightPhase) {
      int l1 = octant;
      boolean flag = false;
      int i2 = l1;
      int j2;
      if (fighting) {
         // mudclient.method52/method45: an attack forces a fixed facing
         // (l1=2, i2=5) regardless of which way the mob was actually turned
         // -- octant rotation doesn't apply, the swing frames carry the look.
         l1 = 2;
         i2 = 5;
         j2 = i2 * 3 + FIGHT_MODEL[fightPhase];
      } else {
         if (l1 == 5) {
            i2 = 3;
            flag = true;
         } else if (l1 == 6) {
            i2 = 2;
            flag = true;
         } else if (l1 == 7) {
            i2 = 1;
            flag = true;
         }
         int subFrame = walking ? WALK_MODEL[walkPhase] : 0;
         j2 = i2 * 3 + subFrame;
      }
      return new Pose(l1, i2, flag, j2);
   }

   /** k4/i5/j5 -- one layer's pixel nudge and (for slot 3/4 while turning) frame-offset override. */
   private static final class Nudge {
      final int k4;
      final int i5;
      final int j5;

      Nudge(int k4, int i5, int j5) {
         this.k4 = k4;
         this.i5 = i5;
         this.j5 = j5;
      }
   }

   private static Nudge computeNudge(int l2, int i2, boolean flag, boolean hasF, int j2, boolean walking, int walkPhase) {
      int k4 = 0;
      int i5 = 0;
      int j5 = j2;
      if (flag && i2 >= 1 && i2 <= 3) {
         if (hasF) {
            j5 = j2 + 15;
         } else {
            // The two held-item layers (slot 3/4 -- weapon/shield) swing
            // opposite the legs while turning, so they read TWO walk-cycle
            // steps ahead of every other layer instead of sharing j2 -- even
            // at a dead stop, since a standing mob's stepCount is fixed at 0
            // and lands on WALK_MODEL[2], not WALK_MODEL[0]. Fighting pose
            // never reaches this branch (i2 is forced to 5, outside the 1-3
            // range checked above).
            int aheadPhase = walking ? (walkPhase + 2) % WALK_MODEL.length : WALK_MODEL_RESTING_INDEX;
            int aheadFrame = i2 * 3 + WALK_MODEL[aheadPhase];
            if (l2 == 4 && i2 == 1) {
               k4 = -22; i5 = -3; j5 = aheadFrame;
            } else if (l2 == 4 && i2 == 2) {
               k4 = 0; i5 = -8; j5 = aheadFrame;
            } else if (l2 == 4 && i2 == 3) {
               k4 = 26; i5 = -5; j5 = aheadFrame;
            } else if (l2 == 3 && i2 == 1) {
               k4 = 22; i5 = 3; j5 = aheadFrame;
            } else if (l2 == 3 && i2 == 2) {
               k4 = 0; i5 = 8; j5 = aheadFrame;
            } else if (l2 == 3 && i2 == 3) {
               k4 = -26; i5 = 5; j5 = aheadFrame;
            }
         }
      }
      return new Nudge(k4, i5, j5);
   }

   private RscSprite frameFor(AnimationDef def, int frameOffset) {
      int base = data.frameBase(def);
      int count = data.frameCount(def);
      if (frameOffset < 0 || frameOffset >= count) {
         return null;
      }
      return data.frame(base + frameOffset);
   }

   private String lastUnresolvedNote;

   /**
    * Which of the 12 equipment slots (PlayerAppearance.getSprites() order:
    * 0=head, 1=body, 2=legs, 3-11=worn items) each get shown as, resolved
    * around the currently-selected animation.
    *
    * An animation that's ONLY referenced by an NPC (a wolf's walk, say, not
    * some player-worn item) previews as that NPC's own full sprites[] rig
    * -- monster and nothing else -- rather than this one layer pasted onto
    * the default player base. Item links take priority over NPC links when
    * both exist: the item side already has a dedicated Used-By editing UI
    * and is the more specific claim on the animation.
    */
   private int[] resolveSlots() {
      previewingNpc = null;
      lastUnresolvedNote = null;

      int overrideSlot = slotOverride.getSelectedIndex() - 1; // -1 == "Auto"
      if (overrideSlot >= 0 && overrideSlot < 12) {
         int[] slots = defaultPlayerSlots();
         slots[overrideSlot] = currentIndex + 1;
         return slots;
      }

      int[] items = data.usedByIds(currentIndex);
      if (items.length > 0) {
         Integer wieldPos = data.wieldPosFor(items[0]);
         int[] slots = defaultPlayerSlots();
         if (wieldPos != null && wieldPos.intValue() >= 0 && wieldPos.intValue() < 12) {
            slots[wieldPos.intValue()] = currentIndex + 1;
         }
         return slots;
      }

      int[] npcIds = data.usedByNpcIds(currentIndex);
      if (npcIds.length > 0) {
         previewingNpc = data.npcDef(npcIds[0]);
         int[] raw = previewingNpc.sprites;
         int[] slots = new int[12];
         for (int i = 0; i < 12 && raw != null && i < raw.length; i++) {
            slots[i] = raw[i] < 0 ? 0 : raw[i] + 1;
         }
         return slots;
      }

      // Neither an item nor an NPC references this animation -- fall back to
      // genderModel's own category bits, same encoding PlayerAppearance/
      // character creation use (genderModel & 3: 1=head slot option, 2=body
      // slot option). Anything else (weapons, most worn items, or a WIP
      // animation nobody has wired up yet) has NO reliable slot to guess --
      // silently defaulting one in here used to be a real bug (it clobbered
      // the legs slot for every such animation). Leave it unplaced and say
      // so; use "Preview slot" above to place it manually.
      int[] slots = defaultPlayerSlots();
      int category = current.genderModel & 3;
      if (category == 1) {
         slots[0] = currentIndex + 1;
      } else if (category == 2) {
         slots[1] = currentIndex + 1;
      } else {
         lastUnresolvedNote = "\"" + current.name + "\" isn't linked to any item or NPC and has no head/body "
               + "gender category -- pick a slot above to preview it";
      }
      return slots;
   }

   private int[] defaultPlayerSlots() {
      int[] slots = new int[12];
      AnimationDef[] all = data.animations();
      slots[0] = pickGendered(HEAD_SPRITES, all);
      slots[1] = pickGendered(BODY_SPRITES, all);
      slots[2] = LEGS_SPRITE;
      return slots;
   }

   /**
    * Prefers a name-prefix match ("f..." for female) among the candidates
    * that are actually valid for the requested gender, rather than just the
    * first bit-valid entry in array order. Needed because most head slots
    * in this data have BOTH the male and female genderModel bits set (they
    * really are shared/unisex models) -- picking "first bit match" always
    * landed on the same entry (the earliest index, "head1") regardless of
    * which gender was selected, which is the female-preview-shows-a-male-
    * head bug: "fhead1" is bit-valid for female same as "head1" is, so the
    * only way to actually prefer it is by its name, there's no dedicated
    * female-exclusive bit combination in this table to key off instead.
    */
   private int pickGendered(int[] candidates, AnimationDef[] all) {
      int genderBit = male ? MALE_BIT : FEMALE_BIT;
      String preferredPrefix = male ? null : "f";
      int fallback = -1;
      for (int oneBased : candidates) {
         int idx = oneBased - 1;
         if (idx < 0 || idx >= all.length || (all[idx].genderModel & genderBit) == 0) {
            continue;
         }
         if (fallback < 0) {
            fallback = oneBased;
         }
         if (preferredPrefix != null && all[idx].name != null
               && all[idx].name.toLowerCase().startsWith(preferredPrefix)) {
            return oneBased;
         }
      }
      return fallback >= 0 ? fallback : candidates[0];
   }

   /**
    * GameImage.spritePlotTransparent's per-pixel recolour rule, copied
    * verbatim: a grayscale template pixel (R==G==B) is tinted by the
    * charColour-derived overlay; an R=255,G=B pixel is tinted by skinColour
    * regardless of charColour; anything else is true-colour and untouched.
    * Alpha-0 (RscSprite's TRANSPARENT sentinel) stays transparent, matching
    * the client's own raw "pixel != 0" transparency test on the un-decoded
    * bytes.
    */
   private static BufferedImage tint(RscSprite sprite, int overlay, int skinColour) {
      int w = sprite.width;
      int h = sprite.height;
      int[] src = sprite.pixels;
      int[] out = new int[w * h];

      int oR = (overlay >> 16) & 0xFF;
      int oG = (overlay >> 8) & 0xFF;
      int oB = overlay & 0xFF;
      int sR = (skinColour >> 16) & 0xFF;
      int sG = (skinColour >> 8) & 0xFF;
      int sB = skinColour & 0xFF;

      for (int i = 0; i < src.length; i++) {
         int argb = src[i];
         if ((argb >>> 24) == 0) {
            out[i] = 0;
            continue;
         }
         int r = (argb >> 16) & 0xFF;
         int gg = (argb >> 8) & 0xFF;
         int b = argb & 0xFF;
         int rr, ggOut, bb;
         if (r == gg && gg == b) {
            rr = (r * oR) >> 8;
            ggOut = (gg * oG) >> 8;
            bb = (b * oB) >> 8;
         } else if (r == 255 && gg == b) {
            rr = (r * sR) >> 8;
            ggOut = (gg * sG) >> 8;
            bb = (b * sB) >> 8;
         } else {
            rr = r;
            ggOut = gg;
            bb = b;
         }
         out[i] = 0xFF000000 | (rr << 16) | (ggOut << 8) | bb;
      }

      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      img.setRGB(0, 0, w, h, out, 0, w);
      return img;
   }

   // --- test-only hooks (see WorldModule's own for the established convention) ---

   int[] resolveSlotsForTest() {
      return resolveSlots();
   }

   NPCDef previewingNpcForTest() {
      return previewingNpc;
   }

   void setPoseForTest(String pose) {
      if ("walking".equals(pose)) {
         poseWalking.doClick();
      } else if ("fighting".equals(pose)) {
         poseFighting.doClick();
      } else {
         poseStanding.doClick();
      }
   }

   void clickStepForwardForTest() {
      poseStepForward.doClick();
   }

   void clickStepBackForTest() {
      poseStepBack.doClick();
   }

   void setAutoPlayForTest(boolean enabled) {
      if (poseAutoPlay.isSelected() != enabled) {
         poseAutoPlay.doClick();
      }
   }

   boolean isPoseTimerRunningForTest() {
      return poseTimer.isRunning();
   }

   boolean isStepEnabledForTest() {
      return poseStepForward.isEnabled();
   }

   int walkPhaseForTest() {
      return walkPhase;
   }

   int fightPhaseForTest() {
      return fightPhase;
   }

   String poseFrameLabelForTest() {
      return poseFrameLabel.getText();
   }

   BufferedImage renderForTest(int w, int h) {
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      try {
         render(g, w, h);
      } finally {
         g.dispose();
      }
      return img;
   }

   String statusForTest() {
      return status.getText();
   }

   static int[] computePoseForTest(int octant, boolean fighting, boolean walking, int walkPhase, int fightPhase) {
      Pose p = computePose(octant, fighting, walking, walkPhase, fightPhase);
      return new int[] {p.l1, p.i2, p.flag ? 1 : 0, p.j2};
   }

   static int[] computeNudgeForTest(int l2, int i2, boolean flag, boolean hasF, int j2, boolean walking, int walkPhase) {
      Nudge n = computeNudge(l2, i2, flag, hasF, j2, walking, walkPhase);
      return new int[] {n.k4, n.i5, n.j5};
   }
}
