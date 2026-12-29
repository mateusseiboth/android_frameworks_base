# Default focus highlight over games and video

LineageOS for PCs keeps `config_useDefaultFocusHighlight` on, so keyboard users see which control has
focus. A key press that types a character, space or Enter leaves touch mode and `ViewRootImpl` gives focus
to the default focusable view. When that view is a full-window container above a game's SurfaceView
(Unreal's `GameActivity > DecorView > content > FrameLayout > SurfaceView`, issue #706), the default
highlight (`selectableItemBackground`) is drawn after the children over the whole picture, and the game
stays gray until focus moves away.

`View.switchDefaultFocusHighlight()` now also requires `!isDefaultFocusHighlightOverContent()`. The
highlight is skipped on a focused ViewGroup that:

- is at least as large as its window's root view, or
- has a visible SurfaceView or TextureView descendant at least as large as the group itself.

Leaf views (buttons, text fields, images) and containers smaller than the window keep the highlight. The
check runs only on a focus change that would show the highlight, and the descendant walk only enters
children at least as large as the focused group. `isDefaultFocusHighlightNeeded()` (a TestApi) and the
config default are unchanged.
