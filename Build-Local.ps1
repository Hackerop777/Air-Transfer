# Run from this checkout. No machine-level changes.
param(
    [string]$Tools = (Join-Path (Split-Path (Split-Path $PSScriptRoot)) 'tools'),
    [switch]$Lint
)
$ErrorActionPreference = 'Stop'
$cache = Join-Path (Split-Path $PSScriptRoot) '.tooling'
$paths = @{
    JAVA_HOME = Join-Path $Tools 'jdk-17.0.2'
    ANDROID_HOME = Join-Path $Tools 'android-sdk'
    GRADLE_USER_HOME = Join-Path $cache 'gradle'
    ANDROID_USER_HOME = Join-Path $cache 'android'
    ANDROID_AVD_HOME = Join-Path $cache 'avd'
    TEMP = Join-Path $cache 'tmp'
    TMP = Join-Path $cache 'tmp'
    JAVA_TOOL_OPTIONS = ('-Duser.home="' + $cache + '"')
}
$gradle = Join-Path $Tools 'gradle-8.9\bin\gradle.bat'
foreach ($path in @($gradle, $paths.JAVA_HOME, $paths.ANDROID_HOME)) {
    if (!(Test-Path -LiteralPath $path)) { throw "Tool missing at $path" }
}
$prior = @{}
Push-Location $PSScriptRoot
try {
    foreach ($key in $paths.Keys) {
        $prior[$key] = [Environment]::GetEnvironmentVariable($key)
        [Environment]::SetEnvironmentVariable($key, $paths[$key])
    }
    New-Item -ItemType Directory -Force $paths.TEMP,$paths.ANDROID_USER_HOME | Out-Null
    $tasks = @('testDebugUnitTest', 'assembleDebug')
    if ($Lint) { $tasks += 'lintDebug' }
    & $gradle --max-workers=3 '-Pkotlin.compiler.execution.strategy=in-process' @tasks
    if ($LASTEXITCODE -ne 0) { throw "Gradle exited with $LASTEXITCODE" }
} finally {
    foreach ($key in $prior.Keys) { [Environment]::SetEnvironmentVariable($key, $prior[$key]) }
    Pop-Location
}
