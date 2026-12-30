# PRD: Dashboard Control Layout Refresh

**Status:** Approved baseline — implementation decisions confirmed  
**Feature slug:** `dashboard-control-layout`  
**Target:** Native Android app, portrait-first Compose UI

## Problem and outcomes

The current dashboard spreads floating controls, image selection, drawing modes and adjustment tools across competing cards. The selected mode can show an unwanted inset strip; section accents are inconsistent; the image preview is too small; and secondary navigation/copy takes space away from the drawing workflow.

**Success metrics**
- A user can reach image selection, drawing mode, style preset and edit tools from the Home screen without opening the drawer.
- The selected style has one visible selected treatment: cyan outline/fill, with no inset block.
- The image preview is visibly larger than the current 76dp empty state and remains usable on a small portrait screen.
- All primary app surfaces use the same Dark Navy/Cyan theme tokens.
- Floating control is absent from Drawing View and its top-bar state matches the actual overlay service state.
- No existing drawing-plan, progress, palette or saved-image data is lost.

## Users and stories

1. **As a user starting a drawing**, I want a larger image preview so I can confirm the selected image before processing.  
   **Acceptance:** Empty and selected states use the same larger preview region; image aspect ratio is preserved; loading and decode errors have clear states.
2. **As a user choosing an output**, I want Drawing Style and Style Preset separated from image selection and edit controls.  
   **Acceptance:** Mode selection remains in Drawing Workflow; only presets for the selected mode appear in a dedicated Style Preset card; changing a preset invalidates stale plans and preview state.
3. **As a user controlling overlays**, I want Floating ON/OFF in the top-left header and a reliable state indicator.  
   **Acceptance:** Header control reflects the persisted service state; permission denial opens Android overlay settings; toggle is hidden in Drawing View; service start/stop failures are surfaced.
4. **As a user adjusting an image**, I want one Edit Tools switch that opens/closes the adjustment controls.  
   **Acceptance:** Switch is placed in the current floating-control area of the Home workflow; it is disabled until an image is available or while processing/drawing; opening and closing it does not clear image or plan unless a changed adjustment requires reprocessing.
5. **As a user**, I want one consistent interface and less clutter.  
   **Acceptance:** Use shared theme tokens for cards, borders, icons and selected states; remove About VYROX and Projects entry points from visible navigation; remove redundant explanatory copy and the extra bottom plate while preserving Android system navigation.

## Scope

**V1 ships**
- Move Floating ON/OFF into the top-left app header, next to the menu/title area.
- Enlarge the image preview area and provide empty, selected, loading and error states.
- Put mode-specific Style Presets in a separate card.
- Add a single Edit Tools ON/OFF switch in the agreed control location.
- Hide the floating toggle on Drawing View.
- Unify Home/Drawing surfaces and shell accents under Dark Navy + cyan/blue semantic tokens.
- Remove About VYROX and Projects from visible app navigation; remove filler copy and app-added bottom padding/plate where it causes the reported obstruction.
- Keep drawing engine, image-processing behavior and Android permission requirements unchanged.

**Not in V1**
- Rewriting the stroke planner, executor, palette, overlay service or project serialization.
- Deleting existing project files or saved drawing plans.
- Changing overlay permissions, accessibility-service declarations or release signing.
- Adding analytics, backend APIs, accounts or cloud image upload.
- Rebuilding the app's full navigation architecture.

## Behavior and UI states

- Given no image, when Home opens, show a large empty preview and disable image-dependent edit controls.
- Given an image, when selection completes, show the image preview; while processing show progress; on decode/process failure show a recoverable error and keep the last valid state where safe.
- Given a mode, when its preset is selected, update the selected treatment and invalidate the old stroke plan before a new plan is generated.
- Given overlay permission is missing, when Floating is enabled, open Android's overlay-permission screen and do not claim it is ON.
- Given overlay permission is granted, when Floating is toggled, start/stop the existing service and reflect the service's persisted enabled state.
- Given Drawing View is active, do not render the top-bar floating switch; the floating overlay service itself remains controllable by its existing overlay UI.
- Given a user opens Edit Tools, show existing adjustment controls; closing the panel must not discard the selected image.
- Given Projects/About are removed from navigation, do not delete local project metadata or image files as a side effect.

## Data and API

- No network API or database migration is required.
- Reuse existing `vyrox_floating_position` SharedPreferences state for overlay enabled status and existing `vyrox_ui_settings` theme preference.
- Keep `VyroxProjectStore` JSON/file format unchanged in V1.
- Keep the existing `VyroxDrawingSession` plan/progress persistence contract unchanged.
- Edit Tools visibility may remain transient UI state unless owner requests persistence.

## Acceptance checklist

- [ ] Header floating switch shows accurate ON/OFF state and handles missing permission.
- [ ] Floating switch is hidden on Drawing View.
- [ ] Preview is larger, aspect-ratio-safe and handles empty/loading/error/success.
- [ ] Style Presets have a separate card and show only valid presets for the current mode.
- [ ] Selected preset has no inset strip or stacked shadow block.
- [ ] Edit Tools has one clear ON/OFF switch and preserves image selection.
- [ ] Home, Drawing and shell use consistent theme tokens in Dark and Light modes.
- [ ] Projects/About are not visible in navigation; project files are untouched.
- [ ] No extra app plate obscures the Android navigation area.
- [ ] Debug build, lint task and available tests pass; physical-device checks cover overlay permission and drawing-view navigation.

## Open questions for owner

1. **Projects — confirmed:** Hide Projects navigation and entry points only. Preserve saved project metadata, image files and automatic/local save behavior. Do not delete existing data.
2. **Edit Tools — confirmed:** Place one ON/OFF switch in the Home workflow control area; when ON, expand the existing adjustment panel directly below it.
3. **Theme — confirmed:** Preserve both Dark Navy + Cyber Neon and Light mode with equivalent semantic surfaces.
4. **Header order — confirmed:** Menu → compact Floating ON/OFF control → VYROX-DRAW title. Hide the header control on Drawing View.

These decisions do not authorize changes to drawing execution, palette ordering, storage formats or Android permission enforcement.
