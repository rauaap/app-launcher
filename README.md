# App Launcher

A home screen search widget that launches installed applications and files you
have pinned. Type to filter by name; open it with an empty query to get your
most recent and most frequently used entries.

Android 12+ (`minSdk 31`), zero runtime dependencies, package
`com.rauaap.applauncher`.

## Using it

Tapping the widget opens a translucent overlay drawn over the wallpaper: a real
text field pinned to the **bottom** of the screen, with results listed
**upward** from it, so the best match sits closest to the input and to your
thumb. Enter — the IME's "Go" — launches the top result. Back, or a touch
outside the panel, dismisses it. The launcher icon opens the same overlay.

The bar on the home screen is a `TextView` styled to look like an input field,
not a real one: `RemoteViews` cannot inflate an `EditText`, so a widget can
never contain a text input. This is the same trick the Google search widget has
always used, and the extra activity launch is hidden by the keyboard animation.
`DESIGN.md` §1 has the details.

## Ranking

Matches fall into strict tiers, best first:

| Tier | Rule | Example |
|---|---|---|
| 1 | Exact label match | `phone` → Phone |
| 2 | Label starts with query | `gm` → Gmail |
| 3 | Any word in the label starts with query | `maps` → Google Maps |
| 4 | Query matches word initials | `gm` → Google Maps |
| 5 | Substring anywhere (query ≥ 2 chars) | `mai` → Gmail |
| 6 | Subsequence / fuzzy (query ≥ 3 chars) | `gml` → Gmail |
| 7 | Any of the above against the package id | `mozilla` → Firefox |

Accents are stripped and case folded before matching, so `Änkkä` matches `an`.
Labels are split on punctuation and camelCase, so `WhatsApp` matches both `app`
and `wh`.

Files are matched and ranked in the same list as apps, on the same tiers — a
file is just an entry with a name, an icon and something to open.

Within a tier — and only within a tier — ties break on **frecency**: a usage
score that decays exponentially with a 7-day half-life, so frequent and recent
launches both count without needing two weights balanced against each other.
The result is that the same keystrokes always produce the same top result;
a daily driver can never displace a strictly better prefix match.

An empty query puts every entry in one tier, which makes the list exactly "most
recent and most frequently launched", padded alphabetically until you have
launched eight things. Only launches made *through* this launcher count.

Scores are kept per app **per profile**, and decay is applied lazily at read, so
an app you never open again is never touched.

## Files

The `+` at the end of the search bar pins a file: pick it with the system file
picker, choose which app should open it, and from then on it is a search result
like any app. Typing `q3` or `report` or `pdf` all reach `Q3 report.pdf`,
because filenames are split into words exactly like app labels are.

Pinning drops you back in the launcher with the file's name already typed, so
you can see what you just made — a brand new file has no usage score, and an
empty query would rank it below your regular apps.

Long-press a file in the results to rename it, change the app that opens it,
give it a picture — cropped to a circle, so it sits at the same weight as the
round app icons beside it — or remove it.

The app chosen for a file applies to that file alone; the system-wide default
for the type is never touched. Opening a file needs an app that is visible to
this one, which the manifest declares narrowly for `ACTION_VIEW` rather than by
taking `QUERY_ALL_PACKAGES`.

Pinning goes through the system picker because read access to a file is granted
to *this* app, permanently, at the moment you pick it. That is also why files
pinned in some other app — including widgets made by a separate file-launching
app — cannot be imported: the grant is not transferable.

Removing a file hands the grant back. It never touches the file itself.

## Work profiles

Apps from every profile of the current user are listed, and work apps carry the
system's badge on their icon. Enumeration and launching both go through
`LauncherApps`, which is the only API that crosses a profile boundary.

## Widget appearance

Placing the widget opens a configuration screen with a live preview:

- **Background color** and **text color**, each via an HSV picker — a
  saturation/value square with hue and alpha bars — plus a hex field that
  accepts `RRGGBB` or `AARRGGBB`.
- **Widget text** — whatever the bar should say instead of "Search apps".

Settings are per widget instance, so two widgets can look completely different.
The widget is declared `reconfigurable`, so the configuration screen can be
reopened later from the launcher's widget editing UI.

## Building

No JDK, Android SDK, or Gradle is needed on the host — everything runs inside a
podman container defined by the `Containerfile`. The only host dependency is
`podman`, plus `adb` if you want to install on a device.

Build the toolchain image once:

```sh
make image
```

Build a debug APK (rebuilds the image if needed):

```sh
make debug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`

Other targets:

```sh
make release            # assembleRelease
make clean              # gradle clean
make gradle ARGS="tasks"   # run any gradle task in the container
make shell              # interactive shell inside the build container
```

The Gradle cache is persisted in a named volume (`android-gradle-cache`) so
incremental builds and the debug keystore survive between runs.

### Install on a device

The build stays containerized; only `adb` runs on the host:

```sh
sudo dnf install android-tools     # Fedora
make install                       # adb install -r the debug APK
```

## Development

```
Containerfile          Fedora + JDK 21 + Android SDK + Gradle toolchain
Makefile               build / shell / install targets (podman wrapper)
build.gradle           root project — pins the Android Gradle Plugin version
settings.gradle        project name + module list
DESIGN.md              why the app is built the way it is

app/src/main/java/com/rauaap/applauncher/
  SearchActivity       the overlay — input, ranking, launching
  SearchWidgetProvider the home screen bar
  WidgetConfigActivity per-widget appearance, shown when the widget is placed
  WidgetSettings       that appearance, persisted per appWidgetId
  ColorPickerDialog    picker + swatch + hex field
  ColorPickerView      HSV square with hue and alpha bars
  HexEditText          hex-digits-only field; the '#' lives in the layout
  AppRepository        enumerates launchable apps across profiles
  AppEntry             one app in one profile, with match metadata precomputed
  Matcher              the tier logic
  TextNormalizer       accent stripping, case folding, word splitting
  UsageStore           frecency persistence and decay math
  ResultAdapter        the results list, drawn bottom-up
  IconLoader           lazy badged icons, LruCache + small thread pool

app/src/main/res/
  layout/              overlay, result row, widget bar, config screen, picker
  drawable/            bar and swatch backgrounds, search glyph, launcher icon
  xml/                 appwidget-provider declaration
```

The launcher icon is a query-field mark, accent `#D97757` on `#1A1820`, in
`res/drawable/ic_launcher_foreground.xml` and `ic_launcher_background.xml`.

### Notes

- **Container-only by design.** There is no Gradle wrapper (`gradlew`); the
  pinned Gradle version lives solely in the `Containerfile`. Build through
  `make`, not on the host.
- SDK level, build-tools, and Gradle versions are all `ARG`s at the top of the
  `Containerfile` — change them in one place.
- **No dependencies, including test ones.** `junit` would be build-time only,
  but it would still make the first build reach Maven from inside the
  container; the build stays fully offline. `Matcher`, `TextNormalizer` and the
  decay math are pure Java and can be exercised from a scratch `main()` if a
  change ever warrants it.
