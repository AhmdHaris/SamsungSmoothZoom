#!/usr/bin/env python3
"""Pin Camera 17 V3 hook signatures and read-only contracts to the supplied 17.0.00.43 DEX."""
from __future__ import annotations
import argparse
from pathlib import Path
import re

EXPECTED = {
    "smali_classes2/p8/n1.smali": [
        r"\.method public final e\(F\)V",
        r"\.method public final v\(Ll9/f0;II\)V",
    ],
    "smali_classes4/p8/l1.smali": [r"\.method public final a\(Lu8/p;\)Z"],
    "smali_classes2/u8/p.smali": [
        r"\.method public final c\(Landroid/hardware/camera2/CaptureRequest\$Key;Ljava/lang/Object;\)V",
    ],
    "smali_classes5/p8/e0.smali": [
        r"\.method public final a\(Lz8/j1;\)V",
        r"\.method public final b\(Lz8/j1;Ljava/lang/Object;\)V",
        r"\.method public final c\(Landroid/hardware/camera2/CaptureRequest\$Key;Ljava/lang/Object;\)V",
        r"\.method public final f0\(Lz8/j1;\)V",
        r"\.method public final i\(Ll9/x;\)V",
    ],
    "smali_classes2/u8/m.smali": [
        r"\.method public final H\(Lcom/samsung/android/camera/core2/MakerInterface;Lcom/samsung/android/camera/core2/CamDevice;\)V",
        r"\.method public final M\(Lcom/samsung/android/camera/core2/maker/MakerBase;Lcom/samsung/android/camera/core2/CamDevice;\)V",
        r"\.method public final e0\(Lcom/samsung/android/camera/core2/maker/MakerBase;Lcom/samsung/android/camera/core2/CamDevice;\)V",
        r"\.method public final i0\(Lcom/samsung/android/camera/core2/maker/MakerBase;Lcom/samsung/android/camera/core2/CamDevice;\)V",
    ],
    "smali_classes2/com/samsung/android/camera/core2/device/CamDevicePrevCaptureCallback.smali": [
        r"\.method public final onCaptureStarted\(Landroid/hardware/camera2/CameraCaptureSession;Landroid/hardware/camera2/CaptureRequest;JJ\)V",
        r"\.method public final onCaptureProgressed\(Landroid/hardware/camera2/CameraCaptureSession;Landroid/hardware/camera2/CaptureRequest;Landroid/hardware/camera2/CaptureResult;\)V",
        r"\.method public final onCaptureCompleted\(Landroid/hardware/camera2/CameraCaptureSession;Landroid/hardware/camera2/CaptureRequest;Landroid/hardware/camera2/TotalCaptureResult;\)V",
        r"\.method public final onCaptureFailed\(Landroid/hardware/camera2/CameraCaptureSession;Landroid/hardware/camera2/CaptureRequest;Landroid/hardware/camera2/CaptureFailure;\)V",
        r"\.method public final onCaptureSequenceAborted\(Landroid/hardware/camera2/CameraCaptureSession;I\)V",
        r"\.method public final onCaptureSequenceCompleted\(Landroid/hardware/camera2/CameraCaptureSession;IJ\)V",
    ],
    "smali_classes2/com/samsung/android/camera/core2/CamCapability$1.smali": [
        r"\.method public final declared-synchronized a\(\)Landroid/hardware/camera2/CameraCharacteristics;",
        r"\.method public final declared-synchronized b\(Ljava/lang/String;\)Landroid/hardware/camera2/CameraCharacteristics;",
    ],
}


def method_body(text: str, descriptor_prefix: str) -> str:
    start = text.find(descriptor_prefix)
    if start < 0:
        return ""
    end = text.find(".end method", start)
    return text[start:end] if end > start else ""


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("smali_root", type=Path)
    args = parser.parse_args()
    root = args.smali_root.resolve()
    project = Path(__file__).resolve().parents[1]
    failures: list[str] = []
    checks = 0

    for relative, patterns in EXPECTED.items():
        path = root / relative
        if not path.is_file():
            failures.append(f"missing exact DEX file: {relative}")
            continue
        content = path.read_text(encoding="utf-8", errors="replace")
        for pattern in patterns:
            checks += 1
            if not re.search(pattern, content):
                failures.append(f"DEX signature missing: {relative}: {pattern}")

    capability_path = root / "smali_classes2/com/samsung/android/camera/core2/CamCapability$1.smali"
    if capability_path.is_file():
        capability_text = capability_path.read_text(encoding="utf-8", errors="replace")
        for label, descriptor in (
            ("logical supplier a()", ".method public final declared-synchronized a()"),
            ("physical supplier b(String)", ".method public final declared-synchronized b(Ljava/lang/String;)"),
        ):
            body = method_body(capability_text, descriptor)
            checks += 1
            if "CameraManager;->getCameraCharacteristics(Ljava/lang/String;)Landroid/hardware/camera2/CameraCharacteristics;" not in body:
                failures.append(f"{label} does not call CameraManager.getCameraCharacteristics in this DEX")

    # The camera-device id mapping is pinned to the exact Core2 implementation.
    cam_impl = root / "smali_classes2/com/samsung/android/camera/core2/device/CamDeviceImpl.smali"
    checks += 1
    if not cam_impl.is_file() or not re.search(
        r"\.method public final m\(\)Ljava/lang/String;\s+\.locals 0\s+"
        r"iget-object p0, p0, Lcom/samsung/android/camera/core2/device/CamDeviceImpl;->e:Ljava/lang/String;\s+"
        r"return-object p0\s+\.end method",
        cam_impl.read_text(encoding="utf-8", errors="replace") if cam_impl.is_file() else "",
    ):
        failures.append("CamDeviceImpl.m():String no longer verified as returning its e:String camera ID field")

    # Camera 17 transition observer exact target list and API metadata contract.
    transition = project / "app/src/main/java/dev/haris/smoothzoom/hook/Camera17TransitionObserver.kt"
    if not transition.is_file():
        failures.append("Camera17TransitionObserver.kt missing")
    else:
        text = transition.read_text(encoding="utf-8")
        expected_ids = [
            "camera17.core2.logical.characteristics", "camera17.core2.physical.characteristics",
            "camera17.camera.characteristics", "camera17.state.enqueue",
            "camera17.state.enqueue.payload", "camera17.state.queue.completion",
            "camera17.maker.ready", "camera17.maker.disconnected", "camera17.maker.connected",
            "camera17.maker.connect.failed", "camera17.preview.capture.started",
            "camera17.preview.capture.progressed", "camera17.preview.capture.completed",
            "camera17.preview.capture.failed", "camera17.preview.sequence.aborted",
            "camera17.preview.sequence.completed",
        ]
        for target_id in expected_ids:
            checks += 1
            if target_id not in text:
                failures.append(f"V3 source target missing: {target_id}")
        checks += 1
        if "const val TOTAL_TARGETS = 16" not in text:
            failures.append("Camera17TransitionObserver total target count is not 16")
        for marker in (
            "getCameraCharacteristics", "getPhysicalCameraIds", "getAvailableCaptureResultKeys",
            "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID", "SENSOR_INFO_TIMESTAMP_SOURCE",
            "LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE", "activePhysicalIdKeySupported",
            "activePhysicalIdPresentInResult", "physicalResultMetadataIds",
            "MAX_CAPTURE_START_ENTRIES = 64", "MAX_CAMERA_FACTS_ENTRIES = 32",
            "private class CaptureStartKey", "session === other.session",
            "MAX_PREVIEW_SAMPLES_PER_WINDOW = 12", "camera17.core2.logical.characteristics",
            "camera17.core2.physical.characteristics", "zoomTransitionCorrelator.recordFrame(evidence)",
            'source = "core2_physical_supplier"', 'source = "core2_logical_supplier"',
        ):
            checks += 1
            if marker not in text:
                failures.append(f"V3 Camera2 characteristics / sampling marker missing: {marker}")
        code_only = re.sub(r"/\*[\s\S]*?\*/", "", text)
        code_only = "\n".join(line.split("//", 1)[0] for line in code_only.splitlines())
        checks += 1
        if len(re.findall(r"\bchain\.proceed\(\)", code_only)) != 1:
            failures.append("transition observer must have exactly one chain.proceed() call site")

    correlator = project / "app/src/main/java/dev/haris/smoothzoom/hook/Camera17ZoomTransitionCorrelator.kt"
    if not correlator.is_file():
        failures.append("Camera17ZoomTransitionCorrelator.kt missing")
    else:
        text = correlator.read_text(encoding="utf-8")
        for marker in (
            "frame.captureStartedObservedMonotonicNs",
            "frameObservationNs < transition.armedAtNs",
            "temporallyMatchedTransitionId", "metadata_plateau_observed",
            "no_observed_metadata_change", "resultZoom", "resultCrop", "activePhysicalId",
        ):
            checks += 1
            if marker not in text:
                failures.append(f"correlator contract marker missing: {marker}")
        transition_source = (project / "app/src/main/java/dev/haris/smoothzoom/hook/Camera17TransitionObserver.kt").read_text(encoding="utf-8")
        for marker in ("preFrameCapacity = 6", "postFrameLimit = 12", "maxPendingTransitions = 4", "stableFrameThreshold = 3"):
            checks += 1
            if marker not in transition_source:
                failures.append(f"correlator bound/config marker missing from observer: {marker}")
        # Request echoes must not enter the output-side plateau signature.
        signature = method_body(text, "fun metadataSignature(): String?")
        checks += 1
        if "requestZoom" in signature or "requestCrop" in signature:
            failures.append("request echo is incorrectly included in the output metadata plateau signature")

    zoom = project / "app/src/main/java/dev/haris/smoothzoom/hook/Camera17ZoomObserver.kt"
    if not zoom.is_file():
        failures.append("Camera17ZoomObserver.kt missing")
    else:
        text = zoom.read_text(encoding="utf-8")
        code_only = re.sub(r"/\*[\s\S]*?\*/", "", text)
        code_only = "\n".join(line.split("//", 1)[0] for line in code_only.splitlines())
        checks += 1
        if len(re.findall(r"\bchain\.proceed\(\)", code_only)) != 1:
            failures.append("zoom observer must have exactly one chain.proceed() call site")
        marker = text.find("Camera17TransitionObserver.onZoomJumpTargetObserved(")
        proceed = text.find("val result = chain.proceed()")
        checks += 1
        if marker < 0 or proceed < 0 or marker > proceed:
            failures.append("zoom correlation marker must be armed before the original callback")
        checks += 1
        arm_start = text.rfind("runCatching {", 0, marker)
        arm_end = text.find("}.onFailure", marker)
        checks += 1
        if "markerMonotonicNs = startedNs" not in text or arm_start < 0 or arm_end < marker or arm_end > proceed:
            failures.append("zoom marker must use interceptor-entry time and be isolated from original callback failures")

    # Version router keeps strict exact version selection and isolated branches.
    router = project / "app/src/main/java/dev/haris/smoothzoom/hook/CameraVersionRouter.kt"
    if not router.is_file():
        failures.append("CameraVersionRouter.kt missing")
    else:
        text = router.read_text(encoding="utf-8")
        i16 = text.find("private fun installCamera16(")
        i17 = text.find("private fun installCamera17(")
        version_reader = text.find("private fun readCameraVersionName(")
        body16 = text[i16:i17] if i16 >= 0 and i17 > i16 else ""
        body17 = text[i17:version_reader] if i17 >= 0 and version_reader > i17 else ""
        checks += 1
        if "CameraHookInstaller(owner, classLoader).install()" not in body16 or "RemoteZoomConfigReader.install(owner)" not in body16:
            failures.append("Camera 16 branch no longer uses its original installer/config reader")
        checks += 1
        if "Camera17TransitionObserver.install(owner, classLoader)" not in body17 or "Camera17ZoomObserver.install(owner, classLoader)" not in body17:
            failures.append("Camera 17 branch does not install both observer groups")
        router_code = "\n".join(line.split("//", 1)[0] for line in text.splitlines())
        code_i17 = router_code.find("private fun installCamera17(")
        code_reader = router_code.find("private fun readCameraVersionName(", code_i17)
        code_body17 = router_code[code_i17:code_reader] if code_i17 >= 0 and code_reader > code_i17 else ""
        checks += 1
        if "CameraHookInstaller" in code_body17 or "RemoteZoomConfigReader" in code_body17:
            failures.append("Camera 17 branch crossed into the Camera 16 installer/config path")

    if failures:
        print(f"FAIL: {len(failures)} issue(s), {checks} checks")
        for failure in failures:
            print(f" - {failure}")
        return 1
    print(f"PASS: {checks} Camera 17 V3 exact-Dex/source contract checks")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
