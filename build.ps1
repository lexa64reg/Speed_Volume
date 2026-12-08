param([switch]$Setup, [switch]$SkipChecks)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
if ($Setup -or !(Test-Path -LiteralPath '.tools\gradle-8.13\bin\gradle.bat')) {
    python tools/bootstrap_android.py
    if ($LASTEXITCODE -ne 0) { throw 'Android build setup failed' }
}
$environmentNames = @('JAVA_HOME', 'ANDROID_HOME', 'ANDROID_USER_HOME', 'GRADLE_USER_HOME', 'GRADLE_OPTS', 'PATH')
$previousEnvironment = @{}
foreach ($name in $environmentNames) { $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
try {
    $env:JAVA_HOME = Join-Path $PSScriptRoot '.tools\jdk'
    $env:ANDROID_HOME = Join-Path $PSScriptRoot '.tools\android-sdk'
    $env:ANDROID_USER_HOME = Join-Path $PSScriptRoot '.tools\android-home'
    $env:GRADLE_USER_HOME = Join-Path $PSScriptRoot '.tools\gradle-home'
    $env:GRADLE_OPTS = '-Duser.home="' + (Join-Path $PSScriptRoot '.tools\user-home') + '"'
    $env:PATH = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:PATH
    $tasks = @('assembleDebug')
    if (!$SkipChecks) { $tasks += @('testDebugUnitTest', 'lintDebug') }
    if (!(Test-Path -LiteralPath 'gradle\wrapper\gradle-wrapper.jar')) { $tasks += 'wrapper' }
    & '.tools\gradle-8.13\bin\gradle.bat' @tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Android build/checks failed' }
} finally {
    foreach ($name in $environmentNames) { [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process') }
}
New-Item -ItemType Directory -Force -Path 'dist' | Out-Null
$metadata = Get-Content -LiteralPath 'app\build\outputs\apk\debug\output-metadata.json' -Raw | ConvertFrom-Json
$apkName = 'SpeedVolume-' + $metadata.elements[0].versionName + '.apk'
Copy-Item -LiteralPath 'app\build\outputs\apk\debug\app-debug.apk' -Destination (Join-Path 'dist' $apkName) -Force
Write-Output ('APK: dist\' + $apkName)
