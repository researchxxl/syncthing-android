### Use your own HTTPS certificate for the Web GUI

By default, Syncthing creates its own **self-signed** certificate for the local Web GUI / API, and
the app pins that exact certificate. If you'd rather use a certificate signed by your own
Certificate Authority (CA) — for example one issued by a private CA such as
[Smallstep](https://smallstep.com/), an internal company CA, or a public CA — you can replace the
built-in certificate and the app will still be able to talk to Syncthing.

This is an advanced, optional setup. The default self-signed certificate is perfectly secure for
local use, so only do this if you specifically need a CA-signed certificate.

---

### Before you start

You will need:

1. **A certificate and its private key** for the Syncthing Web GUI, in PEM format. The private key
   must be **unencrypted** — Syncthing cannot read a password-protected key, and the app will refuse
   one rather than let you apply it. If yours is encrypted, decrypt it first:

   ```
   openssl pkcs8 -topk8 -nocrypt -in encrypted-key.pem -out https-key.pem
   ```
2. **The full certificate chain** in the certificate file. The file should contain your server
   (leaf) certificate **followed by any intermediate certificate(s)**, in order. If you only put
   the leaf certificate in the file, browsers may not be able to link it back to your root CA. The
   app pins the leaf certificate directly, so it does not require the full chain or a trusted CA.
3. **A trusted root CA is optional for the app.** Install it on the phone only if you also want
   Android browsers to trust the Web GUI certificate.

> The hostname in the certificate does **not** matter. The app always connects to your local
> Syncthing on the loopback address (`127.0.0.1`), and it does not require the certificate to be
> issued for `127.0.0.1`. (If you also use Syncthing's "Remote access" feature from other devices,
> add the relevant hostnames/IPs to the certificate's SAN for those devices — that is independent
> of the app on the phone.)

---

### Method A — in the app (recommended)

The app has a built-in screen that validates your certificate before applying it and restarts
Syncthing for you, rolling back automatically if anything goes wrong.

1. In the app, go to **Settings → Syncthing Options → Web GUI → Custom HTTPS certificate**.
2. Tap **Select certificate (.pem)** and choose your certificate file (leaf + full chain), then
   **Select private key (.pem)** and choose the matching key. (If you pick them in the wrong order,
   the app sorts it out automatically.)
3. Review the validation checklist:
   - **Certificate chain** — is the full chain present?
   - **Trusted by this device** — will Android browsers trust it? This is informational; the app
     pins the exact certificate and does not require CA trust.
   - **Validity period** — not expired / not yet valid.
   - **Private key** — does the key match the certificate?
4. Tap **Apply certificate**. Syncthing restarts with the new certificate, and the app then confirms
   that the certificate actually in use is the one you supplied. If Syncthing didn't come back
   online, or it rejected the certificate and generated its own instead, the previous certificate is
   restored automatically and the reason stays on screen with a link to this page.

To go back to the default, use **Reset to auto-generated certificate** on the same screen — Syncthing
creates a fresh self-signed certificate.

> This screen only appears when the Web UI is served over HTTPS (it is on all modern Android
> versions).

---

### Method B — manually via config export/import

Use this if you prefer editing files directly.

1. In the app, go to **Settings → Import and Export** and **export** your configuration. This
   creates `config.zip` (by default at
   `/storage/emulated/0/backups/syncthing/config.zip`). See also
   [How can I access the config and key files?](Access-Syncthing-config-and-key-files.md).
2. Open `config.zip` and replace these two files with your own:
   - `https-cert.pem` — your certificate **including the full chain** (leaf + intermediate(s)).
   - `https-key.pem` — the matching **private key**.

   Leave everything else (`config.xml`, `cert.pem`, `key.pem`, the database, etc.) unchanged.
3. Put the updated files back into `config.zip` (keep the same file names and the same archive
   layout), and copy it back to the export location.
4. In the app, go to **Settings → Import and Export** and **import** the configuration.
5. Start/restart Syncthing. The app should now connect normally, and the local Web GUI should open
   using your certificate.

---

### If the app can't connect after the change

If Syncthing is clearly running and syncing, you can open the Web GUI in a normal browser, but the
**app itself** never finishes loading (it shows your folders/devices but stays stuck, or the API
seems unreachable), check the following — almost always it's one of these:

- **Android browsers do not trust the certificate.** Install the issuing root CA on the phone if
  you want to open the Web GUI in a browser. This does not affect the app's exact certificate pin.
- **The app is using a different certificate than the one in `https-cert.pem`.** The app requires
  the presented leaf certificate to exactly match the first certificate in that file.
- **The wrong key was used.** `https-key.pem` must be the private key that matches the leaf
  certificate in `https-cert.pem`.
- **The key is encrypted.** Syncthing cannot read a password-protected key. Note what it does in that
  case: rather than failing, it quietly generates a *new self-signed* certificate and starts with
  that, so the Web GUI keeps working and your certificate is simply gone. Method A detects this and
  puts your previous certificate back; with Method B there is nothing to warn you.
- **The archive layout changed.** When repacking `config.zip`, keep the original file names and
  structure so the import recognizes the files.

Method A (the in-app screen) checks the certificate validity and key match before applying, so it's
the easier path if you're unsure.

---

### Good to know (security & privacy)

- The app only ever talks to the Syncthing instance **on the same phone**, over the loopback
  interface (`127.0.0.1`). Your API key and configuration never leave the device for these calls,
  even if you enable "Remote access".
- The app pins the exact leaf certificate in `https-cert.pem` for both REST API and Web GUI
  connections. It does not fall back to certificates trusted by Android.
- Android CA trust only affects other apps, such as browsers, and does not change how Syncthing
  verifies the other devices you sync with (that uses Syncthing's own device-ID-based security).
- Reverting is easy: use **Reset to auto-generated certificate** (Method A), import an unmodified
  `config.zip`, and the app goes back to the default self-signed certificate.
