# Cobalmoon Client - "now playing" reader for Windows (SPDX-License-Identifier: GPL-3.0-or-later).
# Reads the media session Windows shows in its volume flyout (Spotify, browsers, Apple Music, etc.)
# through the Global System Media Transport Controls and prints one JSON line per second on stdout.
# It only reads: it never controls playback, opens connections or writes files.
# Exits by itself when Minecraft closes: Cobalmoon puts "$parentPid = <its process id>" before this script.
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Add-Type -AssemblyName System.Runtime.WindowsRuntime
Add-Type -AssemblyName System.Drawing

$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]
function Await($op, [Type]$type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($op))
    if (-not $task.Wait(3000)) { throw 'timeout' }
    $task.Result
}

$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType = WindowsRuntime]
$manager = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])

if (-not (Get-Variable parentPid -ErrorAction SilentlyContinue)) { $parentPid = 0 }
function ParentGone { $parentPid -gt 0 -and -not (Get-Process -Id $parentPid -ErrorAction SilentlyContinue) }

$lastKey = $null
while ($true) {
    if (ParentGone) { exit 0 }
    $out = @{ ok = $false }
    try {
        $session = $manager.GetCurrentSession()
        if ($session) {
            $props = Await ($session.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
            $time = $session.GetTimelineProperties()
            $info = $session.GetPlaybackInfo()
            $key = "$($props.Title)|$($props.Artist)|$($props.AlbumTitle)"
            $out = @{
                ok      = $true
                app     = $session.SourceAppUserModelId
                title   = [string]$props.Title
                artist  = [string]$props.Artist
                album   = [string]$props.AlbumTitle
                pos     = [long]$time.Position.TotalMilliseconds
                dur     = [long]($time.EndTime - $time.StartTime).TotalMilliseconds
                updated = [long]$time.LastUpdatedTime.ToUnixTimeMilliseconds()
                playing = ($info.PlaybackStatus -eq 'Playing')
                key     = $key
            }
            if ($key -ne $lastKey) {
                $lastKey = $key
                $out.cover = ''
                if ($props.Thumbnail) {
                    try {
                        $stream = Await ($props.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
                        $net = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($stream)
                        $img = [System.Drawing.Image]::FromStream($net)
                        # Square crop from the centre, 96x96, re-encoded as PNG (Minecraft only reads PNG).
                        $side = [Math]::Min($img.Width, $img.Height)
                        $bmp = New-Object System.Drawing.Bitmap 96, 96
                        $g = [System.Drawing.Graphics]::FromImage($bmp)
                        $g.InterpolationMode = 'HighQualityBicubic'
                        $src = New-Object System.Drawing.Rectangle ([int](($img.Width - $side) / 2)), ([int](($img.Height - $side) / 2)), $side, $side
                        $g.DrawImage($img, (New-Object System.Drawing.Rectangle 0, 0, 96, 96), $src, 'Pixel')
                        $ms = New-Object System.IO.MemoryStream
                        $bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
                        $out.cover = [Convert]::ToBase64String($ms.ToArray())
                        $g.Dispose(); $bmp.Dispose(); $img.Dispose(); $net.Dispose()
                    } catch { }
                }
            }
        } else {
            $lastKey = $null
        }
    } catch {
        $out = @{ ok = $false; error = $_.Exception.Message }
    }
    [Console]::Out.WriteLine(($out | ConvertTo-Json -Compress))
    [Console]::Out.Flush()
    Start-Sleep -Milliseconds 1000
}
