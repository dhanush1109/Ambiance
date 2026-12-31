# One command for the whole picture: build, render, clean, compose, write out/.
param(
  [Parameter(Mandatory=$true)][string]$Blender,
  [string]$Name = 'final',
  [int]$Passes = 4,
  [int]$Width = 1080,
  [int]$Height = 2340,
  [int]$Threads = 6,
  [string]$Out,
  [switch]$More
)
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$work = Join-Path (Split-Path -Parent $here) 'work'
New-Item -ItemType Directory -Force $work | Out-Null
Add-Type -AssemblyName System.Windows.Forms
Add-Type -Name Power -Namespace Win -MemberDefinition '[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint f);'

function Invoke-Blender([string]$script, [string]$rest) {
  $log = Join-Path $work "$Name.$script.log"
  $line = "-b --factory-startup -P `"$here\$script.py`" -- --name $Name --threads $Threads $rest"
  $p = Start-Process -FilePath $Blender -ArgumentList $line -PassThru -NoNewWindow -RedirectStandardOutput $log -RedirectStandardError "$log.err"
  $null = $p.Handle
  $p.PriorityClass = 'BelowNormal'
  # keeps the computer from idling into standby while this runs, on mains power only
  while (-not $p.HasExited) {
    $mains = [System.Windows.Forms.SystemInformation]::PowerStatus.PowerLineStatus -eq 'Online'
    [void][Win.Power]::SetThreadExecutionState($(if ($mains) { [uint32]2147483649 } else { [uint32]2147483648 }))
    Start-Sleep -Milliseconds 700
  }
  [void][Win.Power]::SetThreadExecutionState([uint32]2147483648)
  Select-String -Path $log -Pattern '^CAMERA|^FACES|^BUILD|^PASS|^RENDER|^DENOISE|Traceback|File "' | ForEach-Object { $_.Line }
  if (-not (Select-String -Path $log -Pattern '^RENDER|^DENOISE' -Quiet)) { throw "$script.py did not finish, see $log" }
}

$render = "--w $Width --h $Height --passes $Passes --spp 8"
if ($More) { $render += ' --more' }
Invoke-Blender 'render' $render
Invoke-Blender 'denoise' ''
$compose = @((Join-Path $here 'compose.py'), '--name', $Name, '--publish', '--looks', '0,1,2,3,4,5,6')
if ($Out) { $compose += @('--out', $Out) }
python @compose
if ($LASTEXITCODE) { throw 'compose.py failed' }
