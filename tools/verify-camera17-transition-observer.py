#!/usr/bin/env python3
"""Verify the pinned Camera 17 transition observer against a decompiled APK tree."""
from __future__ import annotations
import argparse
from pathlib import Path
import re
import sys

EXPECTED = {
    "smali_classes5/p8/e0.smali": [
        r"\.method public final a\(Lz8/j1;\)V",
        r"\.method public final b\(Lz8/j1;Ljava/lang/Object;\)V",
        r"\.method public final f0\(Lz8/j1;\)V",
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
}


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("smali_root", type=Path, help="Root of the decompiled SamsungCamera_src tree")
    args = parser.parse_args()
    root = args.smali_root.resolve()
    failures: list[str] = []
    checks = 0
    for relative, patterns in EXPECTED.items():
        path = root / relative
        if not path.is_file():
            failures.append(f"missing file: {relative}")
            continue
        content = path.read_text(encoding="utf-8", errors="replace")
        for pattern in patterns:
            checks += 1
            if not re.search(pattern, content):
                failures.append(f"signature missing: {relative}: {pattern}")
    cam_impl = root / "smali_classes2/com/samsung/android/camera/core2/device/CamDeviceImpl.smali"
    if not cam_impl.is_file():
        failures.append("missing CamDeviceImpl.smali")
    else:
        content = cam_impl.read_text(encoding="utf-8", errors="replace")
        checks += 1
        if not re.search(
            r"\.method public final m\(\)Ljava/lang/String;\s+\.locals 0\s+"
            r"iget-object p0, p0, Lcom/samsung/android/camera/core2/device/CamDeviceImpl;->e:Ljava/lang/String;\s+"
            r"return-object p0\s+\.end method",
            content,
        ):
            failures.append("CamDeviceImpl.m():String is not verified as returning the e:String camera ID field")

    maker_callback = root / "smali_classes2/u8/m.smali"
    if not maker_callback.is_file():
        failures.append("missing u8/m.smali MakerStateCallback")
    else:
        maker_text = maker_callback.read_text(encoding="utf-8", errors="replace")
        connected_start = maker_text.find(".method public final e0(")
        connected_end = maker_text.find(".end method", connected_start)
        connected_body = maker_text[connected_start:connected_end] if connected_start >= 0 and connected_end > connected_start else ""
        for marker in (
            "Lcom/samsung/android/camera/core2/CamDevice;->m()Ljava/lang/String;",
            "Lz8/j1;->CONNECT_MAKER:Lz8/j1;",
            "Lp8/e0;->f0(Lz8/j1;)V",
        ):
            checks += 1
            if marker not in connected_body:
                failures.append(f"u8.m.e0 camera-connected flow marker missing: {marker}")

    state_enum = root / "smali_classes2/z8/j1.smali"
    expected_states = [
        "OPEN_CAMERA", "CLOSE_CAMERA", "PREPARE_OPEN_CAMERA", "PREPARE_SWITCH_CAMERA",
        "SWITCH_MULTI_CAMERA_ORDER", "INITIALIZE_MAKER", "SWITCH_TARGET_MAKER", "START_CONNECTING_MAKER",
        "UPDATE_MAKER", "UPDATE_MULTI_MAKER", "CONNECT_MAKER", "WAIT_PREVIEW_SURFACE",
        "WAIT_EXTRA_PREVIEW_SURFACE", "PREPARE_MAKER", "PREPARE_VIDEO_MAKER", "PREPARE_START_PREVIEW",
        "START_PREVIEW", "STOP_PREVIEW", "RESTART_PREVIEW", "START_VIDEO_PREVIEW",
        "STOP_VIDEO_PREVIEW", "START_MULTI_VIDEO_PREVIEW", "STOP_MULTI_VIDEO_PREVIEW",
    ]
    if not state_enum.is_file():
        failures.append("missing z8/j1.smali state enum")
    else:
        enum_text = state_enum.read_text(encoding="utf-8", errors="replace")
        for state in expected_states:
            checks += 1
            if f"{state}:Lz8/j1;" not in enum_text:
                failures.append(f"state enum member missing: {state}")

    preview_callback = root / "smali_classes2/com/samsung/android/camera/core2/device/CamDevicePrevCaptureCallback.smali"
    if preview_callback.is_file():
        preview_text = preview_callback.read_text(encoding="utf-8", errors="replace")
        checks += 1
        if not re.search(
            r"\.method public final onCaptureStarted\(Landroid/hardware/camera2/CameraCaptureSession;"
            r"Landroid/hardware/camera2/CaptureRequest;JJ\)V\s+\.locals 0\s+return-void\s+\.end method",
            preview_text,
        ):
            failures.append("onCaptureStarted is no longer the verified no-op; review before changing observer scope")
    router = Path(__file__).parents[1] / "app/src/main/java/dev/haris/smoothzoom/hook/CameraVersionRouter.kt"
    if not router.is_file():
        failures.append("CameraVersionRouter.kt missing from source tree")
    else:
        router_text = router.read_text(encoding="utf-8")
        camera16_start = router_text.find("private fun installCamera16(")
        camera17_start = router_text.find("private fun installCamera17(")
        version_reader_start = router_text.find("private fun readCameraVersionName(")
        camera16_body = router_text[camera16_start:camera17_start] if camera16_start >= 0 and camera17_start > camera16_start else ""
        camera17_body = router_text[camera17_start:version_reader_start] if camera17_start >= 0 and version_reader_start > camera17_start else ""
        checks += 1
        if "CameraHookInstaller(owner, classLoader).install()" not in camera16_body or "RemoteZoomConfigReader.install(owner)" not in camera16_body:
            failures.append("Camera 16 branch no longer uses its established installer/config reader")
        checks += 1
        if "Camera17TransitionObserver.install(owner, classLoader)" not in camera17_body or "Camera17ZoomObserver.install(owner, classLoader)" not in camera17_body:
            failures.append("Camera 17 branch does not install both observer groups")
        router_code = "\n".join(line.split("//", 1)[0] for line in router_text.splitlines())
        camera17_code_start = router_code.find("private fun installCamera17(")
        camera17_code_end = router_code.find("private fun readCameraVersionName(", camera17_code_start)
        camera17_code_body = router_code[camera17_code_start:camera17_code_end] if camera17_code_start >= 0 and camera17_code_end > camera17_code_start else ""
        checks += 1
        if "CameraHookInstaller" in camera17_code_body or "RemoteZoomConfigReader" in camera17_code_body:
            failures.append("Camera 17 branch crossed into Camera 16 installer/config path")
        checks += 1
        if "installed = zoomInstallation.installed + transitionInstallation.installed" not in camera17_body or "total = zoomInstallation.total + transitionInstallation.total" not in camera17_body:
            failures.append("Camera 17 aggregate hook summary does not combine both observer groups")

    source = Path(__file__).parents[1] / "app/src/main/java/dev/haris/smoothzoom/hook/Camera17TransitionObserver.kt"
    if not source.is_file():
        failures.append("Camera17TransitionObserver.kt missing from source tree")
    else:
        text = source.read_text(encoding="utf-8")
        expected_ids = [
            "camera17.state.enqueue", "camera17.state.enqueue.payload", "camera17.state.queue.completion",
            "camera17.maker.ready", "camera17.maker.disconnected", "camera17.maker.connected",
            "camera17.maker.connect.failed", "camera17.preview.capture.started",
            "camera17.preview.capture.progressed", "camera17.preview.capture.completed",
            "camera17.preview.capture.failed", "camera17.preview.sequence.aborted",
            "camera17.preview.sequence.completed",
        ]
        for target_id in expected_ids:
            checks += 1
            if target_id not in text:
                failures.append(f"source target missing: {target_id}")
        checks += 1
        if "const val TOTAL_TARGETS = 13" not in text:
            failures.append("target count constant mismatch")
        for required_marker in (
            "getCameraId", "getPhysicalCameraTotalResults", "getKeys", "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID",
            "physicalResultMetadataIds", "activePhysicalIdStatus", "MAX_PREVIEW_SAMPLES_PER_WINDOW = 12",
            "key_not_listed_in_this_result", "result_key_list_unavailable",
            "resultFocalLengthMm", "resultSensorFrameDurationNs", "frameWindowTriggerStates",
            "startedFrameNumbers", "partialFrameNumbers", "takeAuxiliaryFrameSample",
            "captureStartedTimestampNs", "partial_capture_result",
            "observerEnterMonotonicNs", "proceedStartMonotonicNs", "proceedReturnMonotonicNs",
        ):
            checks += 1
            if required_marker not in text:
                failures.append(f"metadata / bounded sampling marker missing: {required_marker}")
        checks += 1
        code_only = re.sub(r"/\*[\s\S]*?\*/", "", text)
        code_only = "\n".join(line.split("//", 1)[0] for line in code_only.splitlines())
        if len(re.findall(r"\bchain\.proceed\(\)", code_only)) != 1:
            failures.append("expected one chain.proceed() call site")
    if failures:
        print(f"FAIL: {len(failures)} issue(s), {checks} checks")
        for failure in failures:
            print(f" - {failure}")
        return 1
    print(f"PASS: {checks} exact-Dex/source contract checks")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
