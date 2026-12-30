# VYROX-DRAW architecture overview

## Runtime shape
VYROX-DRAW is a single-Activity Android application. Compose owns the dashboard, settings and permission UI. Android services provide accessibility gesture execution and native overlay controls. Image selection and processing are performed on-device.

## Main modules
| Area | Primary files | Responsibility |
|---|---|---|
| Entry and shell | `MainActivity.kt`, `VyroxAppShell.kt` | Activity lifecycle, theme, shell and top-level page selection |
| Dashboard | `Dashboard.kt` | Image selection, processing workflow, presets, preview and session controls |
| Drawing plan | `VyroxStrokePlan.kt`, `SourceDrawingEngine.kt` | Plan models, raster-to-stroke conversion and preview |
| Optimizers | `SourceStrokeTravelOptimizer.kt`, `VyroxSmartOptimizer.kt` | Stroke ordering and optimization diagnostics |
| Image pipeline | `ImageProcessor.kt` | Local bitmap preparation and mode-specific processing |
| Palette | `ColorPalette.kt` | Exact 120-slot palette and colour mapping |
| Session execution | `VyroxAccessibilityService.kt` | Accessibility gesture dispatch, checkpoints and session recovery |
| Overlays | `overlay/VyroxFloatingService.kt`, `overlay/SmartDrawingFrameService.kt`, `overlay/VyroxReferenceOverlayService.kt` | Native floating controller, drawing frame and reference image |
| Projects | `VyroxProjectStore.kt` | Local project metadata and image persistence |
| Updates | `AppUpdater.kt` | GitHub release metadata, APK download and Android install handoff |

## State and persistence
- UI theme preferences are stored in `vyrox_ui_settings`.
- Floating controller state uses `vyrox_floating_position`.
- The exact palette is persisted locally by `ColorPalette`.
- Project metadata is stored in SharedPreferences; image copies live under `filesDir/vyrox-projects`.
- Drawing plan and progress checkpoints are persisted by the drawing session implementation.

## Data flow
1. User selects an image through Android's content picker.
2. The local image pipeline decodes and prepares a working bitmap.
3. The drawing engine converts the prepared image into a stroke plan.
4. The preview displays the plan; the accessibility service executes only after the user starts the session and required Android permissions are enabled.
5. The session persists confirmed progress so interruption recovery can resume from a known checkpoint.

## Boundaries
The dashboard should call existing processing/session APIs rather than duplicate drawing algorithms. UI redesign must not change gesture execution, palette ordering, saved-project serialization or permission enforcement. Physical-device behavior must be checked on Android; a successful CI build is not proof of overlay or target-app compatibility.
