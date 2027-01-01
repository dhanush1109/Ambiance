# Installs Ambiance so that Android Auto shows it in a real car.
#
# WHY NOT JUST "adb install"
# --------------------------
# Android Auto shows a car-screen app in a real car only if the phone's own installer
# installed it with Google Play named as its source. A plain USB install is recorded as
# "shell", and Android Auto hides the app without a word (CAR.VALIDATOR: "Package DENIED").
# "Unknown sources" does not cover this kind of app, and the Desktop Head Unit skips the
# check, so everything looks fine there. So this asks the phone's installer to do it.
#
# Android 17 ignores this script (the installer drops the name when the shell asks): there, use
# Ambiance itself, Settings > Show Ambiance in the car.
#
# Use it for EVERY update: any other install changes the record, and the car loses the app.
#
#   powershell -ExecutionPolicy Bypass -File tools\install-for-car.ps1 [-Apk file] [-Serial id]
param([string]$Apk = "", [string]$Serial = "", [int]$WaitSeconds = 300)

$ErrorActionPreference = "Stop"
$pkg = "com.ambiance.hycross"
$play = "com.android.vending"
if (-not $Apk) { $Apk = Join-Path ([Environment]::GetFolderPath("Desktop")) "Ambient Light\Ambiance-2.apk" } # where tools\release.ps1 puts it
$Apk = (Resolve-Path $Apk).Path

$ids = @((adb devices) | Select-String "\tdevice$" | ForEach-Object { ($_ -split "\t")[0] })
if (-not $Serial) {
  if ($ids.Count -ne 1) { throw "Connect exactly one phone with USB debugging on (found $($ids.Count)), or pass -Serial." }
  $Serial = $ids[0]
}
function Phone { (& adb -s $Serial shell ($args -join " ")) -join "`n" }
function Get-Field($name) { if ((Phone "dumpsys package $pkg") -match "$name=(\S+)") { $Matches[1] } else { "" } }

$was = if ((Phone "dumpsys package $pkg") -match "lastUpdateTime=([^\r\n]+)") { $Matches[1] } else { "" }

# The phone's installer reads the app from the phone's own Downloads
$name = "Ambiance-car-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".apk"
& adb -s $Serial push $Apk "/sdcard/Download/$name" | Out-Null
Phone "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/$name" | Out-Null
$id = ""
for ($i = 0; $i -lt 20 -and -not $id; $i++) {
  if ((Phone "content query --uri content://media/external/file --projection _id --where `"_display_name=\'$name\'`"") -match "_id=(\d+)") { $id = $Matches[1] }
  else { Start-Sleep -Milliseconds 500 }
}
if (-not $id) { throw "The phone did not list $name in its Downloads." }

$start = Phone ("am start -a android.intent.action.INSTALL_PACKAGE -t application/vnd.android.package-archive" +
  " -d content://media/external/file/$id --grant-read-uri-permission" +
  " --es android.intent.extra.INSTALLER_PACKAGE_NAME $play --ez android.intent.extra.NOT_UNKNOWN_SOURCE true" +
  " --es android.intent.extra.REFERRER_NAME android-app://$play")
if ($start -match "Error|Exception") { throw $start }
Write-Host "On the phone now: tap Update (or Install). If Google Play Protect asks, tap Scan app, then Install."

$done = $false
for ($i = 0; $i -lt $WaitSeconds -and -not $done; $i++) {
  Start-Sleep -Seconds 1
  $now = if ((Phone "dumpsys package $pkg") -match "lastUpdateTime=([^\r\n]+)") { $Matches[1] } else { "" }
  $done = $now -and $now -ne $was
}
Phone "rm -f /sdcard/Download/$name" | Out-Null
if ($done) { Phone "cmd package compile -m speed -f $pkg" | Out-Null } # it starts and moves at its best at once
if (-not $done) { throw "Nothing was installed in $WaitSeconds seconds." }

$by = Get-Field "installerPackageName"
$via = Get-Field "initiatingPackageName"
Write-Host "Installed by: $by, through: $via"
if ($by -eq $play -and $via -like "*packageinstaller") {
  Write-Host "OK: Android Auto can show Ambiance in the car."
} else {
  Write-Host "NOT OK: this phone did not keep the record. Open Ambiance > Settings > Show Ambiance in the car (Android 17)."
  exit 1
}
