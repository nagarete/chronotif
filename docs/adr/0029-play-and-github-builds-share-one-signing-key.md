# Play and GitHub builds share one signing key

Chronotif ships as an APK on GitHub Releases and is going to Google Play. Android updates an app in place only when the new APK is signed with the same key as the installed one. By default, Play App Signing gives a new app a key Google generates, so a GitHub install and a Play install couldn't update each other. Moving between them would mean uninstalling, which loses every setting. A Reddit user asked about exactly this before joining the closed test.

So the GitHub release key is uploaded to Play App Signing, and Play signs with it. A GitHub install takes the Play build as an update, and a Play install takes the GitHub APK, as long as the version code is higher.

## Considered Options

- **Google's generated key**: Google keeps the key and can rotate it if it leaks, but the two installs stay apart, and every tester coming from GitHub would have to uninstall.

## Consequences

- Play lets an app pick its own key only before its first open-testing or production release. After that, this can't be changed.
- The release keystore (the `KEYSTORE_*` secrets that `build.yml` uses) is the only copy of the key. Losing it ends updates on both channels, so it's backed up outside GitHub.
- The Play build leaves out permissions that the GitHub build has, such as the updater's. An update across the two simply gains or loses them.
