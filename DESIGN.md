# App Launcher — design

A home screen search widget that launches installed applications and files the
user has pinned. Type to filter by name; focus with an empty query to get the
most recent and most frequently used entries.

Decisions locked: search-bar-only widget, 7-day frecency half-life, zero runtime
dependencies, package id `com.rauaap.applauncher`.

## 1. The constraint that shapes the architecture

**A home screen widget cannot contain a real text input.** Widgets are rendered
through `RemoteViews`, which inflates only an allowlisted set of view classes:

| Supported | Not supported |
|---|---|
| `FrameLayout`, `LinearLayout`, `RelativeLayout`, `GridLayout` | `ConstraintLayout`, `ScrollView` |
| `TextView`, `Button`, `ImageView`, `ImageButton` | **`EditText`**, `CheckBox`, `Switch`, `RadioButton` |
| `ProgressBar`, `Chronometer`, `AnalogClock` | `RecyclerView`, `DatePicker` |
| `ListView`, `GridView`, `AdapterViewFlipper`, `ViewFlipper` | custom views |

So the widget is a **fake search bar**: a `TextView` styled to look like an input
field, inside a rounded-background `LinearLayout`. Tapping it fires a
`PendingIntent` that opens `SearchActivity` — a transparent, borderless activity
drawn over the dimmed wallpaper with a real auto-focused `EditText`, the IME
already raised, and the results list.

Visually this is seamless, and it is exactly how the Google search widget has
always worked. The tradeoff is one extra activity launch (~100ms) between tap and
keyboard, which is not perceptible in practice because the IME animation covers
it.

## 2. Ranking: one half-life, not two weights

The question "how do we weigh recency against frequency" has a cleaner answer
than picking two coefficients: **exponential decay frecency**. Two numbers per
app — a score and a last-launch timestamp:

```
on launch at time t:   score = score · 2^(−(t − tLast)/H) + 1 ;  tLast = t
when ranking at now:   effective = score · 2^(−(now − tLast)/H)
```

Both properties fall out for free. N launches close together sum to ~N, so
frequency is captured. Everything decays continuously, so recency is captured.
`H` — the half-life, "how long until a launch counts half as much" — **is** the
recency-vs-frequency dial, replacing two weights that would otherwise have to be
normalized against each other.

**`H = 7 days`** (`UsageStore.HALF_LIFE_MS`). Steady-state effective score by
usage cadence, showing the spread this produces:

| Cadence | H = 3d | **H = 7d** | H = 21d |
|---|---|---|---|
| Daily | 4.9 | **10.6** | 30.9 |
| Weekly | 1.25 | **2.0** | 4.4 |
| Monthly | 1.001 | **1.05** | 1.4 |
| Used 20× last month, none since | ~0.02 | **~4.5** | ~15 |

Weekly-cadence apps stay clearly visible; one-off curiosity opens fade out within
about two weeks; the ordering across daily/weekly/monthly stays well separated.

Cost: 12 bytes per app. No launch history array, no periodic recompute job —
decay is applied lazily at read time, so an app that is never launched again
never needs to be touched.

### 2.1 Combining match quality with frecency

**Strict tiers; frecency is only the tie-break inside a tier.** Sort key is
`(tier asc, effective frecency desc, label asc)`.

| Tier | Rule | Example |
|---|---|---|
| 1 | Exact label match | `phone` → Phone |
| 2 | Label starts with query | `gm` → Gmail |
| 3 | Any word in label starts with query | `maps` → Google Maps |
| 4 | Query matches word initials | `gm` → Google Maps |
| 5 | Contiguous substring anywhere (query ≥ 2 chars) | `mai` → Gmail |
| 6 | Subsequence / fuzzy (query ≥ 3 chars) | `gml` → Gmail |
| 7 | Any of the above against the package id | `mozilla` → Firefox |

A single blended numeric score was rejected: it lets a daily driver outrank a
strictly better prefix match, which breaks muscle memory. With strict tiers the
same keystrokes always produce the same top result, and frecency only decides
between candidates that matched *equally well*. The length gates on tiers 5–6
exist because subsequence matching on one or two characters matches nearly
everything.

Normalization before matching: `Normalizer.normalize(s, NFD)` with combining
marks stripped, then `toLowerCase(Locale.ROOT)`. So `Änkkä` matches `an`.

Word splitting for tiers 3 and 4: split on whitespace and punctuation, plus
camelCase boundaries (lower→upper). `WhatsApp` → `["whats", "app"]`, initials
`wa`; the un-split normalized form `whatsapp` is retained too so `wh` still hits
tier 2.

### 2.2 Empty query

Top 8 by effective frecency. If fewer than 8 apps have a nonzero score (fresh
install), pad alphabetically. This is the "most recent and most frequently
launched" view — it needs no separate code path, because that is precisely what
the frecency score already ranks.

## 3. Components

```
com.rauaap.applauncher
  SearchWidgetProvider   AppWidgetProvider — renders the bar, wires the PendingIntent
  SearchActivity         translucent overlay: EditText + results, launches entries
  Entry                  abstract: label, match metadata, key, icon
    AppEntry             component + profile; launched via LauncherApps
    FileEntry            content URI + MIME + chosen app; launched via ACTION_VIEW
  AppRepository          enumerates launchable apps, precomputes match metadata
  FileStore              pinned files in SharedPreferences
  FileSetupActivity      opaque: runs the system pickers for a file or an icon
  AppPicker              "open with" chooser, shared by both of the above
  IconImage              picture -> centre-cropped, circle-masked PNG
  UsageStore             frecency persistence + decay math
  Matcher                pure static tier logic (testable off-device)
  ResultAdapter          BaseAdapter for the results ListView
  IconLoader             lazy icon loading, LruCache + small thread pool
  TextNormalizer         NFD strip + case fold + word splitting
```

### SearchWidgetProvider

`res/xml/search_widget_info.xml`: `resizeMode="horizontal"`,
`updatePeriodMillis="0"`, `widgetCategory="home_screen"`, `targetCellWidth=4`
`targetCellHeight=1` (API 31+, ignored below), `previewLayout` pointing at the
real layout.

Because the widget shows no dynamic content, it is rendered once at
`onUpdate` and never needs refreshing. The whole bar gets a single
`setOnClickPendingIntent`, built with `FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT`
(explicit mutability is mandatory on API 31+).

The receiver is declared `android:exported="false"` — the system delivers
`APPWIDGET_UPDATE` explicitly to the component, so no export is required.

### SearchActivity

Theme, in `values/styles.xml`:

```
parent = @android:style/Theme.Material.NoActionBar
windowIsTranslucent = true      windowBackground = transparent
windowShowWallpaper = true      windowAnimationStyle = @null
windowContentOverlay = @null
statusBarColor / navigationBarColor = transparent
```

**Background: wallpaper only, not the home screen.** `windowShowWallpaper`
reparents the system wallpaper surface to sit directly below this window, which
puts it above the launcher's own window in z-order — so the wallpaper shows
through and the launcher's icons and widgets are occluded by it. This is the
lockscreen's mechanism, it uses the real wallpaper surface rather than a
snapshot, and it therefore works with live wallpapers. `windowIsTranslucent` is
still required: `showWallpaper` only guarantees the surface is present behind the
window, and translucent regions are what make it visible.

Dimming is a full-bleed `View` with `#99000000` as the first child of the root
`FrameLayout`, not `backgroundDimEnabled`. The scrim gives exact control over the
dim level and avoids depending on how window dim interacts with the wallpaper
layer.

Manifest attributes: `launchMode="singleTop"`, `excludeFromRecents="true"`,
`taskAffinity=""`, `configChanges="orientation|screenSize|keyboardHidden"`,
`windowSoftInputMode="stateVisible"`.

Layout: input pinned to the **bottom**, results listed **upward** from it, so the
best match sits closest to the input and to your thumb. Enter / IME action "Go"
launches the top result. Back, or a touch outside the panel, finishes.

**IME insets gotcha:** `adjustResize` is silently ignored on translucent windows.
The panel is therefore positioned manually — `setDecorFitsSystemWindows(false)`
plus an `OnApplyWindowInsetsListener` reading `WindowInsets.Type.ime()` to pad the
root by the keyboard height. That API is 30+; the 26–29 fallback is a
`ViewTreeObserver.OnGlobalLayoutListener` diffing `getWindowVisibleDisplayFrame`
against the screen height. *Suggestion: bumping `minSdk` to 30 deletes the
fallback entirely and costs nothing on a personal device.*

Searching runs synchronously on the UI thread — matching ~200 entries of
precomputed normalized strings is well under a frame, so no debounce is needed.
If the device ever exceeds ~500 launchable apps, move it behind a `Handler`.

Launching:

```java
Intent i = new Intent(Intent.ACTION_MAIN)
    .addCategory(Intent.CATEGORY_LAUNCHER)
    .setComponent(entry.component)
    .setFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
```

then `usageStore.recordLaunch(...)`, `finish()`, `overridePendingTransition(0, 0)`.
Wrapped in a catch for `ActivityNotFoundException` / `SecurityException`, since an
app can be uninstalled or disabled between list build and tap.

`SearchActivity` also carries the `MAIN`/`LAUNCHER` intent filter, so it is the
app's launcher-icon entry point too — tapping the icon opens the same overlay.
`MainActivity` is deleted.

### AppRepository

`PackageManager.queryIntentActivities` on `ACTION_MAIN` + `CATEGORY_LAUNCHER`.
This requires a package-visibility declaration on Android 11+:

```xml
<queries>
  <intent>
    <action android:name="android.intent.action.MAIN"/>
    <category android:name="android.intent.category.LAUNCHER"/>
  </intent>
</queries>
```

`QUERY_ALL_PACKAGES` is deliberately not used — it is a restricted permission and
this narrower `<queries>` block is sufficient.

The list is rebuilt on each `SearchActivity.onCreate` (tens of milliseconds for a
typical device) rather than cached across processes with a package-change
receiver. The widget process may not be alive to receive such broadcasts anyway,
so a rebuild-on-open is both simpler and strictly more correct.

Per entry, `AppRepository` precomputes the normalized label, word array, and
initials once, so `Matcher` does no string allocation per keystroke.

`LauncherApps` was considered instead of `PackageManager`; it would add work
profile support but pulls in profile-handle plumbing for a case that does not
apply here.

### UsageStore

`SharedPreferences("usage")`, key = `ComponentName.flattenToShortString()`,
value = `score + "|" + tLastMillis`. Roughly 200 small entries — well within what
`SharedPreferences` handles comfortably, and it avoids a database for what is
fundamentally a map of floats.

```java
void   recordLaunch(ComponentName c);
double score(ComponentName c, long now);
List<ComponentName> top(int n, long now);
```

Pruning, on load: drop entries whose effective score is below 0.01, and entries
whose component no longer resolves to an installed app.

## 4. Pinned files

A file is a search result with a name, an icon and something to open — the same
shape as an app. So `AppEntry`'s match metadata moves up into an abstract
`Entry`, and `Matcher`, `UsageStore`, `ResultAdapter` and `IconLoader` all work
on `Entry` without knowing which kind they hold. Tier 7, previously "the package
id", generalizes to "the entry's alias text", which is null for a file: a
filename has nothing behind it to match on.

Frecency needs nothing new. `UsageStore` was already keyed on an opaque string,
so files key on `file:<id>` — no flattened component contains a slash-free form
like that, and app and file scores share one preferences file.

`TextNormalizer.words` already splits on punctuation, so `Q3 report.pdf` yields
`["q3", "report", "pdf"]`. Typing an extension listing every file of that type
is a free consequence, not a feature that had to be written.

### 4.1 The grant is the constraint

Read access to a `content://` URI is granted to **one app**, at the moment that
app picks the file, and `takePersistableUriPermission` is what makes it survive
a reboot. It cannot be handed to another app. Two things follow:

- Files must be pinned *through* this launcher. Anything already pinned
  elsewhere — including a separate file-launcher app's home screen widgets —
  cannot be adopted, only re-picked.
- `FileStore.remove` calls `releasePersistableUriPermission`, but only when no
  other pinned file still points at that URI. The system caps how many an app
  may hold.

`ACTION_VIEW` intents carry `FLAG_GRANT_READ_URI_PERMISSION`, which passes our
grant on to whichever app opens the file, for that launch only.

### 4.2 Why pinning leaves the overlay

The `+` in the search bar closes `SearchActivity` and starts an opaque
`FileSetupActivity`, which runs `ACTION_OPEN_DOCUMENT` and the "open with"
chooser and then exits to wherever the user came from.

This is not laziness about state. Returning from a fullscreen system picker
*into* a translucent activity makes the system wait on the window behind it to
redraw before the result is shown — visibly, for seconds. The overlay is
translucent by construction (§3), so the fix is to not make that return trip.
Changing a file's icon runs the same picker and so takes the same route; every
other per-file action is a dialog and stays in the overlay.

`FileSetupActivity` then **starts a fresh `SearchActivity`** on its way out,
down every exit path including a cancelled picker, so the user lands back where
they pressed `+` rather than on the home screen. A fresh launch is not the
resume this section is about: it costs what tapping the widget costs, because
nothing translucent is being restored on top of a stale window.

That return carries the file's name in `SearchActivity.EXTRA_QUERY`, which
prefills the query box. Without it the overlay would reopen empty, and a file
pinned seconds ago has a frecency score of zero — so it would rank below eight
apps and the user would have no sign that anything had happened. The prefilled
text is selected rather than left with a trailing cursor: it is a confirmation
of what just happened, not a query to extend.

### 4.3 Package visibility, without QUERY_ALL_PACKAGES

Listing the apps that can open a file, *and* launching the chosen one by
explicit component, both need the target package to be visible. The manifest
declares two `ACTION_VIEW` query filters — one on `mimeType="*/*"`, one on
`scheme="content"`, since a handler may declare either — rather than taking the
restricted `QUERY_ALL_PACKAGES` permission that a general-purpose "open with"
app would otherwise reach for.

### 4.4 Storage and icons

`SharedPreferences("files")`: an id set plus `uri_`, `label_`, `mime_`,
`component_`, `custom_icon_` per id. Ids come from this app's own counter, not
from appWidgetIds — a file here is a search result, and nothing external hands
us an identifier.

The chosen app is remembered per file and never touches the system-wide default
for the type. A remembered app that has since been uninstalled is forgotten on
the failed launch, and the chooser reappears.

Icon, in order: the user's picture if there is one, else the icon of the app
that opens the file, else a generic document. A chosen picture is centre-cropped
to a square, scaled to 144px and masked to a circle *at save time*, so the row
stays a plain `ImageView` with nothing to clip per frame. The circle is what
makes a photo sit at the same visual weight as the adaptive app icons beside it.

Renaming rejects a blank name: a result you cannot type is a result you cannot
reach.

## 5. Build

No changes to the container toolchain. `app/build.gradle` needs only
`namespace` / `applicationId` set to `com.rauaap.applauncher`; `settings.gradle`
`rootProject.name` and `strings.xml` `app_name` follow the template's rename
table. Source moves from `app/src/main/java/com/example/app/` to
`.../com/rauaap/applauncher/`.

No test framework either: `junit` would be a build-time-only dependency, but it
would still make the first build reach Maven from inside the container. The build
stays fully offline. `Matcher` and the decay math are pure Java, so they can be
exercised with a plain `main()` scratch class if a change ever warrants it.

## 6. Implementation order

1. Rename package, delete `MainActivity`, add `<queries>`. Verify `make debug`.
2. `TextNormalizer` + `Matcher` — the ranking core, no Android needed.
3. `AppRepository` + `AppEntry`.
4. `UsageStore` with decay.
5. `SearchActivity` with a plain opaque theme and a bare `ListView` — get search
   and launching working end to end first.
6. `SearchWidgetProvider` + widget layout; place it on the home screen.
7. Translucent theme, IME inset handling, bottom anchoring, animations.
8. `IconLoader`.

Steps 1–6 give a working launcher; 7–8 are polish.

## 7. Deferred

Not in scope for the first version, listed so the data model does not preclude
them: hiding apps from results, per-app aliases (`ff` → Firefox), long-press for
app info / uninstall, launching individual activities within an app, work profile
apps, a settings screen exposing the half-life, contact or web-search fallback
when nothing matches.

Considered and rejected for files, rather than merely deferred:

- **Adopting another app's pinned files.** The URI grant is per-app and not
  transferable (§4.1). A bridge — asking the other app to do the opening — would
  reach only files that already have a widget, and would need both apps changed.
- **App-declared shortcuts** ("New incognito tab"). `LauncherApps.getShortcuts`
  is gated on `ACCESS_SHORTCUTS`, which only the default home app holds. This is
  a widget, not a home app.
- **Hosting real app widgets in the overlay.** Possible without the home role,
  via `AppWidgetHost` and the `ACTION_APPWIDGET_BIND` consent dialog, but a
  widget is a view with internal `PendingIntent`s that cannot be extracted — so
  it can never be a result that Enter launches. That would be a widget panel,
  a different feature.

Still open for files: bulk-pinning a folder, and a per-file alias so a long
filename can be reached by a short word.
