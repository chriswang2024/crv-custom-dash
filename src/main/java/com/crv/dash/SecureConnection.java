package com.crv.dash;

import android.util.Base64;

import org.conscrypt.Conscrypt;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.Provider;
import java.security.cert.CertificateFactory;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * HTTPS for Android 4.2. Its own version has none of the ciphers that GitHub accepts and lacks the newer
 * certificate authorities, so this uses the bundled Conscrypt library and the roots in assets/update/roots.pem.
 */
final class SecureConnection {
    private final SSLSocketFactory sockets;

    SecureConnection(InputStream roots) throws IOException {
        try {
            KeyStore trusted = KeyStore.getInstance(KeyStore.getDefaultType());
            trusted.load(null, null);
            // Conscrypt reads the roots too. Android 4.2's own reader is particular about the file's layout.
            Provider conscrypt = Conscrypt.newProvider();
            CertificateFactory reader = CertificateFactory.getInstance("X.509", conscrypt);
            BufferedReader lines = new BufferedReader(new InputStreamReader(roots, "UTF-8"));
            StringBuilder root = null;
            int count = 0;
            for (String line; (line = lines.readLine()) != null; ) {
                if (line.startsWith("-----BEGIN")) {
                    root = new StringBuilder();
                } else if (line.startsWith("-----END") && root != null) {
                    byte[] encoded = Base64.decode(root.toString(), Base64.DEFAULT);
                    trusted.setCertificateEntry("root" + count++,
                            reader.generateCertificate(new ByteArrayInputStream(encoded)));
                    root = null;
                } else if (root != null) {
                    root.append(line);
                }
            }
            TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(trusted);
            SSLContext context = SSLContext.getInstance("TLS", conscrypt);
            context.init(null, trust.getTrustManagers(), null);
            sockets = context.getSocketFactory();
        } catch (GeneralSecurityException | LinkageError error) {
            throw new IOException("secure connection unavailable (" + error + ")");
        }
    }

    /** Opens a page, following GitHub's redirects. Every step has to be HTTPS. */
    HttpURLConnection open(String address) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop < 6; hop++) {
            if (!"https".equals(url.getProtocol())) throw new IOException("unexpected address");
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setSSLSocketFactory(sockets);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(30_000);
            connection.setRequestProperty("User-Agent", "crv-custom-dash");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("Connection", "close");
            int code = connection.getResponseCode();
            if (code == 200) return connection;
            String next = connection.getHeaderField("Location");
            connection.disconnect();
            if (code < 300 || code >= 400 || next == null) throw new IOException("GitHub answered " + code);
            url = new URL(url, next);
        }
        throw new IOException("too many redirects");
    }
}
