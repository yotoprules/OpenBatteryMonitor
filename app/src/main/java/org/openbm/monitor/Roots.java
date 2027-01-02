package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Context;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Collections;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * Before Android 8 phones don't know the newer authorities that vouch for websites, and no longer get updates that would add them.
 * This trusts what the phone trusts plus the ones in res/raw/roots.pem, which the map server's certificates come from.
 */
final class Roots {
    private static SSLSocketFactory made;

    private Roots() {}

    /** Null when it can't be made; then the phone's own list has to do. */
    static synchronized SSLSocketFactory get(Context c) {
        if (made != null) return made;
        try (InputStream i = c.getResources().openRawResource(R.raw.roots)) {
            KeyStore all = KeyStore.getInstance(KeyStore.getDefaultType()), phone = KeyStore.getInstance("AndroidCAStore");
            all.load(null, null);
            phone.load(null, null);
            for (String s : Collections.list(phone.aliases())) if (s.startsWith("system:")) all.setCertificateEntry(s, phone.getCertificate(s));
            int n = 0;
            for (Certificate x : CertificateFactory.getInstance("X.509").generateCertificates(i)) all.setCertificateEntry("more" + n++, x);
            TrustManagerFactory t = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            t.init(all);
            SSLContext s = SSLContext.getInstance("TLS");
            s.init(null, t.getTrustManagers(), null);
            made = s.getSocketFactory();
        } catch (Exception e) {
            android.util.Log.w("OpenBM", "newer website authorities not added", e);
        }
        return made;
    }
}
