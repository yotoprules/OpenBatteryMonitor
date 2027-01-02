package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.qrcode.QRCodeMultiReader;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Finds a monitor's serial number in a grey camera picture. No Android classes. */
final class CodeReader {
    private final MultiFormatReader reader = new MultiFormatReader();

    /** Finds QR codes before Android 7, where ZXing's usual way stops with an error: it needs List.sort, which came with Android 7. */
    private final QRCodeMultiReader squares;

    CodeReader(boolean old) {
        squares = old ? new QRCodeMultiReader() : null;
        Map<DecodeHintType, Object> h = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
        h.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        List<BarcodeFormat> f = new ArrayList<BarcodeFormat>(Arrays.asList(BarcodeFormat.CODE_128, BarcodeFormat.CODE_39,
                BarcodeFormat.CODE_93, BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX));
        if (old) f.remove(BarcodeFormat.QR_CODE);
        h.put(DecodeHintType.POSSIBLE_FORMATS, f);
        reader.setHints(h);
    }

    /** grey: at least w*h brightness bytes. Barcodes with lines are tried both ways round. */
    String read(byte[] grey, int w, int h) {
        String s = decode(grey, w, h);
        if (s != null) return s;
        byte[] r = new byte[w * h];
        for (int y = 0, i = 0; y < h; y++) for (int x = 0; x < w; x++, i++) r[x * h + h - 1 - y] = grey[i];
        return decode(r, h, w);
    }

    private String decode(byte[] g, int w, int h) {
        BinaryBitmap b = new BinaryBitmap(new HybridBinarizer(new PlanarYUVLuminanceSource(g, w, h, 0, 0, w, h, false)));
        try {
            return serial(reader.decodeWithState(b).getText());
        } catch (ReaderException e) {
            return squares == null ? null : square(b);
        } finally {
            reader.reset();
        }
    }

    private String square(BinaryBitmap b) {
        try {
            for (Result r : squares.decodeMultiple(b)) {
                String s = serial(r.getText());
                if (s != null) return s;
            }
        } catch (ReaderException ignored) {}
        return null;
    }

    /** The code is the Bluetooth address: "AABBCCDDEEFF" to "AA:BB:CC:DD:EE:FF". Null for other barcodes. */
    static String serial(String text) {
        String s = text.replaceAll("[\\s:-]", "").toUpperCase(Locale.ROOT);
        return s.matches("[0-9A-F]{12}") ? s.replaceAll("(..)(?!$)", "$1:") : null;
    }
}
