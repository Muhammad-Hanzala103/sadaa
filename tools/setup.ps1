# Downloads the source of Opus, checks it and unpacks it into engine/vendor/opus.
$ErrorActionPreference = 'Stop'
$version = '1.6.1'
$sha256 = '6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1'
$vendor = Join-Path $PSScriptRoot '..\engine\vendor'
if (Test-Path (Join-Path $vendor 'opus\CMakeLists.txt')) { 'Opus is already there.'; return }
New-Item -ItemType Directory -Force $vendor | Out-Null
$archive = Join-Path $vendor "opus-$version.tar.gz"
Invoke-WebRequest "https://downloads.xiph.org/releases/opus/opus-$version.tar.gz" -OutFile $archive
if ((Get-FileHash $archive -Algorithm SHA256).Hash -ne $sha256) {
    Remove-Item $archive
    throw 'The download is not the expected file.'
}
tar.exe -xzf $archive -C $vendor
if ($LASTEXITCODE) { throw 'Unpacking failed.' }
Rename-Item (Join-Path $vendor "opus-$version") 'opus'
Remove-Item $archive
"Opus $version is ready."
