# App Launcher — design

A home screen search widget that launches installed applications. Type to filter
by name; focus with an empty query to get your most recent and most frequently
used apps.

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
  SearchActivity         translucent overlay: EditText + results, launches apps
  AppRepository          enumerates launchable apps, precomputes match metadata
  AppEntry               component, label, normalized label, words, initials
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

## 4. Build

No changes to the container toolchain. `app/build.gradle` needs only
`namespace` / `applicationId` set to `com.rauaap.applauncher`; `settings.gradle`
`rootProject.name` and `strings.xml` `app_name` follow the template's rename
table. Source moves from `app/src/main/java/com/example/app/` to
`.../com/rauaap/applauncher/`.

No test framework either: `junit` would be a build-time-only dependency, but it
would still make the first build reach Maven from inside the container. The build
stays fully offline. `Matcher` and the decay math are pure Java, so they can be
exercised with a plain `main()` scratch class if a change ever warrants it.

## 5. Implementation order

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

## 6. Deferred

Not in scope for the first version, listed so the data model does not preclude
them: hiding apps from results, per-app aliases (`ff` → Firefox), long-press for
app info / uninstall, launching individual activities within an app, work profile
apps, a settings screen exposing the half-life, contact or web-search fallback
when nothing matches.
