param([switch]$Stage, [switch]$VerifyImage)

$ErrorActionPreference = 'Stop'
$version = (Get-Content -LiteralPath (Join-Path $PSScriptRoot '../desktop/src/main/resources/echo-desktop-version.txt') -Raw).Trim()
if ($version -cnotmatch '^(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,4})$') {
    throw 'Invalid desktop package version.'
}
if ([int]$Matches[1] -gt 255 -or [int]$Matches[2] -gt 255 -or [int]$Matches[3] -gt 65535) {
    throw 'Desktop package version exceeds Windows Installer limits.'
}
$package = if ($Stage) { 'EchoMusicStageLive' } else { 'EchoMusic' }
$image = "desktop/build/compose/binaries/main/app/$package"
if ($VerifyImage) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $versions = @(Get-ChildItem -LiteralPath "$image/app" -Filter '*.jar' -File | ForEach-Object {
        $archive = [System.IO.Compression.ZipFile]::OpenRead($_.FullName)
        try {
            $entry = $archive.GetEntry('echo-desktop-version.txt')
            if ($null -ne $entry) {
                $reader = [System.IO.StreamReader]::new($entry.Open())
                try { $reader.ReadToEnd().Trim() } finally { $reader.Dispose() }
            }
        } finally { $archive.Dispose() }
    })
    if ($versions.Count -ne 1 -or $versions[0] -cne $version) {
        throw 'Packaged desktop version is missing, ambiguous or different from the configured version.'
    }
    return
}
$output = 'desktop/build/compose/binaries/main/msi'

$asset = "EchoMusic-Windows-x64-$version.msi"
$source = "EchoMusic-source-$version.zip"
$metadata = [ordered]@{
    version = $version
    msi_path = "$output/$package-$version.msi"
    image_path = $image
    asset = $asset
    asset_path = "$output/$asset"
    source = $source
    source_path = "$output/$source"
}
$metadata.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" } |
    Add-Content -LiteralPath $env:GITHUB_OUTPUT -Encoding utf8
