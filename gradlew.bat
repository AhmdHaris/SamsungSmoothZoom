@echo off
setlocal EnableExtensions
set "APP_HOME=%~dp0"
set "WRAPPER_JAR=%APP_HOME%gradle\wrapper\gradle-wrapper.jar"

where java >nul 2>nul
if errorlevel 1 (
  echo ERROR: Java was not found. Install JDK 17 or newer and configure PATH.
  exit /b 10
)

if not exist "%WRAPPER_JAR%" (
  echo Gradle Wrapper JAR missing. Bootstrapping official JAR...
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%APP_HOME%tools\gradle-bootstrap.ps1"
  if errorlevel 1 exit /b 11
)

powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%APP_HOME%tools\check-wrapper.ps1"
if errorlevel 1 exit /b 12

java -classpath "%WRAPPER_JAR%" org.gradle.wrapper.GradleWrapperMain %*
exit /b %ERRORLEVEL%
