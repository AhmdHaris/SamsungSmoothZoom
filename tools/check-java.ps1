$ErrorActionPreference = 'Stop'
$versionLines = & java -version 2>&1
if ($LASTEXITCODE -ne 0 -or -not $versionLines) {
    Write-Error 'Unable to execute java -version. Install JDK 17+ and configure PATH.'
    exit 1
}
$versionText = ($versionLines | Select-Object -First 1).ToString()
if ($versionText -match '"(?<major>\d+)(?:\.(?<minor>\d+))?') {
    $major = [int]$Matches['major']
    if ($major -eq 1 -and $Matches['minor']) { $major = [int]$Matches['minor'] }
    if ($major -lt 17) {
        Write-Error "JDK 17+ required. Detected: $versionText"
        exit 1
    }
    Write-Host "Java version verified: $versionText" -ForegroundColor Green
    exit 0
}
Write-Error "Unable to parse java -version output: $versionText"
exit 1
