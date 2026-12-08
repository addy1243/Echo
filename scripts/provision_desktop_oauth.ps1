param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('Provision', 'VerifyImage')]
    [string]$Mode,
    [string]$ImagePath
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

# Read the installed-app public client configuration without printing its contents.
function Read-EmbeddedDesktopClient([string]$Directory) {
    $matches = [System.Collections.Generic.List[string]]::new()
    foreach ($jar in Get-ChildItem -LiteralPath $Directory -Filter '*.jar' -Recurse -File) {
        $archive = [System.IO.Compression.ZipFile]::OpenRead($jar.FullName)
        try {
            $entry = $archive.GetEntry('echo-desktop-oauth-client')
            if ($null -ne $entry) {
                $reader = [System.IO.StreamReader]::new($entry.Open(), [System.Text.Encoding]::UTF8)
                try { $matches.Add($reader.ReadToEnd()) } finally { $reader.Dispose() }
            }
        } finally { $archive.Dispose() }
    }
    if ($matches.Count -ne 1) { throw 'Expected exactly one embedded desktop OAuth client resource.' }
    $parts = $matches[0].Split("`n", 2)
    if ($parts.Count -ne 2 -or $parts[0] -cnotmatch '^886330954520-[A-Za-z0-9_-]{1,128}\.apps\.googleusercontent\.com$' -or
        $parts[1] -cnotmatch '^[A-Za-z0-9_-]{1,4096}$') {
        throw 'Embedded desktop OAuth client configuration has an invalid format.'
    }
    return @{ ClientId = $parts[0]; ClientValue = $parts[1] }
}

if ($Mode -eq 'VerifyImage') {
    if (-not $ImagePath -or -not $env:ECHO_DESKTOP_GOOGLE_CLIENT_ID -or -not $env:ECHO_DESKTOP_GOOGLE_CLIENT_SECRET) {
        throw 'Image path and provisioned desktop client configuration are required.'
    }
    $actual = Read-EmbeddedDesktopClient $ImagePath
    if ($actual.ClientId -cne $env:ECHO_DESKTOP_GOOGLE_CLIENT_ID -or $actual.ClientValue -cne $env:ECHO_DESKTOP_GOOGLE_CLIENT_SECRET) {
        throw 'Packaged desktop OAuth client does not match the provisioned configuration.'
    }
    Write-Host 'Packaged desktop OAuth client configuration matched.'
    exit 0
}

if (-not $env:GITHUB_ENV) { throw 'Provisioning requires a GitHub Actions environment.' }
$temporary = Join-Path $env:RUNNER_TEMP ('echo-prior-' + [Guid]::NewGuid().ToString('N'))
New-Item -Path $temporary -ItemType Directory | Out-Null
try {
    $msi = Join-Path $temporary 'prior.msi'
    $extract = Join-Path $temporary 'extracted'
    New-Item -Path $extract -ItemType Directory | Out-Null
    $url = 'https://github.com/addy1243/Echo/releases/download/v0.2.9.1/EchoMusic-Windows-x64-0.2.10.msi'
    Invoke-WebRequest -Uri $url -OutFile $msi
    $actualHash = (Get-FileHash -LiteralPath $msi -Algorithm SHA256).Hash
    if ($actualHash -cne '6EF650DEF3201CFC47FE0589B7C72F1E3BF67DDE85EF73C17F3AEF6B62B769DC') {
        throw 'Prior published MSI checksum mismatch.'
    }
    # Administrative extraction expands files into an isolated temporary directory; it does not install Echo.
    $process = Start-Process -FilePath msiexec.exe -ArgumentList @('/a', ('"' + $msi + '"'), '/qn', ('TARGETDIR="' + $extract + '"')) -Wait -PassThru
    if ($process.ExitCode -ne 0) { throw "Prior MSI extraction failed (exit $($process.ExitCode))." }
    $client = Read-EmbeddedDesktopClient $extract
    Write-Host "::add-mask::$($client.ClientId)"
    Write-Host "::add-mask::$($client.ClientValue)"
    $environmentLines = "ECHO_DESKTOP_GOOGLE_CLIENT_ID=$($client.ClientId)`nECHO_DESKTOP_GOOGLE_CLIENT_SECRET=$($client.ClientValue)`n"
    [System.IO.File]::AppendAllText($env:GITHUB_ENV, $environmentLines, [System.Text.UTF8Encoding]::new($false))
    Write-Host 'Provisioned the desktop OAuth client from the verified prior published MSI.'
} finally {
    Remove-Item -LiteralPath $temporary -Recurse -Force -ErrorAction SilentlyContinue
}
