# Installs the reusable Gradle build cache init script for the current user.
# Gradle applies it to every project, Android or otherwise, on this machine.
$ErrorActionPreference = 'Stop'

$source = Join-Path $PSScriptRoot '..\gradle\reusable-cache.init.gradle.kts' | Resolve-Path
$gradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE '.gradle' }
$initDir = Join-Path $gradleHome 'init.d'
$target = Join-Path $initDir 'reusable-cache.init.gradle.kts'

New-Item -ItemType Directory -Force -Path $initDir | Out-Null
Copy-Item -Path $source -Destination $target -Force

$cacheDir = Join-Path $gradleHome 'caches\reusable-build-cache'
New-Item -ItemType Directory -Force -Path $cacheDir | Out-Null

Write-Host "Installed reusable cache init script:"
Write-Host "  $target"
Write-Host "Shared cache directory:"
Write-Host "  $cacheDir"
Write-Host ""
Write-Host "Every project built from now on uses this cache. Projects can also set"
Write-Host "org.gradle.caching=true in their own gradle.properties; the init script"
Write-Host "enables build caching even when a project does not."
