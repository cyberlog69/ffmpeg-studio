param(
    [Parameter(Mandatory = $true)][string]$OutputPath,
    [string]$Title = 'FFmpeg Studio',
    # Optional window resize in physical pixels before capturing. Omit to keep the current size.
    [int]$Width = 0,
    [int]$Height = 0,
    [int]$X = 20,
    [int]$Y = 20
)

# Captures a live FFmpeg Studio window with PrintWindow so the screenshot works even when
# another window overlaps it. The process opts into per-monitor DPI awareness before any
# System.Drawing or WinForms call loads: once either assembly initializes, Windows locks
# the process into virtualized coordinates and every capture comes back scaled down and cropped.
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class StudioCapture {
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left; public int Top; public int Right; public int Bottom; }
    [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr value);
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hWnd, out RECT rect);
    [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr hWnd, IntPtr hdcBlt, uint flags);
    [DllImport("user32.dll")] public static extern bool MoveWindow(IntPtr hWnd, int x, int y, int width, int height, bool repaint);
}
"@
if (-not [StudioCapture]::SetProcessDpiAwarenessContext([IntPtr](-4))) {
    Write-Error "Could not enable per-monitor DPI awareness; refusing to save a scaled capture."
    exit 1
}
Add-Type -AssemblyName System.Drawing

$app = Get-Process -ErrorAction SilentlyContinue |
    Where-Object { $_.MainWindowTitle -like "*$Title*" -and $_.MainWindowHandle -ne 0 } |
    Select-Object -First 1
if (-not $app) {
    Write-Error "No window title matching '$Title' was found."
    exit 1
}

$handle = $app.MainWindowHandle
if ($Width -gt 0 -and $Height -gt 0) {
    [StudioCapture]::MoveWindow($handle, $X, $Y, $Width, $Height, $true) | Out-Null
    Start-Sleep -Milliseconds 1400
}

$rect = New-Object StudioCapture+RECT
[StudioCapture]::GetWindowRect($handle, [ref]$rect) | Out-Null
$w = $rect.Right - $rect.Left
$h = $rect.Bottom - $rect.Top
if ($w -le 0 -or $h -le 0) {
    Write-Error "The window has no visible size."
    exit 1
}

$bitmap = New-Object System.Drawing.Bitmap($w, $h)
$graphics = [System.Drawing.Graphics]::FromImage($bitmap)
$hdc = $graphics.GetHdc()
$ok = [StudioCapture]::PrintWindow($handle, $hdc, 2)
$graphics.ReleaseHdc($hdc)
if (-not $ok) {
    Write-Error "PrintWindow failed for '$($app.MainWindowTitle)'."
    exit 1
}
$dir = Split-Path -Parent $OutputPath
if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
$resolved = if ([System.IO.Path]::IsPathRooted($OutputPath)) { $OutputPath } else { Join-Path (Get-Location).Path $OutputPath }
$bitmap.Save($resolved, [System.Drawing.Imaging.ImageFormat]::Png)
$graphics.Dispose()
$bitmap.Dispose()
Write-Output "Captured '$($app.MainWindowTitle)' ${w}x${h} to $resolved"
