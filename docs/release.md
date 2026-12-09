# Release: signing and uploading

CI builds an **unsigned** release bundle. The owner signs it on their own machine with the upload key
and uploads it to Google Play; Play App Signing holds the app signing key. The upload key, its
password and the keystore never enter this repository, CI, a test runner or any agent.

## Once: the upload key

Create the upload key on your own machine and back it up (two places, one offline). Keep it outside
any repository; `*.jks` and `*.keystore` are ignored here anyway.

```sh
keytool -genkeypair -v -keystore fernseher-upload.jks -alias upload \
  -keyalg RSA -keysize 4096 -validity 10000
```

Nothing needs registering beforehand. New apps use Play App Signing by default: when you create the
first release (e.g. Test and release → Testing → Internal testing → Create new release), the release
page shows Play App Signing with a Google-generated app signing key. Keep that default; don't use
"Change app signing key". The first bundle you upload signed with this key makes it the upload key.

The certificate's public SHA-256 fingerprint of the **app signing key** (Play Console → Test and
release → App integrity) goes into `assetlinks.json` on the website for App Links (M3). It is public;
nothing secret is needed for it.

## Each release

1. Take the bundle from the CI run of the commit you want to ship: the artifact
   `fernseher-unsigned-release-aab` holds `app-release.aab` and `mapping.txt`.
   ```sh
   gh run download <run-id> -n fernseher-unsigned-release-aab
   ```
2. Sign it with the upload key (jarsigner comes with every JDK):
   ```sh
   jarsigner -keystore fernseher-upload.jks -sigalg SHA256withRSA -digestalg SHA-256 \
     app-release.aab upload
   jarsigner -verify app-release.aab
   ```
3. Upload `app-release.aab` in the Play Console (first to internal testing), and upload `mapping.txt`
   for the same version (App bundle explorer → the version → Downloads → ReTrace mapping file), so
   crash reports are readable.

`versionCode` must grow with every upload; it is set in `app/build.gradle.kts`.
