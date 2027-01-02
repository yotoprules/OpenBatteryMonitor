package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;

/** Draws barcodes, spoils them a little, and reads them back the way the camera would. */
public class CodeTest {
    static byte[] photo(BarcodeFormat f, String text, boolean turned, java.util.Random r) throws Exception {
        int w = 1280, h = 720;
        BitMatrix m = new MultiFormatWriter().encode(text, f, f == BarcodeFormat.QR_CODE ? 300 : 560, f == BarcodeFormat.QR_CODE ? 300 : 140);
        byte[] g = new byte[w * h * 3 / 2];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int a = (turned ? y : x) - 80, b = (turned ? x : y) - 200;
            boolean in = a >= 0 && b >= 0 && a < m.getWidth() && b < m.getHeight();
            int v = (in && m.get(a, b) ? 60 : 170) + x / 40 + r.nextInt(24) - 12;
            g[y * w + x] = (byte) v;
        }
        return g;
    }
    public static void main(String[] args) throws Exception {
        java.util.Random r = new java.util.Random(1); int n = 0;
        for (boolean old : new boolean[]{false, true}) { // as on Android 6
        CodeReader c = new CodeReader(old);
        for (BarcodeFormat f : new BarcodeFormat[]{BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.QR_CODE})
            for (boolean t : new boolean[]{false, true}) {
                String got = c.read(photo(f, "50547B123456", t, r), 1280, 720);
                if (!"50:54:7B:12:34:56".equals(got)) throw new AssertionError(f + " turned=" + t + " gave " + got);
                n++;
            }
        if (c.read(photo(BarcodeFormat.CODE_128, "5012345678900", false, r), 1280, 720) != null) throw new AssertionError("took another product's barcode");
        if (c.read(new byte[1280 * 720 * 3 / 2], 1280, 720) != null) throw new AssertionError("blank");
        n += 2;
        }
        System.out.println(n + " barcode checks passed");
    }
}
