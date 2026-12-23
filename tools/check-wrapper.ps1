$ErrorActionPreference = 'Stop'
$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$WrapperJar = Join-Path $ProjectRoot 'gradle\wrapper\gradle-wrapper.jar'
$Expected = '3b8a25775a69158b5ad2b1d17a80a88dc7b40a352a73eb27d06c612a7ce68e98'
if (-not (Test-Path -LiteralPath $WrapperJar)) {
    Write-Error "Gradle Wrapper JAR is missing: $WrapperJar"
    exit 1
}
$Actual = (Get-FileHash -LiteralPath $WrapperJar -Algorithm SHA256).Hash.ToLowerInvariant()
if ($Actual -ne $Expected) {
    Write-Error "Gradle Wrapper JAR checksum mismatch. Expected $Expected, received $Actual."
    exit 2
}
Write-Host 'Gradle Wrapper JAR checksum verified.' -ForegroundColor Green
exit 0
