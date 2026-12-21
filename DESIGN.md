---
version: alpha
name: "put.io on Android"
description: "Design contract for the Android phone, tablet and TV apps: Material 3 Expressive on the put.io token graph."
tier: 2
mode: "dark only"
canvas:
  phone: "412x915dp"
  tablet: "1280x800dp"
  tv: "960x540dp"
typography:
  headline-lg:
    fontFamily: GT America
    fontSize: 28px
    fontWeight: 500
    lineHeight: 36px
  title-lg:
    fontFamily: GT America
    fontSize: 22px
    fontWeight: 500
    lineHeight: 28px
  body-lg:
    fontFamily: GT America
    fontSize: 16px
    fontWeight: 400
    lineHeight: 22px
  body-md:
    fontFamily: GT America
    fontSize: 15px
    fontWeight: 400
    lineHeight: 20px
  body-sm:
    fontFamily: GT America
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
  meta:
    fontFamily: GT America
    fontSize: 13px
    fontWeight: 400
    lineHeight: 18px
  label-md:
    fontFamily: GT America
    fontSize: 13px
    fontWeight: 500
    lineHeight: 18px
  label-sm:
    fontFamily: GT America
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
  mono:
    fontFamily: Berkeley Mono
    fontSize: 13px
    fontWeight: 400
    lineHeight: 18px
    fontFeature: '"tnum"'
  tv-title:
    fontFamily: GT America
    fontSize: 22px
    fontWeight: 500
    lineHeight: 28px
  tv-detail-title:
    fontFamily: GT America
    fontSize: 18px
    fontWeight: 500
    lineHeight: 24px
  tv-body:
    fontFamily: GT America
    fontSize: 13px
    fontWeight: 400
    lineHeight: 18px
  tv-button:
    fontFamily: GT America
    fontSize: 14px
    fontWeight: 500
    lineHeight: 20px
  tv-label:
    fontFamily: GT America
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
  tv-meta:
    fontFamily: GT America
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
  tv-mono:
    fontFamily: Berkeley Mono
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    fontFeature: '"tnum"'
  tv-link-title:
    fontFamily: GT America
    fontSize: 26px
    fontWeight: 500
    lineHeight: 30px
  tv-sheet-title:
    fontFamily: GT America
    fontSize: 22px
    fontWeight: 500
    lineHeight: 26px
  tv-dialog-title:
    fontFamily: GT America
    fontSize: 20px
    fontWeight: 500
    lineHeight: 24px
  tv-headline:
    fontFamily: GT America
    fontSize: 18px
    fontWeight: 500
    lineHeight: 22px
  tv-item-name:
    fontFamily: GT America
    fontSize: 15px
    fontWeight: 500
    lineHeight: 19px
  tv-sheet-option:
    fontFamily: GT America
    fontSize: 15px
    fontWeight: 400
    lineHeight: 18px
  tv-sheet-label:
    fontFamily: GT America
    fontSize: 12px
    fontWeight: 500
    lineHeight: 15px
  tv-card-meta:
    fontFamily: GT America
    fontSize: 12px
    fontWeight: 400
    lineHeight: 18px
  tv-footnote:
    fontFamily: GT America
    fontSize: 12px
    fontWeight: 400
    lineHeight: 15px
  tv-link-code:
    fontFamily: Berkeley Mono
    fontSize: 30px
    fontWeight: 400
    lineHeight: 36px
    fontFeature: '"tnum"'
rounded:
  progress: 2px
  extra-small: 4px
  small: 8px
  medium: 12px
  large: 16px
  large-increased: 20px
  extra-large: 28px
  full: 9999px
spacing:
  hairline: 2px
  card-gap: 8px
  gutter: 16px
  dialog-padding: 24px
  touch-target: 48px
  icon: 24px
components:
  navigation-bar:
    backgroundColor: "{colors.surface-container-low}"
    height: 80px
  navigation-indicator:
    backgroundColor: "{colors.secondary-container}"
    rounded: "{rounded.full}"
  navigation-rail:
    width: 96px
  search-bar:
    backgroundColor: "{colors.surface-container-high}"
    textColor: "{colors.on-surface-variant}"
    rounded: "{rounded.full}"
    height: 56px
  top-app-bar:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.on-surface}"
    typography: "{typography.title-lg}"
    height: 64px
  tab-title:
    textColor: "{colors.on-surface}"
    typography: "{typography.headline-lg}"
  file-row:
    textColor: "{colors.on-surface}"
    typography: "{typography.body-lg}"
    height: 64px
  settings-row:
    backgroundColor: "{colors.surface-container}"
    textColor: "{colors.on-surface}"
    typography: "{typography.body-md}"
    rounded: "{rounded.extra-small}"
    height: 56px
  settings-group:
    rounded: "{rounded.large}"
  button-primary:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.on-primary}"
    rounded: "{rounded.full}"
    height: 40px
  button-tonal:
    backgroundColor: "{colors.surface-container-highest}"
    textColor: "{colors.on-surface}"
    rounded: "{rounded.full}"
    height: 40px
  button-destructive:
    backgroundColor: "{colors.error}"
    textColor: "{colors.background}"
    rounded: "{rounded.full}"
    height: 40px
  destructive-text:
    textColor: "{colors.red-text-secondary}"
  fab-extended:
    backgroundColor: "{colors.primary-container}"
    textColor: "{colors.on-primary-container}"
    rounded: "{rounded.large}"
    height: 56px
  action-tile:
    backgroundColor: "{colors.surface-container-high}"
    textColor: "{colors.on-surface}"
    rounded: "{rounded.large-increased}"
    height: 72px
  bottom-sheet:
    backgroundColor: "{colors.surface-container-low}"
    rounded: "{rounded.extra-large}"
  dialog:
    backgroundColor: "{colors.surface-container-high}"
    textColor: "{colors.on-surface}"
    typography: "{typography.title-lg}"
    rounded: "{rounded.extra-large}"
    padding: 24px
  menu:
    backgroundColor: "{colors.surface-container-high}"
    textColor: "{colors.on-surface}"
    rounded: "{rounded.large}"
    width: 240px
  menu-item-selected:
    backgroundColor: "{colors.surface-container-highest}"
    height: 44px
  notice:
    backgroundColor: "{colors.surface-container-high}"
    textColor: "{colors.on-surface}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.large}"
  snackbar:
    backgroundColor: "{colors.inverse-surface}"
    textColor: "{colors.inverse-on-surface}"
    typography: "{typography.body-sm}"
    rounded: "{rounded.small}"
    height: 48px
  transfer-card:
    backgroundColor: "{colors.surface-container}"
    textColor: "{colors.on-surface}"
    rounded: "{rounded.large}"
  transfer-field:
    backgroundColor: "{colors.surface-container-high}"
    rounded: "{rounded.medium}"
  state-dot-downloading:
    backgroundColor: "{colors.primary}"
  state-dot-seeding:
    backgroundColor: "{colors.green-solid}"
  state-dot-failed:
    backgroundColor: "{colors.error}"
  switch-on:
    backgroundColor: "{colors.on-surface}"
    width: 44px
    height: 26px
  switch-off:
    backgroundColor: "{colors.surface}"
    width: 44px
    height: 26px
  switch-off-handle:
    backgroundColor: "{colors.solid}"
    rounded: "{rounded.full}"
    width: 12px
    height: 12px
  switch-on-handle:
    backgroundColor: "{colors.surface}"
    rounded: "{rounded.full}"
    width: 18px
    height: 18px
  progress:
    backgroundColor: "{colors.primary}"
    rounded: "{rounded.progress}"
    height: 4px
  widget:
    backgroundColor: "{colors.background}"
    textColor: "{colors.on-background}"
    rounded: "{rounded.extra-large}"
---

# put.io on Android

Use [putio-design](https://github.com/putdotio/putio-design/blob/main/DESIGN.md)
for tokens, voice and binding tiers. Read `px` in the front matter as dp for
dimensions and sp for text.

## Overview

Tier 2: apply put.io colours, type and icons to Material 3 Expressive on
mobile and Compose for TV. Use the dark theme and disable dynamic colour.
Keep platform interaction states except for [TV focus](#android-tv).
Draw custom components only where specified below.

## Colors

After changing the [tokens](design/tokens.dtcg.json) or Material role map,
run `./gradlew updateDesignMdColors` to refresh this block. Use generated
tokens directly for colours without a Material role.

```yaml
colors:
  primary: "#FDCE45" # --yellow-solid
  on-primary: "#2A1E09" # --primary-foreground
  primary-container: "#FDCE45" # --yellow-solid
  on-primary-container: "#2A1E09" # --primary-foreground
  secondary: "#EDEDED" # --text
  secondary-container: "#FDCE4542" # --yellow-solid at 26%
  on-secondary-container: "#FDCE45" # --yellow-solid
  background: "#161616" # --app-bg
  on-background: "#EDEDED" # --text
  surface: "#161616" # --app-bg
  on-surface: "#EDEDED" # --text
  on-surface-variant: "#A0A0A0" # --text-secondary
  surface-container-low: "#232323" # --component-bg
  surface-container: "#232323" # --component-bg
  surface-container-high: "#282828" # --component-bg-hover
  surface-container-highest: "#2E2E2E" # --component-bg-active
  inverse-surface: "#2E2E2E" # --component-bg-active
  inverse-on-surface: "#EDEDED" # --text
  inverse-primary: "#FFD147" # --yellow-text-secondary
  outline: "#3E3E3E" # --border
  outline-variant: "#343434" # --line
  error: "#E5484D" # --red-solid
  on-error: "#161616" # --app-bg
  red-text-secondary: "#FF8E8A" # --red-text-secondary
  green-solid: "#30A46C" # --green-solid
  solid: "#707070" # --solid
```

- **Neutral** colours apply to surfaces, switches, playback controls, status
  glyphs and secondary buttons.
- **Content yellow** marks content: file-type glyphs, progress, the on-device
  marker, state dots, the selected tab, checkboxes and radios.
- **Action yellow** marks a single primary action per screen or dialog.
- **Red** is for destructive actions, failures and warnings (the
  inactive-account glyph, a full storage bar). Red text and glyphs
  use `red-text-secondary`, since `error` text fails contrast on the surface
  tiers; a red button keeps the `error` fill with dark text.
- **Green** marks seeding and finished transfers, and what product analytics
  would send.
- **Tints under text:** use 9% yellow or 12% green on selected rows and transfer
  progress fills. Keep `on-surface-variant` text at 4.5:1 contrast or higher.

## Typography

Use GT America for interface text, dates, filenames and text values. Use
Berkeley Mono with tabular figures for sizes, times, speeds, counts,
percentages and versions. Include the unit in mono (`30.7 MB`, `1.4 MB/s`,
`42%`). The minimum size is 12sp.

The front matter's roles map onto Material's slots on the phone; the `tv-*`
roles are the TV's scale. `mono` takes the size of the text it sits in.

## Layout

- **Mobile:** Choose a navigation bar or rail by window width. Keep a 16dp
  gutter. On wide screens, show Files and Account details beside the list.
  Limit Account rows to 640dp and give each Transfers column at least 360dp.
- **TV:** Place pill tabs after the wordmark inside the `tv.overscan` inset.
  Show details for the focused item beside the list.
- Each tab keeps its own back stack. Back pops within the tab, then returns to
  the first tab, then leaves the app. On TV, Back focuses the tab bar before it
  changes tab.
- Every target is at least 48dp.

## Elevation & Depth

Use `surface-container` tones for elevation. Dim the background behind sheets
and dialogs with a scrim. Keep Material shadows only on menus and snackbars.

## Shapes

Corners follow the front matter's `rounded` scale: extra-large for sheets and
dialogs, large for cards, menus and notices, full pills for search, buttons,
tabs and the nav indicator.

## Motion

Use Material's standard springs. Use fade through between tabs and shared
axis within a tab. Keep platform transitions for sheets, dialogs and menus.
Preview each back navigation with predictive back. With reduced motion,
use fades for transitions and still frames for animations.

Use [Moonrise](https://design.put.io/preview/01-brand-app-icon.html#moonrise)
once on cold launch. Match the launcher identity. Restore the session while
the 2.3-second animation plays. Hold the settled frame for a longer restore.
Skip the animation for reduced motion, warm resumes, links and errors.

## Components

- **Rows:** Show the name above the metadata, one line each. Truncate long
  names in the middle to preserve the extension. Keep dividers and progress
  indicators out of file rows.
- **Playback mark:** Read the SDK's `playbackState` once per row. End the
  metadata line with a regular eye for video or headphones for audio. Use
  the metadata colour at 55% opacity for “Started” and full opacity for
  “Played”. Expose the label to screen readers. Omit the mark for unplayed
  files and never show a percentage or duration in the mark.
- **Item actions:** Show available actions in a bottom sheet on mobile or a
  side sheet on TV. Put Delete last, in red.
- **Confirmation:** Use a red confirmation button for permanent deletion,
  Empty trash, Clear history, revoking a link, removing a download and Sign out.
  Move to trash immediately and offer Undo in a snackbar.
- **Switch:** Draw a compact neutral switch. Outline the track when off and
  fill it with `on-surface` when on. Let the whole row toggle the switch.
- **Empty and error states:** the
  [put.io empty-state voice](https://github.com/putdotio/putio-design/blob/main/system/preview/12-empty-state.html):
  a mono kaomoji, a one-line headline, one sentence, at most one action. No
  artwork. Lists load with skeleton rows in the row's slots; a full-screen
  state may show one centred spinner.
- **Consent:** Give Allow and Don't allow equal tonal buttons in the product
  analytics prompt. Neither button is yellow or selected by default.
- **Notices:** Keep the inactive account notice out of the focus order.

## Do's and Don'ts

- Generate colour and type values from the tokens and front matter.
- Use regular Phosphor icons for controls. Reserve filled icons for selected
  or active states and file types. Give Save to put.io and Download distinct icons.
- Use Android conventions: long-press to select, an extended floating action
  button and the system back gesture.
- Pair each colour cue with a word or icon.
- Use the same wording on mobile and TV. Omit periods at the end of headlines,
  write “trash” lowercase in running text, end progress labels with “…” and
  put filenames in curly quotes. Follow
  [`checkCopyStyle`](build-logic/src/main/kotlin/PutioRootPlugin.kt) for wording.

## Accessibility

- Respect the system font scale up to 1.3 on mobile and 1.15 on TV.
- Name icon-only controls by what they change. Give truncated names their
  full text as the accessibility description.

## Android TV

Use Blueprint on both apps for debug and local nightly variants. Both Play
bundles use `productionRelease`: Starfield for dedicated nightlies, Charcoal
for candidates and production. Keep themed launcher icons monochrome. Match the
[banner and fallback card](https://design.put.io/preview/01-brand-app-icon.html)
to the square icon. Prefer real poster artwork when available.

Design for a 960 × 540dp screen and a D-pad. Keep Transfers, Downloads,
Cast, selection, sharing and exclusive links on mobile.

- **Focus:** Give focused rows, tabs, chips, cards and tonal buttons a light
  fill with dark text. Keep yellow off that fill. Add a ring to filled buttons
  without changing their fill. Keep the focused item at its original size.
- **Focus memory:** returning from the player, a sheet or another tab lands on
  what had focus before.
- **Side sheets:** Open secondary surfaces from the right. Use dialogs for
  confirmation, notices and text entry.
- **Back** closes the topmost layer first: a sheet, then the player controls,
  and only then the screen.
- **Seeking:** Rewind and fast-forward seek immediately. Left and right do
  the same when the seek bar has focus or the controls are hidden. Hold to
  accelerate. Preserve the playing or paused state.
- **Now Playing:** audio's controls stay visible, so Back leaves it once
  every sheet is closed.
