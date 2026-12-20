[CmdletBinding()]
param(
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $repo

function Resolve-Executable {
    param(
        [string]$Name,
        [string]$Fallback
    )
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    if ($Fallback -and (Test-Path -LiteralPath $Fallback)) { return $Fallback }
    return $null
}

$jdkBin = $null
if ($env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin'
    if (Test-Path -LiteralPath (Join-Path $candidate 'java.exe')) { $jdkBin = $candidate }
}
if (-not $jdkBin -and (Test-Path -LiteralPath 'D:\tools\jdk-25.0.5+8\bin\java.exe')) {
    $jdkBin = 'D:\tools\jdk-25.0.5+8\bin'
}
if ($jdkBin) { $env:Path = "$jdkBin;$env:Path" }
if (-not (Resolve-Executable -Name 'java.exe')) {
    throw 'java.exe not found. Set JAVA_HOME or install the JDK first.'
}

$git = Resolve-Executable -Name 'git.exe' -Fallback 'D:\Program Files\Git\cmd\git.exe'
if (-not $git) { throw 'git.exe not found.' }
$trackedDirty = & $git status --porcelain --untracked-files=no
if ($trackedDirty) {
    throw 'Working tree has uncommitted tracked changes. Commit before archiving APKs.'
}
$shortSha = (& $git rev-parse --short=7 HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or -not $shortSha) { throw 'Failed to resolve git HEAD.' }

$gradleProperties = Get-Content -Raw -LiteralPath (Join-Path $repo 'gradle.properties')
$versionMatch = [regex]::Match($gradleProperties, '(?m)^flymeFreeformVersionName=(.+)$')
if (-not $versionMatch.Success) { throw 'flymeFreeformVersionName not found in gradle.properties.' }
$versionName = $versionMatch.Groups[1].Value.Trim()

$keystoreProperties = Join-Path $repo 'keystore.properties'
if (-not (Test-Path -LiteralPath $keystoreProperties)) {
    throw 'keystore.properties not found; Release APK would be unsigned.'
}

$sdkRoot = $env:ANDROID_HOME
if (-not $sdkRoot) { $sdkRoot = $env:ANDROID_SDK_ROOT }
if (-not $sdkRoot) { $sdkRoot = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$buildToolsRoot = Join-Path $sdkRoot 'build-tools'
if (-not (Test-Path -LiteralPath $buildToolsRoot)) {
    throw "Android build-tools not found under $buildToolsRoot"
}
$buildTools = Get-ChildItem -LiteralPath $buildToolsRoot -Directory |
    Sort-Object { [version]$_.Name } -Descending |
    Select-Object -First 1
$apksigner = Join-Path $buildTools.FullName 'apksigner.bat'
if (-not (Test-Path -LiteralPath $apksigner)) {
    throw "apksigner.bat not found under $($buildTools.FullName)"
}

$gradleArgs = @('--console=plain')
if (-not $SkipTests) { $gradleArgs += 'testDebugUnitTest' }
$gradleArgs += @('assembleDebug', 'assembleRelease')
Write-Host "Building $versionName ($shortSha)..."
& (Join-Path $repo 'gradlew.bat') @gradleArgs
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE." }

$debugApk = Join-Path $repo "app\build\outputs\apk\debug\FlymeFreeform-$versionName-Debug.apk"
$releaseApk = Join-Path $repo "app\build\outputs\apk\release\FlymeFreeform-$versionName-Release.apk"
if (-not (Test-Path -LiteralPath $debugApk)) { throw "Debug APK missing: $debugApk" }
if (-not (Test-Path -LiteralPath $releaseApk)) { throw "Release APK missing: $releaseApk" }

Write-Host 'Verifying APK signatures...'
& $apksigner verify --print-certs $releaseApk
if ($LASTEXITCODE -ne 0) { throw 'Release APK signature verification failed.' }
& $apksigner verify --print-certs $debugApk
if ($LASTEXITCODE -ne 0) { throw 'Debug APK signature verification failed.' }

$outDir = Join-Path $repo 'apk_releases'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$testDest = Join-Path $outDir "FlymeFreeform-$versionName-Test-$shortSha.apk"
$releaseDest = Join-Path $outDir "FlymeFreeform-$versionName-Release-$shortSha.apk"
Copy-Item -LiteralPath $debugApk -Destination $testDest -Force
Copy-Item -LiteralPath $releaseApk -Destination $releaseDest -Force
$now = Get-Date
(Get-Item -LiteralPath $testDest).LastWriteTime = $now
(Get-Item -LiteralPath $releaseDest).LastWriteTime = $now

# 稳定版（Release）永久保留；测试版（Test）只保留最新 5 个。
$testFiles = Get-ChildItem -LiteralPath $outDir -File -Filter 'FlymeFreeform-*-Test-*.apk' |
    Sort-Object LastWriteTime -Descending
$removed = @()
foreach ($old in ($testFiles | Select-Object -Skip 5)) {
    Remove-Item -LiteralPath $old.FullName -Force
    $oldSig = "$($old.FullName).idsig"
    if (Test-Path -LiteralPath $oldSig) { Remove-Item -LiteralPath $oldSig -Force }
    $removed += $old.Name
}
$keptTests = Get-ChildItem -LiteralPath $outDir -File -Filter 'FlymeFreeform-*-Test-*.apk'

Write-Host ''
Write-Host 'Archive complete:'
foreach ($file in @($releaseDest, $testDest)) {
    $item = Get-Item -LiteralPath $file
    $hash = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
    Write-Host ("  {0}  ({1:N0} bytes)  SHA256={2}" -f $item.Name, $item.Length, $hash)
}
Write-Host ("  Release retained: all; Test retained: {0}/5" -f $keptTests.Count)
if ($removed.Count -gt 0) {
    Write-Host "  Removed old Test APKs: $($removed -join ', ')"
}