# Builds what goes on the phones (the page, then the app), and keeps what is needed to read a crash of exactly this build later.
#
#   powershell -ExecutionPolicy Bypass -File tools\release.ps1 [-NoBuild]
#
# Ambiance-2.apk goes to Desktop\Ambient Light; the same file and its map to releases\<number> (not in git).
# The shrunk code names no lines: a crash says "CarWebHost.showPage(Unknown Source:71)". The map of that very build does:
#   %LOCALAPPDATA%\Android\Sdk\cmdline-tools\latest\bin\retrace.bat releases\<number>\mapping.txt crash.txt
param([switch]$NoBuild)

$ErrorActionPreference = "Stop"
$android = Join-Path $PSScriptRoot "..\web\android"
$out = Join-Path $android "app\build\outputs"
if (-not $NoBuild) {
  # the page first: the car's screen, the dash cam and the lists of moods and effects come from it
  $env:Path = "C:\Program Files\nodejs;$env:Path"
  Push-Location (Join-Path $PSScriptRoot "..\web")
  try { cmd /c "npm run android:sync" | Out-Null } finally { Pop-Location }
  if ($LASTEXITCODE -ne 0) { throw "The page could not be built." }
  $jdk = Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -Filter "jdk-21*" | Select-Object -First 1
  if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
  Push-Location $android
  try { & .\gradlew.bat assembleRelease --console=plain -q } finally { Pop-Location }
  if ($LASTEXITCODE -ne 0) { throw "The build failed." }
}
$about = Get-Content (Join-Path $out "apk\release\output-metadata.json") -Raw | ConvertFrom-Json
if ($about.applicationId -ne "com.ambiance.hycross") { throw "This is the test copy ($($about.applicationId)): build without -Pdesk." }
$number = $about.elements[0].versionCode
$keep = Join-Path $PSScriptRoot "..\releases\$number"
New-Item -ItemType Directory -Force $keep | Out-Null
$apk = Join-Path $out "apk\release\app-release.apk"
Copy-Item $apk (Join-Path $keep "Ambiance-2.apk") -Force
Copy-Item (Join-Path $out "mapping\release\mapping.txt") $keep -Force
$there = Join-Path ([Environment]::GetFolderPath("Desktop")) "Ambient Light\Ambiance-2.apk"
Copy-Item $apk $there -Force
Write-Host "$($about.elements[0].versionName), number ${number}: $there"
