package com.nutomic.syncthingandroid.http;

import android.annotation.SuppressLint;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;

import javax.net.ssl.X509TrustManager;

/*
 * TrustManager checking against the local Syncthing instance's configured https certificate.
 *
 * Based on http://stackoverflow.com/questions/16719959#16759793
 */
class SyncthingTrustManager implements X509TrustManager {

    private static final String TAG = "SyncthingTrustManager";

    private final File mHttpsCertPath;

    SyncthingTrustManager(File httpsCertPath) {
        mHttpsCertPath = httpsCertPath;
    }

    @Override
    @SuppressLint("TrustAllX509TrustManager")
    public void checkClientTrusted(X509Certificate[] chain, String authType)
            throws CertificateException {
    }

    /**
     * Verifies leaf cert against https-cert.pem from config by byte-for-byte comparison
     */
    @Override
    public void checkServerTrusted(X509Certificate[] certs,
                                   String authType) throws CertificateException {
        InputStream is = null;
        try {
            is = new FileInputStream(mHttpsCertPath);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            X509Certificate pinned = (X509Certificate) cf.generateCertificate(is);

            if (certs == null || certs.length == 0) {
                throw new CertificateException("Certificate not present!");
            }
            if (pinned == null) {
                throw new CertificateException("Could not read pinned certificate from https-cert.pem!");
            }
            X509Certificate leaf = certs[0];
            if (!Arrays.equals(leaf.getEncoded(), pinned.getEncoded())) {
                throw new CertificateException("Presented certificate does not match the pinned certificate!");
            }
        } catch (FileNotFoundException e) {
            throw new CertificateException("Untrusted Certificate!", e);
        } finally {
            try {
                if (is != null)
                    is.close();
            } catch (IOException e) {
                Log.w(TAG, e);
            }
        }
    }
    public X509Certificate[] getAcceptedIssuers() {
        return null;
    }
}
