# MCQ Master – Android app

The MCQ Master quiz app, packed as an Android app. The whole app lives in
`app/src/main/assets/www` and runs fully offline inside a WebView.

Every push to `main` builds an unsigned Android App Bundle with GitHub Actions
and puts it on the `build-output` branch. Sign it with your upload key before
uploading it to Google Play:

```bash
jarsigner -keystore mcqmaster-upload.jks -signedjar mcq-master.aab mcq-master-unsigned.aab mcqmaster
```

To release an update: change the files in `app/src/main/assets/www`, raise
`versionCode` (and `versionName`) in `app/build.gradle`, and push.
