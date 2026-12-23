param()

$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$PropertiesPath = Join-Path $ProjectRoot 'gradle\wrapper\gradle-wrapper.properties'
if (-not (Test-Path $PropertiesPath)) { throw "Missing Gradle properties: $PropertiesPath" }

$Properties = @{}
Get-Content $PropertiesPath | ForEach-Object {
    if ($_ -match '^([^#=]+)=(.*)$') { $Properties[$matches[1].Trim()] = $matches[2].Trim() }
}
$DistributionUrl = $Properties['distributionUrl'] -replace '\\:', ':'
if ($DistributionUrl -notmatch 'gradle-([0-9.]+)-bin\.zip$') { throw "Unsupported Gradle distribution URL: $DistributionUrl" }
$Version = $Matches[1]
$WrapperSha256 = '3b8a25775a69158b5ad2b1d17a80a88dc7b40a352a73eb27d06c612a7ce68e98'
$WrapperUrl = 'https://raw.githubusercontent.com/gradle/gradle/dcc5ee0ec88270575344e6afd490f96d96f84ab3/gradle/wrapper/gradle-wrapper.jar'
$WrapperDirectory = Join-Path $ProjectRoot 'gradle\wrapper'
$WrapperJar = Join-Path $WrapperDirectory 'gradle-wrapper.jar'
$TemporaryJar = "$WrapperJar.download"

New-Item -ItemType Directory -Force -Path $WrapperDirectory | Out-Null
Write-Host "Downloading checksum-pinned Gradle Wrapper JAR for $Version..." -ForegroundColor Cyan
Remove-Item $TemporaryJar -Force -ErrorAction SilentlyContinue
Invoke-WebRequest -Uri $WrapperUrl -OutFile $TemporaryJar -UseBasicParsing
$ActualSha = (Get-FileHash -Path $TemporaryJar -Algorithm SHA256).Hash.ToLowerInvariant()
if ($ActualSha -ne $WrapperSha256) {
    Remove-Item $TemporaryJar -Force -ErrorAction SilentlyContinue
    throw "Gradle Wrapper JAR checksum mismatch. Expected $WrapperSha256, received $ActualSha. Download rejected."
}
Move-Item -Path $TemporaryJar -Destination $WrapperJar -Force
Write-Host 'Pinned Gradle Wrapper JAR checksum verified.' -ForegroundColor Green
Write-Host 'The wrapper will download the pinned Gradle distribution once, verifying distributionSha256Sum.' -ForegroundColor Green
