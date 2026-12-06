# TheMuiz Base64 for Android

The native Android project is in `android-app/`. It packages the existing Base64 interface into an Android WebView app and registers Android `ACTION_SEND` / `ACTION_SEND_MULTIPLE` intent filters for any MIME type.

## Install the APK

The installable debug APK is built by the **Build Android APK** GitHub Actions workflow. Open the repository's Actions tab, choose the latest successful run, and download the `themuiz-base64-android-apk` artifact. Extract `app-debug.apk`, then open it on Android and allow installation from that source if prompted.

## Share into the app

After installation, choose Share in another Android app and select **TheMuiz Base64**. Shared text is placed in the text encoder; shared files (images, audio, documents and other file types) are encoded as a MIME-aware Base64 data URL. The app handles one file at a time and currently caps a shared file at 64 MB. File processing is local; it is not uploaded.

The browser-hosted PWA remains available at https://themuiz99.github.io/Themuiz-Bass-64-Decode-Encode/, but it is not required for installing or using the APK.
