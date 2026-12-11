# Publishing Chronotif on F-Droid, IzzyOnDroid, Accrescent and Google Play

Researched 2026-11-30 from each store's own docs and policy pages, linked beside each claim. The repo facts were checked against `main` at `77e46dd`. Most pages were read through a summarising fetch tool, so check a quote on the page before repeating it as exact wording.

## Verdicts

| Store | Verdict | Why |
|---|---|---|
| **Google Play** | **Eligible with changes.** The one to start now. | Needs a Play build without the self-updater, `REQUEST_INSTALL_PACKAGES`, `MANAGE_EXTERNAL_STORAGE` or Ko-fi, plus declarations for `QUERY_ALL_PACKAGES` and the accessibility service, and the 12-tester, 14-day closed test. |
| **F-Droid** | **Eligible with changes, from about late January 2027.** | The 3-month development rule (first commit 2026-10-21). The versionCode is calculated, which F-Droid can't read. Usage data and the updater are on by default; the updater must become opt-in, and usage data gets the Tracking label unless it does too. |
| **IzzyOnDroid** | **Likely not eligible.** | The policy rejects apps whose code is "fully or in part created by generative AI tools", and 130 of 214 commits are co-authored by Claude. Analytics trackers are also "rejected in general". |
| **Accrescent** | **Not eligible now.** | Closed to new developers, and it bans self-updaters outright. |

## What in Chronotif matters

Checked in the repo:

- **Usage data is on unless turned off** (ADR 0016). It goes to PostHog EU with Chronotif's own code, so there's no SDK.
- **Auto-update is on unless turned off** (ADR 0025, 0027). It downloads APKs from GitHub Pages and declares `REQUEST_INSTALL_PACKAGES` in `app/src/main/AndroidManifest.xml`.
- **Ko-fi Support section.** ADR 0021 already says the Play build drops it, but **no Play build or flavor exists yet**. `app/build.gradle.kts` has only debug and release, with a `NIGHTLY` flag.
- **versionCode** is `baseCode * 10000 + (nightlyBuild ?: 9999)` (`app/build.gradle.kts:28`).
- **Release signing falls back to the debug key** when no release keystore is configured (`app/build.gradle.kts:56`).
- **SDK levels:** minSdk 30, targetSdk 36, compileSdk 36. **Dependencies:** test libraries only. `dependenciesInfo` is already excluded from the APK.
- **Permissions and services:**
  - `SYSTEM_ALERT_WINDOW` and `QUERY_ALL_PACKAGES`
  - `READ_CONTACTS` and `READ_CALENDAR`
  - `MANAGE_EXTERNAL_STORAGE`, `READ_MEDIA_*` and `CALL_PHONE`
  - `POST_NOTIFICATIONS` and `SET_ALARM`
  - a `NotificationListenerService`
  - an optional `AccessibilityService` for the status-bar swipe (ADR 0001)
  - job services, with **no foreground services** and **no `USE_FULL_SCREEN_INTENT`**
- **Network services:** the feedback form posts to a Cloudflare Worker that emails the owner. Currency rates and the Search dictionary (ADR 0026) are downloaded.

---

## Google Play

### Account
- **Fee and eligibility:** US$25 one-time, age 18+, no prepaid cards. ([answer/6112435](https://support.google.com/googleplay/android-developer/answer/6112435?hl=en))
- **Account type:** a personal account fits. An organization account needs a D-U-N-S number, which can take 30+ days. ([answer/13634885](https://support.google.com/googleplay/android-developer/answer/13634885?hl=en))
- **Personal-account checks:** legal name and address, a phone and email verified with a one-time password, and trader status in the EU and UK. Device verification uses the Play Console app on a non-rooted Android 10+ phone. ([answer/13628312](https://support.google.com/googleplay/android-developer/answer/13628312?hl=en), [answer/14316361](https://support.google.com/googleplay/android-developer/answer/14316361?hl=en))
- **Closed test before production:** new personal accounts need **12 testers opted in continuously for 14 days**. You then apply for production access, which is usually reviewed in 7 days or less. ([answer/14151465](https://support.google.com/googleplay/android-developer/answer/14151465))

### Build and signing
- **Target API:** new apps and updates must target API 36 from 2026-08-31. Chronotif already does. ([answer/11926878](https://support.google.com/googleplay/android-developer/answer/11926878))
- **Format:** apps upload as an AAB. ([app bundle guide](https://developer.android.com/guide/app-bundle))
- **Play App Signing:** new apps get a Google-generated key by default. You can upload your own key instead, **but only before the first open-testing or production release**. Do that if the Play install and the GitHub APK should share a signature. ([answer/9842756](https://support.google.com/googleplay/android-developer/answer/9842756))

### Policy as it applies to Chronotif

| Item | Play's rule | What to do |
|---|---|---|
| Self-updater | Apps may not update themselves except through Play ([answer/9888379](https://support.google.com/googleplay/android-developer/answer/9888379)). | Remove it from the Play build. |
| `REQUEST_INSTALL_PACKAGES` | "may not be used to perform self updates" ([answer/16558241](https://support.google.com/googleplay/android-developer/answer/16558241?hl=en)). | Remove it from the Play build. |
| `QUERY_ALL_PACKAGES` | Allowed for "device search, antivirus apps, file managers, and browsers". Needs a declaration form and a reason why narrower visibility won't work ([answer/10158779](https://support.google.com/googleplay/android-developer/answer/10158779)). | Declare it as device search (app search). **Rejection risk:** a reviewer may not see app search as the core purpose. The fallback is `<queries>` for launcher intents, which covers apps with a launcher icon. |
| `MANAGE_EXTERNAL_STORAGE` | Allowed only when the Storage Access Framework or MediaStore can't do the job. Needs a declaration. | Remove it, as the manifest comment already plans, and keep `READ_MEDIA_*`. |
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` | Allowed only when the photo picker isn't enough. Needs a declaration. | Declare them for Search's file results, or drop images and videos from Search in the Play build. |
| AccessibilityService | Needs a declaration and a demo video. `isAccessibilityTool` is only for apps serving people with disabilities. Other uses need prominent disclosure and consent. | Declare the status-bar swipe with a video, or leave it out of the Play build. See ADR 0001 and the "no accessibility" lesson: some banking apps refuse to run while one is on. |
| `SYSTEM_ALERT_WINDOW`, NotificationListener | No Play declaration was found. The general user-data disclosure rules apply ([answer/10144311](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en)). | Keep the existing in-app explanations before each grant. |
| Lock screen | Apps may not monetise the locked display unless they are lock-screen apps ([answer/9857753](https://support.google.com/googleplay/android-developer/answer/9857753?hl=en)). | Fine, since there are no ads. |
| Ko-fi | Payment links outside Play billing aren't allowed. Only tax-exempt donations are exempt ([answer/9858738](https://support.google.com/googleplay/android-developer/answer/9858738)). | Remove it from the Play build, as ADR 0021 says. |

### Listing paperwork
- **Privacy policy:** a public web page (not a PDF), linked from Play Console and from inside the app. ([answer/9859455](https://support.google.com/googleplay/android-developer/answer/9859455?hl=en))
- **Data safety form** ([answer/10787469](https://support.google.com/googleplay/android-developer/answer/10787469)):
  - **Usage data:** declare App interactions, Diagnostics and Crash logs as collected. PostHog counts as a service provider, so it isn't "sharing".
  - **Opt-out claim:** "users can choose" is allowed only if everyone can opt out. The Settings switch satisfies that.
  - **Feedback:** declare it as user-generated content, plus any contact details the user types.
- **Other declarations:** content rating, target audience, ads (none), app access, financial features and health (both answered "none"). ([answer/13849271](https://support.google.com/googleplay/android-developer/answer/13849271?hl=en))
- **Store text:** name up to 30 characters, short description up to 80, full description up to 4000. ([answer/9859152](https://support.google.com/googleplay/android-developer/answer/9859152?hl=en))
- **Graphics:** a 512×512 icon, a 1024×500 feature graphic, and 2–8 phone screenshots. Four at 1080 px or more makes the app eligible for promotion. ([answer/9866151](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en))

### Android developer verification (apps installed outside Play)
- **Timeline:** enforcement started 2026-09-30 in Brazil, Indonesia, Singapore and Thailand, only for installs from 7 named stores. Sideloads and other stores aren't checked before the global rollout in 2027, which has no date yet. ([developer-verification](https://developer.android.com/developer-verification), [FAQ](https://developer.android.com/developer-verification/guides/faq))
- **Registering through Play:** a Play Console account can also register the GitHub signing key for `app.chronotif`. Do that before 2027 so the GitHub APK keeps installing. ([FAQ](https://developer.android.com/developer-verification/guides/faq))
- **Re-signing stores:** if a store re-signs the app, as F-Droid does without reproducible builds, its key can be registered too. ([open-source registration](https://developer.android.com/developer-verification/guides/open-source-app-registration))
- **F-Droid's position:** it advises developers never to sign up. ([F-Droid, 2026-02-24](https://f-droid.org/en/2026/02/24/open-letter-opposing-developer-verification.html))

---

## F-Droid

### Inclusion ([Inclusion Policy](https://f-droid.org/en/docs/Inclusion_Policy/))
- **Licence and toolchain:** FLOSS licence and a FLOSS toolchain. GPL-3.0 with no dependencies passes.
- **Age:** "should have been actively developed for at least 3 months". Exceptions exist for apps with proven users, authors of existing F-Droid apps, and event apps.
- **Downloaded code:** apps may not download executables "without explicit user consent". Consent must be opt-in, no harder to decline than to accept, and say that the user is bypassing F-Droid's checks. **Chronotif's updater is on unless turned off, so the F-Droid build needs it opt-in or removed.**
- **Analytics:** must be opt-in, by asking on first run before sending anything or with a preference that defaults to off. Otherwise the app gets the Tracking anti-feature. ([FAQ - App Developers](https://f-droid.org/en/docs/FAQ_-_App_Developers/))
- **AI:** no AI policy yet. In October F-Droid said there's a difference between using AI as a tool and shipping code nobody understood or tested. ([2026-10-02 post](https://f-droid.org/en/2026/10/02/fdroid-first-indiafoss-2026.html))

### Submitting
- **Merge request:** fork [fdroiddata](https://gitlab.com/fdroid/fdroiddata), add `metadata/app.chronotif.yml`, get CI green, and title it "New app: Chronotif". ([CONTRIBUTING](https://gitlab.com/fdroid/fdroiddata/-/raw/master/CONTRIBUTING.md), [Quick Start](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/))
- **Request for packaging:** an issue at gitlab.com/fdroid/rfp is the alternative, but it may never be picked up.
- **Timing:** no review time is stated. After merge it takes about 24–48 hours to appear, and each update a few days.
- **Cost:** no fee; you need a GitLab account.

### Build
- **Version code:** the update checker doesn't run build code, so versionCode and versionName must be literals in the build file. ([FAQ](https://f-droid.org/en/docs/FAQ_-_App_Developers/), [wiki](https://gitlab.com/fdroid/wiki/-/wikis/FAQ)) **Chronotif's computed versionCode needs changing**, for example to a literal on `main` that nightlies override from CI.
- **Gradle wrapper:** F-Droid removes it and uses `gradlew-fdroid`, which checks the Gradle download against its transparency log. Check that Gradle 9.8.2 is in it. ([gradlew-fdroid](https://gitlab.com/fdroid/gradlew-fdroid))
- **Repositories and libraries:** only allowed Maven repos (google, mavenCentral and the plugin portal are fine). No dependency-info signing block, which is already excluded. ([scanner.py](https://gitlab.com/fdroid/fdroidserver))
- **Version detection:** use `UpdateCheckMode: Tags` with a regex that skips nightly tags. ([Build Metadata Reference](https://f-droid.org/en/docs/Build_Metadata_Reference/))

### Signing and reproducible builds ([Reproducible Builds](https://f-droid.org/en/docs/Reproducible_Builds/))
- **Without them:** F-Droid signs with its own key. Users can't move between the F-Droid and GitHub versions without uninstalling and losing their data, and the in-app updater's APK won't install over the F-Droid version.
- **With them:** F-Droid rebuilds the app, checks that its build matches yours byte for byte, and ships your signature. **You choose this when you first submit; it can't be switched on later.**
- **Common causes of mismatches:**
  - timestamps
  - baseline profiles
  - `apksigner` from build-tools 35+ (use 34)
  - VCS info from a dirty tree
  - PNG crunching
  - some R8 optimisations

### Metadata ([descriptions and graphics](https://f-droid.org/en/docs/All_About_Descriptions_Graphics_and_Screenshots/))
- Fastlane files go in `fastlane/metadata/android/en-US/`: `title.txt` (50 characters), `short_description.txt` (80), `full_description.txt` (4000), `changelogs/<versionCode>.txt` (500), and `images/icon.png`, `featureGraphic.png` and `phoneScreenshots/`.

### Anti-features Chronotif would show ([Anti-Features](https://f-droid.org/en/docs/Anti-Features/))
- **Tracking:** yes while usage data is on by default. It goes away if usage data is opt-in and off by default, with a privacy policy. An update check that runs without consent also counts as Tracking under F-Droid's own example.
- **NonFreeNet:** possible. It covers apps that "promote or depend entirely on a proprietary network service". Chronotif doesn't depend entirely on PostHog, Cloudflare or the rate source, so it probably doesn't apply. The docs don't decide this.
- **Ko-fi:** use the `Donate:` field with an https Ko-fi link, also listed in `.github/FUNDING.yml` so F-Droid can verify it. ([Build Metadata Reference](https://f-droid.org/en/docs/Build_Metadata_Reference/))

---

## IzzyOnDroid

- **AI:** the policy says: "We are strongly opposed to apps which are fully or in part created by generative AI tools… Vibe-coded apps will be rejected… the code itself should be free of it… Any lack of transparency discovered by us, can lead to the project being degraded to rejected state." The request form has a required AI-use field, and requests are labelled `needs/llm-check`. ([AppInclusionPolicy](https://izzyondroid.org/docs/general/AppInclusionPolicy/), [request template](https://codeberg.org/IzzyOnDroid/repodata/raw/branch/main/.forgejo/issue_template/app-inclusion-request.yaml))
- **Analytics:** "trackers (e.g. ads, analytics) are not" tolerated. Apps handling sensitive data, which a notification reader does, are held to "no ATS elements at all". Opt-in crash reporting is allowed. ([AppInclusionPolicy](https://izzyondroid.org/docs/general/AppInclusionPolicy/), [ApkScans](https://izzyondroid.org/about/security/ApkScans/))
- **Self-updater:** tolerated only if opt-in and the source and implications are explained first. `REQUEST_INSTALL_PACKAGES` triggers quarantine for review. ([ApkScans](https://izzyondroid.org/about/security/ApkScans/))
- **Mechanics:**
  - **APKs:** taken from tagged GitHub releases (pre-releases skipped by default), up to 30 MB. Chronotif's APK is about 860 KB.
  - **Signing:** your signature, never a debug key. ([FAQ](https://izzyondroid.org/faq/), [SigningKeys](https://izzyondroid.org/about/security/SigningKeys/))
  - **Metadata:** Fastlane metadata is required, with `title.txt` limited to 30 characters. ([Fastlane](https://izzyondroid.org/docs/general/Fastlane/))
  - **Reproducible builds:** checked separately; their hints ask that a build with no key comes out unsigned rather than debug-signed. ([RBDevHints](https://izzyondroid.org/docs/reproducibleBuilds/RBDevHints/))
- **Submitting:** an issue on Codeberg; no fee and no stated review time.

## Accrescent

- **Access:** invite-only, and "New allowlist requests are not being accepted right now." Opening up is planned with no date. ([new-app guide](https://accrescent.app/docs/guide/getting-started/new-app.html), [blog 2026-09-29](https://accrescent.app/blog/posts/a-tale-of-too-many-protocols/))
- **Self-updaters:** banned, as is using `REQUEST_INSTALL_PACKAGES` to update or linking users to update elsewhere. ADB/Shizuku and root are banned. Accessibility services are allowed only to help users with disabilities. ([requirements](https://accrescent.app/docs/guide/appendix/requirements/))
- **Build:** a split APK set built from an AAB with bundletool and signed with your own v2+ key. The key is pinned and checked on every install. ([building](https://accrescent.app/docs/guide/getting-started/building/), [features](https://accrescent.app/features/))
- **Domain verification is being phased in:** a DNS TXT record on the domain matching the app ID, which for `app.chronotif` is **chronotif.app**, not chronotif.com. ([new-app guide](https://accrescent.app/docs/guide/getting-started/new-app.html))
- **Cost:** no fee.

---

## Changes needed in the repo

| Change | Play | F-Droid | Izzy | Accrescent |
|---|---|---|---|---|
| Store build flavor without updater + `REQUEST_INSTALL_PACKAGES` | ✔ | (or opt-in) | (or opt-in) | ✔ |
| Drop Ko-fi in that flavor (ADR 0021) | ✔ | | | |
| Drop `MANAGE_EXTERNAL_STORAGE` in that flavor | ✔ | | | likely |
| Declare or drop the accessibility service | ✔ | | | ✔ |
| `QUERY_ALL_PACKAGES` declaration (or `<queries>` fallback) | ✔ | | | reviewed |
| Upload own signing key before first open release | ✔ | | | |
| AAB build | ✔ | | | ✔ (split APKs) |
| Literal versionCode | | ✔ | | |
| Updater opt-in (off by default) | | ✔ | ✔ | |
| Usage data opt-in, or accept Tracking label | | label | ✔ (rejected otherwise) | |
| Release build unsigned when no keystore, not debug-signed | | RB | ✔ | |
| Reproducible release build | | strongly advised | shield | |
| Fastlane metadata + screenshots | | ✔ | ✔ | |
| Public privacy policy page | ✔ | for opt-in | | |

## Suggested order

1. **Play internal and closed testing now.** Add the Play flavor, write the privacy policy, upload your own signing key, and start the 14-day clock with 12 testers. That clock is the longest wait, so start it first.
2. **Prepare F-Droid alongside it:** a literal versionCode, Fastlane metadata, a reproducible release build and the opt-in decisions. **Submit around late January 2027**, once the app has three months of history, with reproducible builds requested.
3. **Register the GitHub key** for developer verification through the Play account before the 2027 rollout.
4. **IzzyOnDroid:** only if you decide to apply and disclose AI use honestly.
5. **Accrescent:** check again when it opens sign-ups. It needs the store flavor and chronotif.app.

## Open decisions for the owner

1. **IzzyOnDroid.** Apply with an honest AI disclosure and likely be rejected, or skip it.
2. **Usage data default.** Keep it on, so F-Droid shows Tracking and IzzyOnDroid rejects it. Switch every build to opt-in, which reverses ADR 0016 and needs a new ADR. Or make it opt-in only in the F-Droid build.
3. **The updater on F-Droid.** Remove it from the F-Droid build and let F-Droid deliver updates, or keep it opt-in, which needs reproducible builds so the APKs share a signature.
4. **App search on Play.** Fight for `QUERY_ALL_PACKAGES`, or ship `<queries>` and accept that Play's app search may miss apps without a launcher icon.
5. **The status-bar swipe on Play.** Declare it with a video, or leave the accessibility service out of the Play build.
6. **Who holds the Play signing key.** Your own key, so Play and GitHub installs update each other, or Google's key, which is simpler but keeps the two apart.

## Not confirmed
- How long F-Droid takes to review a merge request, and how long IzzyOnDroid takes to review a request.
- Whether Gradle 9.8.2 is in F-Droid's transparency log.
- Whether Play accepts app search in a notification panel as "device search".
- Whether Play's tips FAQ covers tipping the app's own developer.
- Whether the Cloudflare Worker, rate or dictionary downloads trigger NonFreeNet.
- What happened with developer verification after 2026-09-30.
- Android developer verification's limited-distribution device cap: one page says 50, the others say 20.
- Whether the release build is reproducible today. Untested.
