param([string]$Jdk = $env:JAVA_HOME, [string]$Sdk = $env:ANDROID_HOME)
$ErrorActionPreference = 'Stop'
if (!$Jdk) { $Jdk = 'C:\Program Files\RedHat\jdk-17.0.12_windows-x64_bin\jdk-17.0.12' }
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (!(Test-Path (Join-Path $Jdk 'bin\javac.exe'))) { throw 'Pass -Jdk pointing to JDK 17.' }
if (!(Test-Path (Join-Path $Sdk 'platforms\android-36\android.jar'))) { throw 'Install Android SDK Platform 36 or pass -Sdk.' }
$oldJava = $env:JAVA_HOME
$oldSdk = $env:ANDROID_HOME
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $env:JAVA_HOME = $Jdk
    $env:ANDROID_HOME = $Sdk
    & .\gradlew.bat '-PusbDiagnosticPackage=true' ':app:clean' ':app:assembleDebug'
    if ($LASTEXITCODE) { throw "Gradle failed: $LASTEXITCODE" }
    Get-Item 'app\build\outputs\apk\debug\app-debug.apk'
} finally {
    Pop-Location
    $env:JAVA_HOME = $oldJava
    $env:ANDROID_HOME = $oldSdk
}
