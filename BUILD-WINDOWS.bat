@echo off
setlocal EnableExtensions
cd /d "%~dp0"

set "VERSION=0.5.6-material-container-delete-alert"
set "DEBUG_APK=%~dp0dist\SamsungSmoothZoom-v%VERSION%-debug.apk"
set "RELEASE_APK=%~dp0dist\SamsungSmoothZoom-v%VERSION%-release.apk"

echo ============================================================
echo Samsung Smooth Zoom v%VERSION% - Windows build
echo Gradle 9.8.1 / Android Gradle Plugin 9.4.1 / JDK 17+
echo ============================================================
echo.

where java >nul 2>nul
if errorlevel 1 (
  echo ERROR: Java was not found. Install JDK 17 or newer and configure JAVA_HOME/PATH.
  exit /b 10
)
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\check-java.ps1"
if errorlevel 1 exit /b 11

if not exist "%~dp0gradle\wrapper\gradle-wrapper.jar" (
  echo [1/5] Bootstrapping the official Gradle Wrapper JAR...
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\gradle-bootstrap.ps1"
  if errorlevel 1 goto :failed
) else (
  echo [1/5] Verifying existing official Gradle Wrapper JAR...
)
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\check-wrapper.ps1"
if errorlevel 1 goto :failed

if not exist "%~dp0dist" mkdir "%~dp0dist"
if exist "%DEBUG_APK%" del /Q "%DEBUG_APK%"
if exist "%RELEASE_APK%" del /Q "%RELEASE_APK%"

echo.
echo [2/5] Running unit tests and compiling Debug APK...
call "%~dp0gradlew.bat" :app:testDebugUnitTest :app:assembleDebug --no-configuration-cache --no-parallel
if errorlevel 1 goto :failed
if not exist "%~dp0app\build\outputs\apk\debug\app-debug.apk" goto :missing_debug
copy /Y "%~dp0app\build\outputs\apk\debug\app-debug.apk" "%DEBUG_APK%" >nul
if errorlevel 1 goto :failed

echo.
echo [3/5] Checking Release signing configuration...
if not exist "%~dp0signing.properties" (
  echo SKIP: signing.properties was not found. No unsigned Release APK will be published.
  echo See docs\RELEASE-SIGNING.md and signing.properties.example to configure a signed User APK.
  goto :debug_complete
)

echo [4/5] Building signed Release APK...
call "%~dp0gradlew.bat" :app:assembleRelease --no-configuration-cache --no-parallel
if errorlevel 1 goto :failed
if not exist "%~dp0app\build\outputs\apk\release\app-release.apk" goto :missing_release
copy /Y "%~dp0app\build\outputs\apk\release\app-release.apk" "%RELEASE_APK%" >nul
if errorlevel 1 goto :failed

echo.
echo [5/5] BUILD SUCCESS
echo Debug APK:   %DEBUG_APK%
echo Release APK: %RELEASE_APK%
echo.
echo NOTE: Debug and Release use different signing identities unless you explicitly configure the same key.
echo They cannot update each other while sharing the same applicationId. Export app config before switching signatures.
exit /b 0

:debug_complete
echo.
echo [5/5] DEBUG BUILD SUCCESS (Release skipped; signing not configured)
echo Debug APK: %DEBUG_APK%
echo.
exit /b 0

:missing_debug
echo ERROR: Gradle succeeded but the expected Debug APK was not found.
goto :failed

:missing_release
echo ERROR: Gradle succeeded but the expected Release APK was not found.
goto :failed

:failed
echo.
echo BUILD FAILED. Copy the FIRST Gradle error block, not only the final BUILD FAILED line.
exit /b 1
