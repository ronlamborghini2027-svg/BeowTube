# BeowTube
1. Google Cloud: enable "YouTube Data API v3", create an API key.
2. Android Studio: put `YT_API_KEY=yourkey` in `~/.gradle/gradle.properties`, open folder, Run.
   Or GitHub: push this folder, add secret `YT_API_KEY`, download the APK from the Actions run.
Release: `gradle assembleRelease`, then sign with your own keystore.
The key is inside the APK: restrict it to this API and don't share the APK. Search has a small daily quota.
