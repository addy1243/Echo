Add-Type -AssemblyName System.Windows.Forms

$uiPath = Join-Path $PSScriptRoot 'stage-account-operator.ps1'
$uiSource = Get-Content -LiteralPath $uiPath -Raw
if ($uiSource.Contains('BackgroundWorker')) { throw 'UI must not use BackgroundWorker scriptblock callbacks.' }
if (-not $uiSource.Contains('System.Windows.Forms.Timer') -or -not $uiSource.Contains('Add_Tick')) {
    throw 'UI must poll its child process on the WinForms UI thread.'
}
if (-not $uiSource.Contains('StandardInput.WriteLine($value)')) { throw 'Email must travel through stdin.' }
if (-not $uiSource.Contains("--stdin'")) { throw 'Operator mode must not receive the email as an argument.' }

$form = New-Object System.Windows.Forms.Form
$timer = New-Object System.Windows.Forms.Timer
$timer.Interval = 20
$script:tickPassed = $false
$timer.Add_Tick({
    $script:tickPassed = $true
    $timer.Stop()
    $form.Close()
})
$form.Add_Shown({ $timer.Start() })
[System.Windows.Forms.Application]::Run($form)
$timer.Dispose()
$form.Dispose()
if (-not $script:tickPassed) { throw 'WinForms timer callback did not execute on its UI runspace.' }
Write-Output 'Operator UI source and WinForms timer callback: OK'
