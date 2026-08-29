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
      if (!fitToSlot(original, img)) {
         JOptionPane.showMessageDialog(this, source.getName() + " has no opaque pixels.",
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }

      /* Warned about rather than scaled: resampling somebody's pixels behind
         their back is a worse outcome than telling them the art is too big. */
      if (original.width > original.fullWidth || original.height > original.fullHeight) {
         JOptionPane.showMessageDialog(this,
            source.getName() + " draws " + original.width + "x" + original.height
               + " of art, but an item icon has only " + original.fullWidth + "x"
               + original.fullHeight + " to sit in.\nIt will be clipped. Redraw it smaller.",
            "rscd-toolkit", JOptionPane.WARNING_MESSAGE);
      }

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


   /**
    * Lay an imported PNG into the slot's canvas.
    *
    * A stored icon is its own bounding box plus an offset into a canvas every
    * item icon shares -- 48 by 32 for all 461 of the real ones. The PNG's own
    * canvas is therefore not the icon's size, it is just however much
    * transparent margin the artist's export happened to leave, and two icons
    * drawn at the same scale can arrive 42x35 and 13x15. So the margin is
    * measured off and thrown away, and the art is centred on the canvas.
    *
    * The offsets in particular must be RECOMPUTED, not inherited. Keeping the
    * previous occupant's offsets is what made imports land differently from
    * each other: the numbers positioned art that is no longer there, so each
    * new icon sat wherever the old one used to, and no two agreed.
    *
    * Jagex placed these by eye and centring will not reproduce their exact
    * numbers -- coins sit at (16,10) where centred would be (11,6). Centring
    * is chosen because it is predictable: an artist who wants the icon a
    * little lower moves it in the source art and sees exactly that move,
    * which is not true when the result depends on what used to be in the slot.
    */
   private static boolean fitToSlot(RscSprite slot, BufferedImage img) {
      int iw = img.getWidth(), ih = img.getHeight();
      int[] rgba = new int[iw * ih];
      img.getRGB(0, 0, iw, ih, rgba, 0, iw);

      /* The sprite format has no alpha -- one sentinel colour is the whole of
         its transparency -- so a pixel is in or out at the same halfway point
         SpriteImportNormalizer uses. Soft anti-aliased edges do not survive
         this and never did; art for these wants hard edges. */
      int minX = iw, minY = ih, maxX = -1, maxY = -1;
      for (int y = 0; y < ih; y++) {
         for (int x = 0; x < iw; x++) {
            if ((rgba[y * iw + x] >>> 24) >= 128) {
               if (x < minX) minX = x;
               if (x > maxX) maxX = x;
               if (y < minY) minY = y;
               if (y > maxY) maxY = y;
            }
         }
      }
      if (maxX < 0) {
         return false;
      }

      int w = maxX - minX + 1, h = maxY - minY + 1;
      int[] cropped = new int[w * h];
      for (int y = 0; y < h; y++) {
         for (int x = 0; x < w; x++) {
            cropped[y * w + x] = rgba[(minY + y) * iw + minX + x];
         }
      }

      /* A slot with no canvas recorded is not a thing the real archive
         contains, but a brand new one can reach here before it has been
         written; fall back to the size every genuine item icon uses. */
      int fw = slot.fullWidth > 0 ? slot.fullWidth : ICON_CANVAS_W;
      int fh = slot.fullHeight > 0 ? slot.fullHeight : ICON_CANVAS_H;

      slot.width = w;
      slot.height = h;
      slot.fullWidth = fw;
      slot.fullHeight = fh;
      slot.xOffset = Math.max(0, (fw - w) / 2);
      slot.yOffset = Math.max(0, (fh - h) / 2);
      slot.pixels = SpriteImportNormalizer.normalize(cropped);
      return true;
   }

   /** What every one of the 461 real item icons records as its canvas. */
   private static final int ICON_CANVAS_W = 48;
   private static final int ICON_CANVAS_H = 32;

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
