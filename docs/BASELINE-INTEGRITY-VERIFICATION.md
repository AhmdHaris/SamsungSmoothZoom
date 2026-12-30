# Baseline Integrity Verification

Compared this experiment tree against the pristine v0.5.0 source archive supplied in this conversation.

The following critical Camera16/Camera17 baseline files are byte-identical (SHA-256):

- `app/src/main/java/dev/haris/smoothzoom/hook/CameraHookInstaller.kt`
  - SHA-256: `a8a6856d9bbdcdec8b2349da0cb808d9ea2d1f5e532023c22a575ba22af76550`
- `app/src/main/java/dev/haris/smoothzoom/hook/HookTargets.kt`
  - SHA-256: `1263859c9b7a8a370b1e46db05f2cfe4a8e3f86235460d44678c3f2d0af62d3c`
- `app/src/main/java/dev/haris/smoothzoom/engine/UniversalCubicZoomEngine.kt`
  - SHA-256: `dbc396dd20b244d89104fb76f00c15d53408ee725dac2b9c4e14d54d2a85a938`
- `app/src/main/java/dev/haris/smoothzoom/engine/Camera17ZoomLevelSchedule.kt`
  - SHA-256: `480e768497772655305aeacaee3aeda6ece2a040e62310843ffcb785270e3b48`
- `app/src/main/java/dev/haris/smoothzoom/hook/Camera17ZoomObserver.kt`
  - SHA-256: `e1e9fe1ce0c5151e80097eb6c360e683d59e80f1388ed333cd618d24607dd6e6`
- `app/src/main/java/dev/haris/smoothzoom/hook/Camera17TransitionObserver.kt`
  - SHA-256: `03b9a9daf1025440f4c175ce5394ed465df58f26a63b7e802f92aa81539fddff`

The experiment does modify `Camera17CubicCurveHook.kt` in its own working copy to route an explicitly enabled Lens Switch curve profile only when a branch-6 `onLensSelect` marker is visible at `ZoomView.H2`. This file is not byte-identical to v0.5.0.

No files in the user-supplied v0.5.0 archive were modified. The experiment is a separate copy.
