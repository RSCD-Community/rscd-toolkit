package org.rscd.toolkit.archive;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/*
 * A bzip2 DECODER, written from the published bzip2 format description --
 * not ported from the client's DataFileDecrypter (this repo keeps decompiled
 * code out; see JagArchive's history note). Decode-only on purpose: the JAG
 * container's header carries both an unpacked and a packed size, and the
 * client accepts packed == unpacked as "stored raw", so the toolkit never
 * needs to COMPRESS -- it reads Jagex's compressed archives and writes its
 * own archives stored flat.
 *
 * The game's archives strip the four-byte "BZh1" stream magic, so decode()
 * starts directly at the first block header and takes the block size ("1" =
 * 100k) as a given. Randomised blocks (deprecated in bzip2 itself, never
 * produced by any encoder Jagex used) are rejected rather than half-handled.
 *
 * Format walked per block: 48-bit block magic 0x314159265359 (end-of-stream
 * magic 0x177245385090), 32-bit CRC (read, not verified -- the container has
 * its own length checks), 1 randomised bit, 24-bit BWT origin pointer, the
 * two-level symbol-presence bitmap, the group count / selector list (MTF
 * coded in unary), the delta-coded Huffman code lengths per group, then the
 * Huffman-coded MTF/RLE2 symbol stream; afterwards the inverse
 * Burrows-Wheeler transform and the final byte-level RLE (four equal bytes
 * followed by a repeat count).
 */
public final class Bzip2 {

   private final byte[] in;
   private int bitPos; // absolute bit position within `in`

   private Bzip2(byte[] in, int offset) {
      this.in = in;
      this.bitPos = offset * 8;
   }

   /** Decode a headerless (magic-stripped) bzip2 stream of 100k blocks. */
   public static byte[] decode(byte[] data, int offset) throws IOException {
      return new Bzip2(data, offset).run();
   }

   private int bits(int n) {
      int v = 0;
      for (int i = 0; i < n; i++) {
         v = (v << 1) | (in[bitPos >> 3] >> (7 - (bitPos & 7)) & 1);
         bitPos++;
      }
      return v;
   }

   private byte[] run() throws IOException {
      ByteArrayOutputStream out = new ByteArrayOutputStream(in.length * 3);
      while (true) {
         long magic = ((long) bits(24) << 24) | bits(24);
         if (magic == 0x177245385090L) {
            return out.toByteArray(); // end-of-stream; combined CRC follows, nothing after it matters
         }
         if (magic != 0x314159265359L) {
            throw new IOException("bzip2: bad block magic " + Long.toHexString(magic));
         }
         bits(32); // block CRC
         if (bits(1) != 0) {
            throw new IOException("bzip2: randomised block (unsupported)");
         }
         decodeBlock(out);
      }
   }

   private void decodeBlock(ByteArrayOutputStream out) throws IOException {
      int origPtr = bits(24);

      // Which byte values occur in this block: a 16-bit map of 16-value
      // ranges, then a 16-bit map per present range.
      boolean[] used = new boolean[256];
      int nUsed = 0;
      int ranges = bits(16);
      for (int r = 0; r < 16; r++) {
         if ((ranges & 1 << 15 - r) != 0) {
            int m = bits(16);
            for (int b = 0; b < 16; b++) {
               if ((m & 1 << 15 - b) != 0) {
                  used[r * 16 + b] = true;
                  nUsed++;
               }
            }
         }
      }
      int[] symToByte = new int[nUsed];
      int si = 0;
      for (int b = 0; b < 256; b++) {
         if (used[b]) {
            symToByte[si++] = b;
         }
      }
      int alphaSize = nUsed + 2; // RUNA, RUNB, the byte symbols, EOB

      int nGroups = bits(3);
      int nSelectors = bits(15);
      if (nGroups < 2 || nGroups > 6) {
         throw new IOException("bzip2: bad group count " + nGroups);
      }

      // Selectors, MTF-coded in unary against the group list.
      int[] selectors = new int[nSelectors];
      int[] mtfGroups = new int[nGroups];
      for (int g = 0; g < nGroups; g++) {
         mtfGroups[g] = g;
      }
      for (int s = 0; s < nSelectors; s++) {
         int j = 0;
         while (bits(1) == 1) {
            j++;
         }
         if (j >= nGroups) {
            throw new IOException("bzip2: selector out of range");
         }
         int v = mtfGroups[j];
         while (j > 0) {
            mtfGroups[j] = mtfGroups[j - 1];
            j--;
         }
         mtfGroups[0] = v;
         selectors[s] = v;
      }

      // Code lengths per group: 5-bit start, then +-1 deltas.
      int[][] len = new int[nGroups][alphaSize];
      for (int g = 0; g < nGroups; g++) {
         int l = bits(5);
         for (int a = 0; a < alphaSize; a++) {
            while (bits(1) == 1) {
               l += bits(1) == 0 ? 1 : -1;
            }
            if (l < 1 || l > 20) {
               throw new IOException("bzip2: bad code length " + l);
            }
            len[g][a] = l;
         }
      }

      // Canonical Huffman tables: limit/base per length, perm by (length, order).
      int[][] limit = new int[nGroups][21 + 1];
      int[][] base = new int[nGroups][21 + 1];
      int[][] perm = new int[nGroups][alphaSize];
      int[] minLens = new int[nGroups];
      for (int g = 0; g < nGroups; g++) {
         int minLen = 20, maxLen = 1;
         for (int a = 0; a < alphaSize; a++) {
            if (len[g][a] > maxLen) {
               maxLen = len[g][a];
            }
            if (len[g][a] < minLen) {
               minLen = len[g][a];
            }
         }
         minLens[g] = minLen;
         int pp = 0;
         for (int l = minLen; l <= maxLen; l++) {
            for (int a = 0; a < alphaSize; a++) {
               if (len[g][a] == l) {
                  perm[g][pp++] = a;
               }
            }
         }
         int[] cnt = new int[21 + 1];
         for (int a = 0; a < alphaSize; a++) {
            cnt[len[g][a] + 1]++;
         }
         for (int l = 1; l < cnt.length; l++) {
            cnt[l] += cnt[l - 1];
         }
         int vec = 0;
         for (int l = minLen; l <= maxLen; l++) {
            vec += cnt[l + 1] - cnt[l];
            limit[g][l] = vec - 1;
            vec <<= 1;
         }
         for (int l = minLen + 1; l <= maxLen; l++) {
            base[g][l] = ((limit[g][l - 1] + 1) << 1) - cnt[l];
         }
      }

      // The MTF/RLE2 symbol stream -> BWT block bytes (as counts + buffer).
      int limitEOB = alphaSize - 1;
      byte[] mtf = new byte[nUsed];
      for (int i = 0; i < nUsed; i++) {
         mtf[i] = (byte) i;
      }
      // 100k block size for the game's "BZh1" streams; a generous margin
      // because RLE2 expansion is bounded by the block, not the input.
      byte[] block = new byte[100000 + 10];
      int blockLen = 0;
      int groupNo = -1, groupPos = 0, gSel = 0;
      int runLen = 0, runBit = 0;
      while (true) {
         if (groupPos == 0) {
            groupNo++;
            if (groupNo >= nSelectors) {
               throw new IOException("bzip2: ran out of selectors");
            }
            groupPos = 50;
            gSel = selectors[groupNo];
         }
         groupPos--;
         int l = minLens[gSel];
         int vec = bits(l);
         while (l <= 20 && vec > limit[gSel][l]) {
            l++;
            vec = (vec << 1) | bits(1);
         }
         if (l > 20) {
            throw new IOException("bzip2: bad huffman code");
         }
         int sym = perm[gSel][vec - base[gSel][l]];

         if (sym == 0 || sym == 1) { // RUNA / RUNB accumulate a bijective base-2 run
            runLen += (sym + 1) << runBit;
            runBit++;
            continue;
         }
         if (runLen > 0) {
            byte b = (byte) symToByte[mtf[0] & 0xFF];
            if (blockLen + runLen > 100000) {
               throw new IOException("bzip2: block overrun");
            }
            for (int i = 0; i < runLen; i++) {
               block[blockLen++] = b;
            }
            runLen = 0;
            runBit = 0;
         }
         if (sym == limitEOB) {
            break;
         }
         // Ordinary symbol: MTF index sym-1.
         int j = sym - 1;
         byte v = mtf[j];
         while (j > 0) {
            mtf[j] = mtf[j - 1];
            j--;
         }
         mtf[0] = v;
         if (blockLen >= 100000) {
            throw new IOException("bzip2: block overrun");
         }
         block[blockLen++] = (byte) symToByte[v & 0xFF];
      }
      if (origPtr >= blockLen) {
         throw new IOException("bzip2: bad BWT origin");
      }

      // Inverse BWT: counting sort by byte value gives, for each position in
      // the last column, its successor position; walk from origPtr.
      int[] counts = new int[256];
      for (int i = 0; i < blockLen; i++) {
         counts[block[i] & 0xFF]++;
      }
      int[] bases = new int[256];
      int total = 0;
      for (int b = 0; b < 256; b++) {
         bases[b] = total;
         total += counts[b];
      }
      int[] next = new int[blockLen];
      for (int i = 0; i < blockLen; i++) {
         next[bases[block[i] & 0xFF]++] = i;
      }

      // Walk the transform and undo the final RLE1 (4 equal bytes + count).
      int pos = next[origPtr];
      int prev = -1, sameRun = 0;
      for (int i = 0; i < blockLen; i++) {
         int b = block[pos] & 0xFF;
         pos = next[pos];
         if (sameRun == 4) { // this byte is a repeat count, not data
            for (int r = 0; r < b; r++) {
            out.write(prev);
            }
            sameRun = 0;
            prev = -1;
            continue;
         }
         if (b == prev) {
            sameRun++;
         } else {
            sameRun = 1;
            prev = b;
         }
         out.write(b);
      }
   }
}
