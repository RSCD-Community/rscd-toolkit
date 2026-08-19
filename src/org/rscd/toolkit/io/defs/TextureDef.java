package org.rscd.toolkit.io.defs;

/*
 * One entry of the client's Textures.xml.data (client-only -- the server
 * never reads textures). The texture's ID is its INDEX in the array, and a
 * model face's fill value >= 0 is exactly that index; the pixels live in
 * Sprites.xml.data at archive id SPRITE_TEXTURE_START (3220) + index. The
 * two names are purely descriptive to the client (loadTextures reads only
 * the sprite), but they are what humans search by, so the toolkit treats
 * them as the texture's editable label.
 */
public class TextureDef {
   public String dataName;
   public String animationName;
}
