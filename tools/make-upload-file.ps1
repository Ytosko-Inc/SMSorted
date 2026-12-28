# Makes the signed file that Google Play accepts. Run it yourself: only you should know the key's password.
#   powershell -ExecutionPolicy Bypass -File tools\make-upload-file.ps1
param(
    [string]$Key = "$HOME\keys\smsorted-upload.jks",
    [string]$Name = "upload",
    [string]$Out = "$HOME\Desktop"
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
function Stop-If($message) { if ($LASTEXITCODE -ne 0) { Write-Host $message -ForegroundColor Red; exit 1 } }

$java = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin" } else { Split-Path (Get-Command keytool).Source }

if (-not (Test-Path $Key)) {
    Write-Host "Step 1 of 3: making your upload key at $Key"
    Write-Host "Choose a strong password and keep it in your password manager. Keep a second copy of the key file too."
    New-Item -ItemType Directory -Force (Split-Path $Key) | Out-Null
    & "$java\keytool.exe" -genkeypair -v -keystore $Key -storetype PKCS12 -alias $Name -keyalg RSA -keysize 4096 -validity 10000
    Stop-If 'The key was not made.'
} else { Write-Host "Step 1 of 3: using your key at $Key" }

Write-Host 'Step 2 of 3: building the app and checking that it has no internet permission'
Push-Location $root
try { & .\gradlew.bat :app:checkNoInternet :app:bundleRelease --console=plain -q; Stop-If 'The app could not be built.' } finally { Pop-Location }

$version = (Select-String -Path "$root\app\build.gradle.kts" -Pattern 'versionName = "(.+)"').Matches[0].Groups[1].Value
$file = Join-Path $Out "SMSorted-$version.aab"
Write-Host 'Step 3 of 3: signing. Type the password of your key.'
& "$java\jarsigner.exe" -keystore $Key -digestalg SHA-256 -sigalg SHA256withRSA -signedjar $file "$root\app\build\outputs\bundle\release\app-release.aab" $Name
Stop-If 'The file was not signed.'
& "$java\jarsigner.exe" -verify $file | Out-Null
Stop-If 'The signature could not be checked.'
Write-Host "Ready to upload: $file" -ForegroundColor Green
