# Downloads ffmpeg.exe, ffprobe.exe and yt-dlp.exe into tools\bin for local Windows builds.
# The packaged app can also install these from Settings when they are missing.
param(
    [string]$Dest = (Join-Path $PSScriptRoot '..\tools\bin'),
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$destPath = [System.IO.Path]::GetFullPath($Dest)
New-Item -ItemType Directory -Force -Path $destPath | Out-Null
$stage = Join-Path $env:LOCALAPPDATA 'Temp\opencode\ffmpeg-studio-setup'
New-Item -ItemType Directory -Force -Path $stage | Out-Null

function Get-RemoteFile {
    param([string]$Url, [string]$OutFile)
    & curl.exe -L --fail --retry 3 --retry-delay 2 -sS -o $OutFile $Url
    if ($LASTEXITCODE -ne 0) { throw "Download failed: $Url" }
}

$ffmpegExe = Join-Path $destPath 'ffmpeg.exe'
$ffprobeExe = Join-Path $destPath 'ffprobe.exe'
$ytDlpExe = Join-Path $destPath 'yt-dlp.exe'

if ($Force -or -not (Test-Path $ffmpegExe) -or -not (Test-Path $ffprobeExe)) {
    Write-Host 'Looking up the current FFmpeg essentials build...'
    $headers = @{ 'User-Agent' = 'FFmpegStudio-setup' }
    $release = Invoke-RestMethod -Uri 'https://api.github.com/repos/GyanD/codexffmpeg/releases/latest' -Headers $headers
    $asset = $release.assets | Where-Object { $_.name -like '*essentials_build.zip' } | Select-Object -First 1
    if (-not $asset) { throw 'No FFmpeg essentials zip asset was found in the latest release.' }
    $zip = Join-Path $stage $asset.name
    Write-Host "Downloading $($asset.name)..."
    Get-RemoteFile -Url $asset.browser_download_url -OutFile $zip

    Write-Host 'Extracting ffmpeg.exe and ffprobe.exe...'
    $archive = [System.IO.Compression.ZipFile]::OpenRead($zip)
    try {
        foreach ($entry in $archive.Entries) {
            $name = $entry.FullName.Replace('\', '/')
            $lower = $name.ToLowerInvariant()
            $target = $null
            if ($lower.EndsWith('/bin/ffmpeg.exe') -or $lower -eq 'ffmpeg.exe') { $target = $ffmpegExe }
            elseif ($lower.EndsWith('/bin/ffprobe.exe') -or $lower -eq 'ffprobe.exe') { $target = $ffprobeExe }
            if ($target) {
                [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $target, $true)
                Write-Host "  $([System.IO.Path]::GetFileName($target))"
            }
        }
    }
    finally {
        $archive.Dispose()
    }
    if (-not (Test-Path $ffmpegExe) -or -not (Test-Path $ffprobeExe)) {
        throw 'The FFmpeg archive did not contain ffmpeg.exe and ffprobe.exe.'
    }
}

if ($Force -or -not (Test-Path $ytDlpExe)) {
    Write-Host 'Downloading yt-dlp.exe...'
    Get-RemoteFile -Url 'https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe' -OutFile $ytDlpExe
}

Write-Host ''
Write-Host 'Installed tools:'
& $ffmpegExe -version | Select-Object -First 1
& $ffprobeExe -version | Select-Object -First 1
Write-Host "yt-dlp $(& $ytDlpExe --version)"
