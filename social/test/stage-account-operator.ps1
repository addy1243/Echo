Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing

$script:Operator = Join-Path $PSScriptRoot 'stage-account-operator.mjs'
$script:Node = (Get-Command node -ErrorAction Stop).Source

$form = New-Object System.Windows.Forms.Form
$form.Text = 'Echo Stage account check'
$form.Size = New-Object System.Drawing.Size(520, 245)
$form.StartPosition = 'CenterScreen'
$form.FormBorderStyle = 'FixedDialog'
$form.MaximizeBox = $false
$form.MinimizeBox = $false

$description = New-Object System.Windows.Forms.Label
$description.Location = New-Object System.Drawing.Point(18, 18)
$description.Size = New-Object System.Drawing.Size(470, 52)
$description.Text = 'Re-enter the same approved account email. This checks identity in the isolated Stage project. It does not change the account or Worker configuration.'
$form.Controls.Add($description)

$emailLabel = New-Object System.Windows.Forms.Label
$emailLabel.Location = New-Object System.Drawing.Point(18, 80)
$emailLabel.Size = New-Object System.Drawing.Size(460, 22)
$emailLabel.Text = 'Approved account email'
$form.Controls.Add($emailLabel)

$email = New-Object System.Windows.Forms.TextBox
$email.Location = New-Object System.Drawing.Point(18, 104)
$email.Size = New-Object System.Drawing.Size(470, 28)
$email.MaxLength = 320
$email.AutoCompleteMode = 'None'
$email.AutoCompleteSource = 'None'
$form.Controls.Add($email)

$check = New-Object System.Windows.Forms.Button
$check.Location = New-Object System.Drawing.Point(18, 145)
$check.Size = New-Object System.Drawing.Size(130, 32)
$check.Text = 'Check account'
$form.Controls.Add($check)

$status = New-Object System.Windows.Forms.Label
$status.Location = New-Object System.Drawing.Point(160, 151)
$status.Size = New-Object System.Drawing.Size(328, 48)
$status.Text = ''
$form.Controls.Add($status)

$script:ActiveProcess = $null
$script:StartedAt = $null
$timer = New-Object System.Windows.Forms.Timer
$timer.Interval = 150
$timer.Add_Tick({
    if ($null -eq $script:ActiveProcess) { return }
    if (-not $script:ActiveProcess.HasExited -and ((Get-Date) - $script:StartedAt).TotalSeconds -lt 35) { return }
    $timer.Stop()
    $successful = $false
    $safeStatus = 'FAIL_CONFIG'
    try {
        if (-not $script:ActiveProcess.HasExited) { $script:ActiveProcess.Kill() }
        else {
            $script:ActiveProcess.WaitForExit()
            $result = $script:ActiveProcess.StandardOutput.ReadToEnd()
            $successful = ($script:ActiveProcess.ExitCode -eq 0 -and $result -eq "OK`n")
            $candidate = $result.Trim()
            if ($script:ActiveProcess.ExitCode -eq 0 -and $successful) { $safeStatus = 'OK' }
            elseif ($candidate -in @('FAIL_AUTH', 'FAIL_TRANSPORT', 'FAIL_IDENTITY_STATE', 'FAIL_CONFIG')) { $safeStatus = $candidate }
            $result = $null
        }
    } catch { $successful = $false }
    finally {
        $script:ActiveProcess.Dispose()
        $script:ActiveProcess = $null
        $script:StartedAt = $null
        $check.Enabled = $true
    }
    switch ($safeStatus) {
        'OK' { $status.Text = 'The account passed the Stage identity checks.' }
        'FAIL_AUTH' { $status.Text = 'Google Cloud rejected account-check authorization. Refresh gcloud login and confirm access.' }
        'FAIL_TRANSPORT' { $status.Text = 'Identity lookup is unavailable. Check network access and retry.' }
        'FAIL_IDENTITY_STATE' { $status.Text = 'The account did not meet the isolated Stage identity requirements.' }
        default { $status.Text = 'Operator setup or email input is invalid. Check the Stage project configuration.' }
    }
})
$check.Add_Click({
    if ([string]::IsNullOrWhiteSpace($email.Text)) {
        $status.Text = 'Enter the approved account email.'
        return
    }
    $value = $email.Text
    $email.Clear()
    $check.Enabled = $false
    $status.Text = 'Checking…'
    try {
        $proc = New-Object System.Diagnostics.Process
        $proc.StartInfo = New-Object System.Diagnostics.ProcessStartInfo
        $proc.StartInfo.FileName = $script:Node
        $proc.StartInfo.Arguments = '"' + $script:Operator + '" --stdin'
        $proc.StartInfo.UseShellExecute = $false
        $proc.StartInfo.CreateNoWindow = $true
        $proc.StartInfo.RedirectStandardInput = $true
        $proc.StartInfo.RedirectStandardOutput = $true
        $proc.StartInfo.RedirectStandardError = $true
        if (-not $proc.Start()) { throw 'operator_start_failed' }
        $proc.BeginErrorReadLine() # Drain and discard child diagnostics.
        $proc.StandardInput.WriteLine($value)
        $proc.StandardInput.Close()
        $script:ActiveProcess = $proc
        $script:StartedAt = Get-Date
        $timer.Start()
    } catch {
        if ($null -ne $script:ActiveProcess) { $script:ActiveProcess.Dispose(); $script:ActiveProcess = $null }
        $check.Enabled = $true
        $status.Text = 'Operator setup could not start. Check Node and the Stage operator files.'
    } finally { $value = $null }
})

[void]$form.ShowDialog()
$timer.Stop()
if ($null -ne $script:ActiveProcess) {
    try { if (-not $script:ActiveProcess.HasExited) { $script:ActiveProcess.Kill() } } catch { }
    $script:ActiveProcess.Dispose()
}
$timer.Dispose()
$form.Dispose()
