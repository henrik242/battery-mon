# Release Deployment

Fastlane is pinned in the root `Gemfile`/`Gemfile.lock` and run through Bundler, both locally and in
CI (`ruby/setup-ruby` with `bundler-cache: true`).

```sh
fastlane/bundle.sh
bundle exec fastlane android deploy
```

Bump the pinned version with `fastlane/bundle.sh update` and commit `Gemfile.lock`.

## How to Release

Trigger **Release Android** from the GitHub Actions tab with "Run workflow" on `main`. It builds a
signed AAB and APK, uploads the AAB to the chosen Play Store track, and makes a GitHub release with
the version tag. The release has the AAB and the APK. The APK installs without Play.

Upload the first build of a new app by hand in the Play Console. The API accepts only updates to an
app that already has a build.

Leave the What's New inputs blank to use `fastlane/whats_new/en.txt` and `no.txt`.

## Version Scheme

- Tag format: `v{commit_count}` (e.g., `v12`)
- `versionCode` = commit count, `versionName` = `"{count}.{sha} {date}"`

## Secrets

Release secrets, in the `production` environment:

| Secret | Content |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | Upload keystore, `base64 -i upload.jks` |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Key alias |
| `SIGNING_KEY_PASSWORD` | Key password |
| `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` | Play service account key, `base64 -i key.json` |

Repository secrets for CI debug builds, so that each APK installs over the last one:
`DEBUG_KEYSTORE_BASE64`, `DEBUG_STORE_PASSWORD`, `DEBUG_KEY_ALIAS`, `DEBUG_KEY_PASSWORD`.

Local release builds read the `SIGNING_*` values from the environment or `local.properties`.

## Play Console

- Privacy policy URL: the `PRIVACY.md` file of this repository.
- Data safety: the app collects no data and shares no data. It has no internet permission. It talks
  only to the battery over Bluetooth LE, and the chosen battery and its last reading stay on the
  device.
- App access: "All or some functionality is restricted". Add one instruction named `Demo mode`,
  with no username or password, and this text:

  > The app has no accounts and no sign-in. It reads a Meritsun LiFePO4 battery over Bluetooth LE.
  > To test without such a battery, tap "Try without a battery". It is on the first screen, also
  > when Bluetooth access is refused or Bluetooth is off. The demo shows a made-up battery that
  > charges and discharges, and it needs no Bluetooth. The home screen widget also works in the
  > demo. Tap "Change" to leave the demo.
- Content rating: utility, with no user content.
- Ads: none.
- Target audience: adults (18+), not directed at children.
