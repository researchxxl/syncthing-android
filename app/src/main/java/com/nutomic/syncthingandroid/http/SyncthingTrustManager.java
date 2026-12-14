package com.nutomic.syncthingandroid.http;

import android.annotation.SuppressLint;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

import javax.net.ssl.X509TrustManager;

/*
 * TrustManager checking against the local Syncthing instance's https public key.
 *
 * Based on http://stackoverflow.com/questions/16719959#16759793
 *
 * The local Syncthing instance's exact leaf certificate is pinned from https-cert.pem.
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
     * Accepts only the exact leaf certificate stored in {@link #mHttpsCertPath}.
     */
    @Override
    public void checkServerTrusted(X509Certificate[] certs,
                                   String authType) throws CertificateException {
        verifyAgainstPinnedCert(certs);
    }

    /**
     * Verifies the presented leaf certificate against the certificate pinned in
     * {@link #mHttpsCertPath}.
     */
    private void verifyAgainstPinnedCert(X509Certificate[] certs) throws CertificateException {
        if (certs == null || certs.length == 0 || certs[0] == null) {
            throw new CertificateException("No server certificate presented.");
        }

        InputStream is = null;
        try {
            is = new FileInputStream(mHttpsCertPath);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            X509Certificate pinned = (X509Certificate) cf.generateCertificate(is);
            if (!Arrays.equals(certs[0].getEncoded(), pinned.getEncoded())) {
                throw new CertificateException("Untrusted Certificate!");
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
