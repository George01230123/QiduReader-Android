param([string]$DebugKeystore = "")
$ErrorActionPreference = "Stop"
if (-not $env:JAVA_HOME) { throw "Set JAVA_HOME to JDK 17 or newer." }
if (-not (Test-Path "$PSScriptRoot\local.properties") -and -not $env:ANDROID_HOME -and -not $env:ANDROID_SDK_ROOT) {
    throw "Set ANDROID_HOME or open this project in Android Studio to configure the SDK."
}
if (-not (Test-Path "$PSScriptRoot\local.properties")) {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    Set-Content -Encoding ascii "$PSScriptRoot\local.properties" "sdk.dir=$($sdk.Replace('\','/'))"
}
Push-Location $PSScriptRoot
try {
    $gradleArgs = @("test", "assembleDebug")
    if ($DebugKeystore) {
        $key = (Resolve-Path $DebugKeystore).Path
        $gradleArgs += "-PqiduDebugKey=$key"
    }
    & "$PSScriptRoot\gradlew.bat" @gradleArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE." }
    Copy-Item "build\outputs\apk\debug\QiduReader-debug.apk" "QiduReader-debug.apk" -Force
} finally { Pop-Location }
