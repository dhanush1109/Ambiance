# shrink.ps1 <in.mp4> <out.mp4> [Mbit/s]: Windows' own video converter, H.264, the size and speed of the original
param([string]$In, [string]$Out, [double]$Mbit = 6, [int]$Width = 540, [int]$Height = 1200, [int]$Fps = 60)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Storage.StorageFile, Windows.Storage, ContentType = WindowsRuntime]
$null = [Windows.Media.Transcoding.MediaTranscoder, Windows.Media.Transcoding, ContentType = WindowsRuntime]
$null = [Windows.Media.MediaProperties.MediaEncodingProfile, Windows.Media.MediaProperties, ContentType = WindowsRuntime]
$ext = [System.WindowsRuntimeSystemExtensions].GetMethods()
$op = ($ext | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
$act = ($ext | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncActionWithProgress`1' })[0]
function Await($o, $t) { $k = $op.MakeGenericMethod($t).Invoke($null, @($o)); $k.Wait(-1) | Out-Null; $k.Result }
$src = Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($In)) ([Windows.Storage.StorageFile])
$dir = Await ([Windows.Storage.StorageFolder]::GetFolderFromPathAsync((Split-Path $Out))) ([Windows.Storage.StorageFolder])
$dst = Await ($dir.CreateFileAsync((Split-Path $Out -Leaf), [Windows.Storage.CreationCollisionOption]::ReplaceExisting)) ([Windows.Storage.StorageFile])
$p = [Windows.Media.MediaProperties.MediaEncodingProfile]::CreateMp4([Windows.Media.MediaProperties.VideoEncodingQuality]::HD1080p)
$p.Audio = $null
$p.Video.Width = $Width; $p.Video.Height = $Height; $p.Video.Bitrate = [uint32]($Mbit * 1000000)
$p.Video.FrameRate.Numerator = $Fps; $p.Video.FrameRate.Denominator = 1
$m = New-Object Windows.Media.Transcoding.MediaTranscoder
$r = Await ($m.PrepareFileTranscodeAsync($src, $dst, $p)) ([Windows.Media.Transcoding.PrepareTranscodeResult])
if (-not $r.CanTranscode) { throw "cannot: $($r.FailureReason)" }
$k = $act.MakeGenericMethod([double]).Invoke($null, @($r.TranscodeAsync())); $k.Wait(-1) | Out-Null
"{0:N1} MB" -f ((Get-Item $Out).Length / 1MB)
