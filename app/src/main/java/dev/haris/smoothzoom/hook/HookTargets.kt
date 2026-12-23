package dev.haris.smoothzoom.hook

/**
 * Target declarations for the Samsung Camera DEX supplied for this project.
 * These names are version-bound to the inspected camera APK. Registration is still
 * checked at runtime because ROM ports can alter class loading and packaging.
 */
internal object HookTargets {
    const val ZOOM_PRESENTER = "com.sec.android.app.camera.layer.keyscreen.zoom.ZoomPresenter"
    const val CAMERA_ID = "com.sec.android.app.camera.interfaces.CameraId"
    const val ZOOM_VIEW = "com.sec.android.app.camera.layer.keyscreen.zoom.ZoomView"
    const val ZOOM_CONDITION_CHECKER = "com.sec.android.app.camera.layer.keyscreen.zoom.ZoomConditionChecker"
    const val ZOOM_CURVE_DATA = "com.sec.android.app.camera.layer.keyscreen.zoom.data.ZoomCurveData"
    const val ZOOM_CONTROLLER = "com.sec.android.app.camera.engine.ZoomController"
    const val VIDEO_ZOOM_CONTROLLER = "com.sec.android.app.camera.shootingmode.video.VideoZoomController"
    const val MAKER_CONNECTION_INFO = "com.sec.android.app.camera.engine.core.request.MakerConnectionInfo"
    const val CONNECT_MAKER_REQUEST = "com.sec.android.app.camera.engine.core.request.ConnectMakerRequest"
    const val CAMERA_ID_CONTROLLER = "com.sec.android.app.camera.engine.CustomMultiCameraIdController"
    const val RUNNING_PHYSICAL_ID_CALLBACK = "com.sec.android.app.camera.engine.core.callback.RunningPhysicalCameraIdInfoCallback"
    const val CAPABILITY_IMPL = "com.sec.android.app.camera.engine.core.CapabilityImpl"
    const val COMMON_ENGINE = "com.sec.android.app.camera.engine.CommonEngine"
    const val MAKER_SETTING_APPLIER = "com.sec.android.app.camera.engine.MakerSettingApplier"
    const val APPLY_SETTINGS_REQUEST = "com.sec.android.app.camera.engine.core.request.ApplySettingsRequest"
    const val MAKER_BASE = "com.samsung.android.camera.core2.maker.MakerBase"
    const val REPEATING_PREVIEW = "com.samsung.android.camera.core2.device.CamDeviceRepeatingStatePreview"
    const val REPEATING_RECORD = "com.samsung.android.camera.core2.device.CamDeviceRepeatingStateRecord"
    const val CAM_DEVICE_IMPL = "com.samsung.android.camera.core2.device.CamDeviceImpl"
    const val SEM_CAPTURE_REQUEST = "com.samsung.android.camera.core2.local.vendorkey.SemCaptureRequest"
    const val CAM_DEVICE_REQUEST_OPTIONS = "com.samsung.android.camera.core2.CamDeviceRequestOptions"
    const val PROCESS_REQUEST_SEQUENCE = "com.samsung.android.camera.core2.processor.request.ProcessRequestImpl\$Sequence"
    const val PREVIEW_ANIMATION_VIEW = "com.sec.android.app.camera.layer.previewanimation.PreviewAnimationLayerView"
    const val PREVIEW_ANIMATION_PRESENTER = "com.sec.android.app.camera.layer.previewanimation.PreviewAnimationLayerPresenter"
    const val PREVIEW_SURFACE_MANAGER = "com.sec.android.app.camera.preview.PreviewSurfaceManager"
    const val PREVIEW_SURFACE_HOLDER_CALLBACK = "com.sec.android.app.camera.preview.PreviewSurfaceManager\$2"
    const val PREVIEW_TEXTURE_LISTENER = "com.sec.android.app.camera.preview.PreviewSurfaceManager\$3"
    const val PREVIEW_ANIMATION_TYPE = "com.sec.android.app.camera.interfaces.PreviewAnimationLayerManager\$PreviewAnimationType"
    const val PREVIEW_SNAPSHOT_LISTENER = "com.sec.android.app.camera.interfaces.PreviewAnimationLayerManager\$PreviewSnapshotEventListener"

    const val CAPTURE_REQUEST_KEY = "android.hardware.camera2.CaptureRequest\$Key"
    const val REQUEST_ID = "com.sec.android.app.camera.engine.interfaces.RequestId"
    const val MAKER_SETTINGS_UPDATER = "com.sec.android.app.camera.engine.interfaces.InternalEngine\$MakerPublicSettingsUpdater"
    const val ENGINE_MAKER_SETTINGS = "com.sec.android.app.camera.engine.interfaces.Engine\$MakerSettings"

    data class Target(
        val id: String,
        val className: String,
        val methodName: String,
        val parameterTypeNames: List<String>,
        val onlyApplySettingsRequest: Boolean = false
    )

    val all: List<Target> = listOf(
        // v0.2 UI and controller hooks.
        Target("capability.smooth", CAPABILITY_IMPL, "isSmoothZoomSupported", emptyList()),
        Target("zoom.condition.smooth.supported", ZOOM_CONDITION_CHECKER, "isSmoothZoomSupported", emptyList()),
        Target("presenter.transition.request", ZOOM_PRESENTER, "onStartZoomTransitionRequested", listOf("int")),
        Target("presenter.zoom.value", ZOOM_PRESENTER, "onZoomValueChangeRequested", listOf("int")),

        // Auto Lens Switching policy path verified in Camera 16.0.00.74 DEX.
        // PrepareMakerRequest and PrepareVideoMakerRequest read CameraSettings.Key.AUTO_LENS_SWITCHING
        // and pass the resulting boolean to MakerConnectionInfo.enableAutoFallBack(boolean).
        // This method updates only the vendor policy's 0x2 bit; this hook observes after the update.
        Target("lens.auto.policy.configure", MAKER_CONNECTION_INFO, "enableAutoFallBack", listOf("boolean")),
        // ConnectMakerRequest reads this exact object and assigns it to DeviceConfiguration.p
        // immediately before MakerInterface.connectCamDevice(...). Observe the hand-off.
        Target("maker.connection.parameters.snapshot", MAKER_CONNECTION_INFO, "getParameters", emptyList()),
        // ConnectMakerRequest uses this exact private method before MakerInterface.connectCamDevice(...).
        // It reports Samsung's CameraId request, not a guaranteed physical sensor ID.
        Target("maker.connect.camera.id", CONNECT_MAKER_REQUEST, "connectCamDevice", listOf(CAMERA_ID)),

        // Physical-ID path verified in the supplied Camera 16.0.00.74 + Core2 DEX.
        // MakerBase reads SemCaptureResult.E0/F0, stores the running physical/sub-physical ID,
        // and dispatches the main ID through RunningPhysicalCameraIdInfoCallback.
        Target(
            "maker.physical.id.update",
            MAKER_BASE,
            "setRunningPhysicalId",
            listOf("com.samsung.android.camera.core2.CamCapability", "android.hardware.camera2.CaptureResult")
        ),
        // Capture-time physical-ID selection. DynamicShotInfo.e/f can override the running ID;
        // otherwise MakerBase falls back to the currently reported running physical ID.
        Target(
            "maker.capture.physical.id",
            MAKER_BASE,
            "setCapturePhysicalId",
            listOf("com.samsung.android.camera.core2.container.DynamicShotInfo", "com.samsung.android.camera.core2.CamCapability")
        ),
        Target(
            "maker.capture.sub.physical.id",
            MAKER_BASE,
            "setCaptureSubPhysicalId",
            listOf("com.samsung.android.camera.core2.container.DynamicShotInfo")
        ),
        Target("maker.running.physical.callback.enable", RUNNING_PHYSICAL_ID_CALLBACK, "enable", listOf("boolean")),
        Target(
            "maker.running.physical.callback",
            RUNNING_PHYSICAL_ID_CALLBACK,
            "onRunningPhysicalIdChanged",
            listOf("java.lang.Long", "java.lang.String", "com.samsung.android.camera.core2.CamDevice")
        ),
        // This controller maps Samsung's integer lens slot to CameraId and back.
        // Its outputs remain logical CameraId values, not physical sensor IDs.
        Target("lens.camera.id.by.lens", CAMERA_ID_CONTROLLER, "getCameraIdByLens", listOf("int")),
        Target("lens.by.camera.id", CAMERA_ID_CONTROLLER, "getLensByCameraId", listOf(CAMERA_ID)),

        // Physical lens-switch / preview-transition observer targets verified in ZoomPresenter DEX.
        // These hooks are read-only and are not used to override Samsung's native animation.
        Target("lens.switch.request", ZOOM_PRESENTER, "onSwitchLensRequested", listOf("int")),
        Target("lens.change.request", ZOOM_PRESENTER, "onLensChange", listOf(CAMERA_ID, "int")),
        Target("lens.seamless.animation.start", ZOOM_PRESENTER, "startSeamlessZoomAnimation", listOf(CAMERA_ID, "int")),
        Target("lens.seamless.animation.end", ZOOM_PRESENTER, "onSeamlessAnimationEnd", emptyList()),
        Target("lens.preview.start.completed", ZOOM_PRESENTER, "onStartPreviewCompleted", emptyList()),
        Target("lens.physical.camera.id", ZOOM_PRESENTER, "onPhysicalCameraIdChanged", listOf("java.lang.String")),
        Target("lens.general.type.changed", ZOOM_PRESENTER, "onGeneralLensTypeChanged", listOf("int")),
        Target("lens.seamless.zoom.value", ZOOM_PRESENTER, "updateSeamlessZoomValue", listOf("int", "int")),

        // Concrete PreviewAnimationLayerManager implementation, verified in the supplied DEX.
        // The request hook observes the selected enum; start/hide hooks observe native animator state.
        Target("preview.animation.request", PREVIEW_ANIMATION_VIEW, "requestPreviewAnimation", listOf(PREVIEW_ANIMATION_TYPE, PREVIEW_SNAPSHOT_LISTENER, "android.graphics.Rect")),
        Target("preview.animation.presenter.request", PREVIEW_ANIMATION_PRESENTER, "onPreviewAnimationRequested", listOf(PREVIEW_ANIMATION_TYPE)),
        Target("preview.animation.presenter.snapshot", PREVIEW_ANIMATION_PRESENTER, "onPreviewSnapShotTaken", listOf("android.graphics.Bitmap", PREVIEW_ANIMATION_TYPE)),
        Target("preview.animation.start", PREVIEW_ANIMATION_VIEW, "startPreviewAnimation", listOf("android.graphics.Bitmap", "android.graphics.Rect")),
        Target("preview.animation.seamless.start", PREVIEW_ANIMATION_VIEW, "startSeamlessLensChangingAnimation", emptyList()),
        Target("preview.animation.hide", PREVIEW_ANIMATION_VIEW, "hidePreviewAnimation", listOf("android.graphics.Rect")),
        Target("preview.animation.seamless.hide", PREVIEW_ANIMATION_VIEW, "hideSeamlessLensChangingAnimation", emptyList()),
        Target("preview.animation.cancel", PREVIEW_ANIMATION_VIEW, "cancelPreviewAnimation", emptyList()),
        Target("preview.animation.snapshot.error", PREVIEW_ANIMATION_VIEW, "onPreviewSnapShotError", emptyList()),

        // PreviewSurfaceManager's primary non-DeX path uses SurfaceView + SurfaceHolder.Callback.
        // The $3 TextureView listener is an alternate backend; its update callback is sampled.
        Target("preview.surface.created", PREVIEW_SURFACE_HOLDER_CALLBACK, "surfaceCreated", listOf("android.view.SurfaceHolder")),
        Target("preview.surface.changed", PREVIEW_SURFACE_HOLDER_CALLBACK, "surfaceChanged", listOf("android.view.SurfaceHolder", "int", "int", "int")),
        Target("preview.surface.destroyed", PREVIEW_SURFACE_HOLDER_CALLBACK, "surfaceDestroyed", listOf("android.view.SurfaceHolder")),
        Target("preview.surface.current", PREVIEW_SURFACE_MANAGER, "getCurrentPreviewSurface", listOf(CAMERA_ID)),
        Target("preview.texture.available", PREVIEW_TEXTURE_LISTENER, "onSurfaceTextureAvailable", listOf("android.graphics.SurfaceTexture", "int", "int")),
        Target("preview.texture.size.changed", PREVIEW_TEXTURE_LISTENER, "onSurfaceTextureSizeChanged", listOf("android.graphics.SurfaceTexture", "int", "int")),
        Target("preview.texture.destroyed", PREVIEW_TEXTURE_LISTENER, "onSurfaceTextureDestroyed", listOf("android.graphics.SurfaceTexture")),
        Target("preview.texture.updated", PREVIEW_TEXTURE_LISTENER, "onSurfaceTextureUpdated", listOf("android.graphics.SurfaceTexture")),

        // Exact Samsung native zoom-curve acquisition and dispatch path.
        // v0.4.0 may replace only the returned ArrayList after the original method runs,
        // and only under a verified ZoomView transition context with explicit user opt-in.
        Target("view.transition.start", ZOOM_VIEW, "startZoomTransition", listOf("int", "int")),
        Target("view.smooth.available", ZOOM_VIEW, "isSmoothZoomAvailable", listOf("java.util.ArrayList")),
        Target("view.curve.data.list", ZOOM_CURVE_DATA, "getZoomCurveDataList", listOf("int", "int")),
        Target("view.curve.animation.start", ZOOM_VIEW, "startSmoothZoomTransitionAnimation", listOf("java.util.ArrayList")),
        Target(
            "view.curve.schedule.sample",
            ZOOM_VIEW,
            "handleSmoothZoomTransitionData",
            listOf("long", "java.util.ArrayList", "C2.w", "int")
        ),
        Target(
            "view.curve.callback.execute",
            ZOOM_VIEW,
            "lambda\$handleSmoothZoomTransitionData\$18",
            listOf("long", "java.util.ArrayList", "int")
        ),
        Target("view.curve.animation.start.state", ZOOM_VIEW, "handleZoomTransitionAnimationStart", emptyList()),
        Target("view.curve.animation.end", ZOOM_VIEW, "handleZoomTransitionAnimationEnd", emptyList()),
        Target("view.curve.animation.cancel", ZOOM_VIEW, "cancelZoomTransitionAnimation", emptyList()),
        Target("view.curve.simple.animation.start", ZOOM_VIEW, "startSimpleZoomTransitionAnimation", listOf("int", "int")),
        Target("view.curve.zoom.direct.set", ZOOM_VIEW, "setZoomValue", listOf("int")),
        Target("view.curve.handler.create", ZOOM_VIEW, "makeZoomCurveHandler", emptyList()),
        Target("view.curve.handler.stop", ZOOM_VIEW, "stopZoomCurveHandler", emptyList()),
        Target("view.curve.view.clear", ZOOM_VIEW, "clear", emptyList()),
        Target("controller.target.ratio", ZOOM_CONTROLLER, "setTargetZoomRatio", listOf("float")),
        Target("controller.zoom.level", ZOOM_CONTROLLER, "setZoomLevel", listOf("int")),
        // Exact private synthetic lambda that applies zoom values into MakerSettings.
        // The first int is camera facing; the second int is the zoom level (1000 = 1.0x).
        Target("controller.zoom.level.maker.update", ZOOM_CONTROLLER, "lambda\$setZoomLevel\$3", listOf("int", "int", ENGINE_MAKER_SETTINGS)),

        // Video mode state: helps explain Photo -> Video initial zoom and retained values.
        Target("video.initial.back.zoom", VIDEO_ZOOM_CONTROLLER, "getInitialBackZoomValue", listOf("float")),
        Target("video.initial.front.zoom", VIDEO_ZOOM_CONTROLLER, "getInitialFrontZoomValue", emptyList()),
        Target("video.zoom.value.changed", VIDEO_ZOOM_CONTROLLER, "handleZoomValueChanged", listOf("int", "int")),
        Target("video.zoom.value.saved", VIDEO_ZOOM_CONTROLLER, "updateZoomValueWhileRecording", emptyList()),
        Target("video.zoom.value.reset", VIDEO_ZOOM_CONTROLLER, "resetZoomValueWhileRecording", emptyList()),

        // Samsung engine submission and request execution pipeline.
        Target("engine.common.apply.key", COMMON_ENGINE, "applySettings", listOf(CAPTURE_REQUEST_KEY, "java.lang.Object")),
        Target("engine.common.apply.updater", COMMON_ENGINE, "applySettings", listOf(MAKER_SETTINGS_UPDATER)),
        Target("engine.common.add.request", COMMON_ENGINE, "addRequest", listOf(REQUEST_ID, "java.lang.Object"), onlyApplySettingsRequest = true),
        Target("engine.maker.apply.key", MAKER_SETTING_APPLIER, "applySettings", listOf(CAPTURE_REQUEST_KEY, "java.lang.Object")),
        Target("engine.maker.apply.updater", MAKER_SETTING_APPLIER, "applySettings", listOf(MAKER_SETTINGS_UPDATER)),
        Target("engine.apply.request.execute", APPLY_SETTINGS_REQUEST, "execute", emptyList()),

        // Camera2/Core2 boundary. Preview and recording use distinct repeating-state classes.
        Target("maker.base.apply.settings", MAKER_BASE, "applySettings", emptyList()),
        Target("device.preview.apply.settings", REPEATING_PREVIEW, "applySettings", emptyList()),
        Target("device.record.apply.settings", REPEATING_RECORD, "applySettings", emptyList()),

        // Core2 current repeating-state dispatch and direct Camera2 repeating-burst submission.
        // CamDeviceImpl.c() dispatches to the active repeating state's applySettings().
        // s0() and t0() both call CameraCaptureSession.setRepeatingBurst() for Preview/Record.
        Target("device.repeating.state.dispatch", CAM_DEVICE_IMPL, "c", emptyList()),
        Target(
            "device.preview.camera2.submit",
            CAM_DEVICE_IMPL,
            "s0",
            listOf(
                "com.samsung.android.camera.core2.CamDeviceRepeatingRequestCnt",
                "com.samsung.android.camera.core2.CamDevice\$PreviewStateCallback",
                "boolean"
            )
        ),
        Target(
            "device.record.camera2.submit",
            CAM_DEVICE_IMPL,
            "t0",
            listOf(
                "com.samsung.android.camera.core2.CamDeviceRepeatingRequestCnt",
                "com.samsung.android.camera.core2.CamDevice\$RecordStateCallback",
                "boolean"
            )
        ),

        // Final zoom/crop payload path verified in Samsung Camera 16.0.00.74 Core2 DEX.
        // MakerBase.setPublicSetting distributes values into Preview/Picture/(Record) builder maps.
        // SemCaptureRequest.e selects map entries by logical camera ID; d() writes Builder.set
        // and setPhysicalCameraKey. Both observers are read-only and filter to zoom/crop keys.
        Target(
            "maker.public.setting",
            MAKER_BASE,
            "setPublicSetting",
            listOf(CAPTURE_REQUEST_KEY, "java.lang.Object")
        ),
        Target(
            "core2.capture.request.map.apply",
            SEM_CAPTURE_REQUEST,
            "e",
            listOf("java.util.Map", "java.lang.String", CAPTURE_REQUEST_KEY, "java.lang.Object")
        ),
        Target(
            "core2.capture.request.builder.set",
            SEM_CAPTURE_REQUEST,
            "d",
            listOf("android.hardware.camera2.CaptureRequest\$Builder", "java.util.Set", CAPTURE_REQUEST_KEY, "java.lang.Object")
        ),

        // Still-capture submission. P is single picture; O is multi-picture; N associates a
        // ProcessRequestImpl.Sequence with request options. These hooks inspect immutable option
        // payloads before Core2 accepts them; they do not submit, cancel, or alter a capture.
        Target(
            "device.picture.capture.submit",
            CAM_DEVICE_IMPL,
            "P",
            listOf(CAM_DEVICE_REQUEST_OPTIONS)
        ),
        Target(
            "device.multi.picture.submit",
            CAM_DEVICE_IMPL,
            "O",
            listOf("java.util.List")
        ),
        Target(
            "device.multi.picture.sequence.submit",
            CAM_DEVICE_IMPL,
            "N",
            listOf(PROCESS_REQUEST_SEQUENCE, "java.util.List")
        )
    )
}
