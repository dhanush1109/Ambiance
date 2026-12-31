# Keeps a copy of what Ambiance has saved on a phone (looks, settings, habits, songs), and puts it back.
#
# Version 2 takes over everything that version 1 has saved. Save it all the same before version 2 goes on a phone for the
# first time: it is what somebody has made over months.
#
#   powershell -ExecutionPolicy Bypass -File tools\phone-backup.ps1 [-Serial id]              saves, and prints the file
#   powershell -ExecutionPolicy Bypass -File tools\phone-backup.ps1 -Restore <file> [-Serial id]
#
# Android opens an app's own files only for a debug build, which version 1 on the phones is and version 2's release is not.
# To go back to version 1 none of this is needed: build it anew and install it over version 2 (docs/VERSION-2.md). -Restore
# is for a phone that has lost everything: install version 1, open it once, then -Restore.
param([string]$Restore = "", [string]$Serial = "", [string]$Folder = "")

$ErrorActionPreference = "Stop"
$pkg = "com.ambiance.hycross"
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
$ids = @((& $adb devices) | Select-String "\tdevice$" | ForEach-Object { ($_ -split "\t")[0] })
if (-not $Serial) {
  if ($ids.Count -ne 1) { throw "Connect exactly one phone with USB debugging on (found $($ids.Count)), or pass -Serial." }
  $Serial = $ids[0]
}
function Phone { ((& $adb -s $Serial shell ($args -join " ")) -join "`n").Trim() }

if ((Phone "run-as $pkg id") -notmatch "uid=") { throw "Android does not open Ambiance's files on this phone: it is not installed, or it is a release build." }
$there = "/data/local/tmp/ambiance-backup.tar"

if (-not $Restore) {
  if (-not $Folder) { $Folder = Join-Path ([Environment]::GetFolderPath("Desktop")) "Ambient Light\Phone backups" }
  New-Item -ItemType Directory -Force $Folder | Out-Null
  $model = (Phone "getprop ro.product.model") -replace "[^\w-]", "-"
  $file = Join-Path $Folder "$model $(Get-Date -Format 'yyyy-MM-dd HH-mm').tar"
  # through a file on the phone: PowerShell would spoil the bytes on their way
  Phone "rm -f $there; run-as $pkg sh -c 'tar -cf - shared_prefs databases files 2>/dev/null' > $there" | Out-Null
  & $adb -s $Serial pull $there $file | Out-Null
  Phone "rm -f $there" | Out-Null
  $names = @(& (Join-Path $env:SystemRoot "System32\tar.exe") -tf $file) # not another tar on the path
  if (-not ($names -match "shared_prefs/.+\.xml")) { throw "Nothing was saved: $file has no settings in it." }
  Write-Host "Saved $($names.Count) files, $([int]((Get-Item $file).Length / 1KB)) KB: $file"
} else {
  $file = (Resolve-Path $Restore).Path
  Phone "am force-stop $pkg" | Out-Null
  & $adb -s $Serial push $file $there | Out-Null
  Phone "chmod 644 $there; cat $there | run-as $pkg tar -xf -; rm -f $there" | Out-Null
  Write-Host "Put back. Open Ambiance: $((Phone "run-as $pkg ls shared_prefs") -split '\s+' | Measure-Object | ForEach-Object Count) files of settings are there."
}
