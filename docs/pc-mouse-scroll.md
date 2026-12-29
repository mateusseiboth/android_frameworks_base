# Mouse drag scrolling in the Settings SPA pages

LineageOS for PCs. Compose foundation leaves a primary button mouse drag (and a touchpad click and drag,
which arrives as a mouse) to the content: `CanDragCalculation` in `Scrollable.kt` turns dragging off for
`PointerType.Mouse`. Framework Views (RecyclerView, ScrollView) scroll with that drag, so only the Compose
pages of Settings (SettingsLib Spa) were left scrolling with the wheel alone.

SpaLib and SpaPrivilegedLib take `PcUiCompose` (`vendor/pc/ui/compose`, shared with the PC apps) in their
static_libs and use it where SPA pages scroll:

- `RegularScaffold`, `HomeScaffold`, both columns of `GlifScaffold`: `desktopVerticalScroll` in place of
  `verticalScroll`.
- `LazyCategory` and SpaPrivileged's `AppList` (the app lists, also under `SearchScaffold`): `desktopScroll`
  with the list's `LazyListState`.
- Dialog text (`SettingsAlertDialog`, `SettingsAlterDialogContent`) and the `ListPreference` dialog.

A drag scrolls the page like a finger and a thin scrollbar shows while it scrolls or the pointer is over it.
The drag scrolls the list directly, not through nested scrolling, so it does not collapse the large top app
bar the way a wheel or a finger does. `SettingsPager` swipes are not covered: its tabs switch pages.
