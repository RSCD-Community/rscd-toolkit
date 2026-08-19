package org.rscd.toolkit.modules.items;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.rscd.toolkit.io.defs.ItemDef;
import org.rscd.toolkit.modules.common.SpriteImportNormalizer;
import org.rscd.toolkit.modules.common.SpriteThumbnail;
import org.rscd.toolkit.sprite.RscSprite;

/*
 * View + replace-via-file for one item's inventory icon in Sprites.xml.data
 * -- the same archive the Animations module's frame grid reads, but item
 * icons live in a different numbering region (ItemsData.iconArchiveId, see
 * its own comment) so this talks to ItemsData directly rather than sharing
 * AnimationsData's lookup.
 */
class ItemIconPanel extends JPanel {

   private static final int SCALE = 4;

   private final SpriteThumbnail thumb = new SpriteThumbnail(null, SCALE);
   /*
    * The same icon with the item's pictureMask applied, exactly as the
    * client draws it (GameImage.plotScale2): greyscale pixels -- r==g==b --
    * are multiplied channel-wise by the mask colour, coloured pixels pass
    * through untinted, and 0 stays transparent. Until this existed the only
    * way to see a masked item's real look was to load it in game.
    */
   private final SpriteThumbnail maskedThumb = new SpriteThumbnail(null, SCALE);
   private final JLabel caption = new JLabel(" ", SwingConstants.CENTER);
   private final JLabel status = new JLabel(" ");
   private final JButton export = new JButton("Export...");
   private final JButton importBtn = new JButton("Import...");

   private ItemsData data;
   private ItemDef currentDef;
   private int archiveId = -1;
   private Runnable onIconChanged;
   private Runnable onSpriteReassigned;
   private File lastDir;

   ItemIconPanel() {
      super(new BorderLayout(4, 4));
      setBorder(BorderFactory.createTitledBorder("Icon (Sprites.xml.data)"));

      JPanel thumbHolder = new JPanel();
      JPanel raw = new JPanel(new BorderLayout());
      raw.add(thumb, BorderLayout.CENTER);
      raw.add(new JLabel("stored", SwingConstants.CENTER), BorderLayout.SOUTH);
      JPanel masked = new JPanel(new BorderLayout());
      masked.add(maskedThumb, BorderLayout.CENTER);
      masked.add(new JLabel("in game", SwingConstants.CENTER), BorderLayout.SOUTH);
      thumbHolder.add(raw);
      thumbHolder.add(masked);
      add(thumbHolder, BorderLayout.NORTH);
      add(caption, BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);

      JPanel buttons = new JPanel(new GridLayout(1, 2, 2, 0));
      buttons.add(export);
      buttons.add(importBtn);
      add(buttons, BorderLayout.PAGE_END);

      export.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            exportIcon();
         }
      });
      importBtn.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            importIcon();
         }
      });
   }

   void setOnIconChanged(Runnable onIconChanged) {
      this.onIconChanged = onIconChanged;
   }

   /** Fired after an import moved the item to a fresh sprite slot, so the detail form can re-show def.sprite. */
   void setOnSpriteReassigned(Runnable onSpriteReassigned) {
      this.onSpriteReassigned = onSpriteReassigned;
   }

   void show(ItemDef def, ItemsData data) {
      this.data = data;
      this.currentDef = def;
      status.setText(" ");

      try {
         data.loadIcons();
      } catch (IOException e) {
         archiveId = -1;
         thumb.setSprite(null);
         maskedThumb.setSprite(null);
         caption.setText(" ");
         status.setText("Could not load Sprites.xml.data: " + e.getMessage());
         export.setEnabled(false);
         importBtn.setEnabled(false);
         return;
      }

      archiveId = data.iconArchiveId(def);
      RscSprite sprite = data.icon(archiveId);
      thumb.setSprite(sprite);
      maskedThumb.setSprite(applyMask(sprite, def.getPictureMask()));
      caption.setText(sprite == null
         ? archiveId + " (missing)"
         : archiveId + "  " + sprite.width + "x" + sprite.height);
      export.setEnabled(sprite != null);
      importBtn.setEnabled(sprite != null);
   }

   private void exportIcon() {
      RscSprite sprite = data.icon(archiveId);
      if (sprite == null) {
         return;
      }
      JFileChooser chooser = fileChooser();
      chooser.setSelectedFile(new File(lastDir, archiveId + ".png"));
      if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File target = chooser.getSelectedFile();
      lastDir = target.getParentFile();
      try {
         ImageIO.write(sprite.toImage(), "png", target);
         status.setText("Exported to " + target.getName());
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Export failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void importIcon() {
      JFileChooser chooser = fileChooser();
      if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File source = chooser.getSelectedFile();
      lastDir = source.getParentFile();
      BufferedImage img;
      try {
         img = ImageIO.read(source);
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Could not read " + source.getName() + ": " + e,
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }
      if (img == null) {
         JOptionPane.showMessageDialog(this, source.getName() + " is not a readable image.",
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }

      /*
       * Sprite slots are shared: several items can carry the same sprite
       * number (all the mace variants sit on sprite 0 together), so blindly
       * replacing this slot's pixels changes every one of them -- exactly
       * how an icon imported "for" a new item once ended up on the Iron
       * Mace. When the slot is shared, offer a fresh private slot first.
       */
      boolean newSlot = false;
      java.util.List<String> others = currentDef != null ? data.otherSpriteUsers(currentDef) : java.util.Collections.<String>emptyList();
      if (!others.isEmpty()) {
         String preview = others.size() <= 6 ? String.join(", ", others)
            : String.join(", ", others.subList(0, 6)) + ", ... (" + others.size() + " total)";
         int choice = JOptionPane.showOptionDialog(this,
            "This sprite slot is shared -- replacing it also changes:\n" + preview,
            "Shared sprite slot", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null,
            new String[] {"Give this item its own new slot", "Replace for ALL of them", "Cancel"},
            "Give this item its own new slot");
         if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) {
            return;
         }
         newSlot = choice == 0;
      }

      // Mutate the already-decoded icon in place -- see
      // AnimationsData.replaceFrame()'s doc comment for why building a fresh
      // RscSprite via fromImage() would silently lose positioning fields.
      // (data.icon() decodes a fresh copy each call, so for the new-slot
      // path this same mutation seeds the new entry with the old slot's
      // positioning fields without touching the old slot's stored bytes.)
      RscSprite original = data.icon(archiveId);
      int w = img.getWidth(), h = img.getHeight();
      int[] rgba = new int[w * h];
      img.getRGB(0, 0, w, h, rgba, 0, w);
      original.width = w;
      original.height = h;
      original.pixels = SpriteImportNormalizer.normalize(rgba);

      if (newSlot) {
         int spriteNumber = data.allocateSpriteNumber();
         archiveId = data.iconArchiveIdFor(spriteNumber);
         data.addIcon(archiveId, original);
         currentDef.sprite = spriteNumber;
         data.markItemsDirty();
         status.setText("New slot: sprite " + spriteNumber + " (archive " + archiveId + ") from " + source.getName());
      } else {
         data.replaceIcon(archiveId, original);
         status.setText("Replaced from " + source.getName());
      }
      thumb.setSprite(original);
      maskedThumb.setSprite(applyMask(original, currentDef != null ? currentDef.getPictureMask() : 0));
      caption.setText(archiveId + "  " + original.width + "x" + original.height);
      if (newSlot && onSpriteReassigned != null) {
         onSpriteReassigned.run();
      }
      if (onIconChanged != null) {
         onIconChanged.run();
      }
   }

   /** The client's tint (see maskedThumb): grey pixels take the mask, coloured ones do not. */
   private static RscSprite applyMask(RscSprite sprite, int mask) {
      if (sprite == null) {
         return null;
      }
      if (mask == 0) {
         return sprite; // 0 means untinted -- plotScale2 substitutes white
      }
      RscSprite tinted = new RscSprite();
      tinted.width = sprite.width;
      tinted.height = sprite.height;
      tinted.xOffset = sprite.xOffset;
      tinted.yOffset = sprite.yOffset;
      tinted.fullWidth = sprite.fullWidth;
      tinted.fullHeight = sprite.fullHeight;
      tinted.pixels = new int[sprite.pixels.length];
      int mr = mask >> 16 & 0xFF, mg = mask >> 8 & 0xFF, mb = mask & 0xFF;
      for (int i = 0; i < sprite.pixels.length; i++) {
         int p = sprite.pixels[i];
         if (p >>> 24 == 0) {
            tinted.pixels[i] = p; // alpha 0 = RscSprite's decoded transparent sentinel
            continue;
         }
         // Keep the alpha byte: decode() normalises opaque pixels to alpha
         // 0xFF and toImage() composites by it, so a bare 24-bit result
         // would render every tinted pixel invisible.
         int r = p >> 16 & 0xFF, g = p >> 8 & 0xFF, b = p & 0xFF;
         tinted.pixels[i] = r == g && g == b
            ? (p & 0xFF000000) | (r * mr >> 8 << 16) | (g * mg >> 8 << 8) | (b * mb >> 8)
            : p;
      }
      return tinted;
   }

   private JFileChooser fileChooser() {
      JFileChooser chooser = new JFileChooser(lastDir);
      chooser.setFileFilter(new FileNameExtensionFilter("PNG image", "png"));
      return chooser;
   }
}
