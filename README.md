# Svitlo 4.1 — Android widget for the Cherkasy outage schedule

Shows whether there is power right now for the selected sub-queue (default 4.1), until what time, and a 24-hour strip.
The app UI is in Ukrainian.

## How it works

- **Sources** (editable in the app):
  - public Telegram channels via the web preview `https://t.me/s/<channel>`, including channel search (`?q=`)
    so that schedule posts that scrolled out of the last ~20 posts are still found.
    Defaults: `pat_cherkasyoblenergo` (official), `news_chrkssy`.
    Private channels (`t.me/c/...`, invite links `t.me/+...`) cannot be read without a Telegram login;
  - web pages, one per line:
    - a per-date URL template, placeholders `{yyyy} {mm} {dd} {d} {month} {monthH}`
      (default: the cherkasyoblenergo.com daily GPV page, uapress.info);
    - `list <url> <href-regex>`: a listing page whose matching links are followed
      (default: the cherkasyoblenergo.com media feed, catches "updated GPV" posts).
- **Parsing**: `core/` is plain Kotlin. Understands "4.1 – 02:00-04:00, ...", "з 08:00 до 11:00",
  "02:00-04:00 — 1.1, 4.1" and emergency-outage announcements / their cancellation.
  For each date the newest post wins; web pages without a meta timestamp use the first "dd.mm.yyyy hh:mm"
  shown on the page. Schedules published only as **images** are not recognised.
- **Refresh**: WorkManager every hour (network required) plus the "Перевірити зараз" button.
- **Notifications**: 30 minutes before each outage (AlarmManager; to the minute if exact alarms are allowed).
- **Widgets**: 2×2 and 4×2; the "time left" text updates every minute while the screen is on.

## Build

GitHub Actions (`.github/workflows/android.yml`) runs on every push to `main`:

1. `live-check` — fetches the real sources from the runner and reports what is parsed (annotations);
2. `android-test` — runs the parser on an Android emulator (Android uses the ICU regex engine, not the JVM one);
3. `build` — unit tests, release APK, GitHub Release.

Latest APK: https://github.com/BohdBond/svitlo-cherkasy/releases/latest/download/svitlo.apk

`versionCode` is `100 + run number` (builds 1–9 were published from a previous repository).

Locally (Android SDK, JDK 17):

```sh
./gradlew :core:test :app:assembleRelease
```

Core only, without the Android SDK: `SKIP_ANDROID=1 ./gradlew :core:test`.
Live check of the sources: `SKIP_ANDROID=1 ./gradlew :core:liveCheck`.

`keystore/svitlo.jks` is a signing key committed to the repository so that every CI build installs over the previous one.
Anyone with access to this public repository can sign an APK with it.
