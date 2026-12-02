param(
    [string]$Jdk = 'C:\Program Files\RedHat\jdk-17.0.12_windows-x64_bin\jdk-17.0.12',
    [string]$Sdk = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
    [string]$CommandLineToolsZip
)
$ErrorActionPreference = 'Stop'
if (!(Test-Path (Join-Path $Jdk 'bin\javac.exe'))) { throw 'Pass -Jdk pointing to JDK 17.' }
$manager = Join-Path $Sdk 'cmdline-tools\latest\bin\sdkmanager.bat'
if (!(Test-Path $manager)) {
    if (!$CommandLineToolsZip) {
        $CommandLineToolsZip = Join-Path $env:TEMP 'openhc-sdk-tools-11076708.zip'
        & curl.exe -fL --retry 2 -C - -o $CommandLineToolsZip 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip'
        if ($LASTEXITCODE) { throw 'Download interrupted. Rerun to resume, or pass -CommandLineToolsZip.' }
    }
    $stage = Join-Path $Sdk ('cmdline-tools\install-' + [guid]::NewGuid().ToString('N'))
    Expand-Archive -LiteralPath $CommandLineToolsZip -DestinationPath $stage
    $dest = Join-Path $Sdk 'cmdline-tools\latest'
    if (Test-Path $dest) { throw "Refusing to overwrite $dest" }
    Copy-Item -LiteralPath (Join-Path $stage 'cmdline-tools') -Destination $dest -Recurse
}
$oldJava = $env:JAVA_HOME
try {
    $env:JAVA_HOME = $Jdk
    & $manager "--sdk_root=$Sdk" 'platforms;android-36' 'build-tools;35.0.0' 'platform-tools'
    if ($LASTEXITCODE -or !(Test-Path "$Sdk\platforms\android-36\android.jar") -or !(Test-Path "$Sdk\build-tools\35.0.0\aapt2.exe")) { throw 'Android SDK installation incomplete.' }
} finally {
    $env:JAVA_HOME = $oldJava
}
