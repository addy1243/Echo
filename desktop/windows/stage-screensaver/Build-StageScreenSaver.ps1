[CmdletBinding()]
param(
    [string]$AppImage,
    [string]$OutputDirectory
)

$ErrorActionPreference = 'Stop'
$desktop = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
if (!$AppImage) { $AppImage = Join-Path $desktop 'build\compose\binaries\main\app\EchoMusic' }
if (!$OutputDirectory) { $OutputDirectory = Join-Path $desktop 'build\stage-screen-saver' }

$image = (Resolve-Path -LiteralPath $AppImage).ProviderPath
$output = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
if ((Test-Path -LiteralPath $output) -or
    $output.StartsWith($image.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Choose a new output directory outside the source EchoMusic app image.'
}

$originalLauncher = Join-Path $image 'EchoMusic.exe'
$originalConfig = Join-Path $image 'app\EchoMusic.cfg'
$runtime = Join-Path $image 'runtime\bin\server\jvm.dll'
if (!(Test-Path -LiteralPath $originalLauncher -PathType Leaf) -or
    !(Test-Path -LiteralPath $originalConfig -PathType Leaf) -or
    !(Test-Path -LiteralPath $runtime -PathType Leaf)) {
    throw 'Build the Windows EchoMusic app image first with :desktop:createDistributable.'
}
$config = [IO.File]::ReadAllText($originalConfig)
if ($config -notmatch '(?m)^app\.mainclass=dev\.echo\.desktop\.MainKt\r?$' -or
    $config -notmatch '(?m)^\[JavaOptions\]\r?$' -or
    $config -match '(?m)^java-options=-Decho\.staging') {
    throw 'The source is not the expected EchoMusic desktop app image.'
}
$compiler = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
if (!(Test-Path -LiteralPath $compiler -PathType Leaf)) {
    throw 'The Windows .NET Framework 4.x x64 C# compiler is required.'
}

New-Item -ItemType Directory -Path (Split-Path -Parent $output) -Force | Out-Null
Copy-Item -LiteralPath $image -Destination $output -Recurse
$stageConfig = Join-Path $output 'app\EchoMusicStage.cfg'
Rename-Item -LiteralPath (Join-Path $output 'EchoMusic.exe') -NewName 'EchoMusicStage.exe'
Rename-Item -LiteralPath (Join-Path $output 'app\EchoMusic.cfg') -NewName 'EchoMusicStage.cfg'
$config = [regex]::Replace($config, '(?m)^\[JavaOptions\](\r?\n)', '[JavaOptions]$1java-options=-Decho.staging=true$1')
[IO.File]::WriteAllText($stageConfig, $config)

$saver = Join-Path $output 'EchoMusicStage.scr'
$source = Join-Path $PSScriptRoot 'StageScreenSaver.cs'
& $compiler /nologo /target:winexe /platform:x64 /optimize+ /warnaserror+ "/out:$saver" /reference:System.Drawing.dll /reference:System.Windows.Forms.dll $source
if ($LASTEXITCODE -ne 0) { throw "Screen saver compilation failed ($LASTEXITCODE)." }
Get-Item -LiteralPath $saver
