# Pannello di docqa: accende e spegne tutto, mostra lo stato e l'indirizzo per collegarsi da fuori.
# Si apre con un doppio clic su docqa.cmd. Con -Snapshot salva un'immagine della finestra ed esce (per le prove).
param([string]$Snapshot)

. (Join-Path $PSScriptRoot 'docqa-services.ps1')

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type -Namespace Docqa -Name Power -MemberDefinition @'
[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint flags);
'@
$KeepAwake = [uint32]2147483649   # ES_CONTINUOUS e ES_SYSTEM_REQUIRED
$AllowSleep = [uint32]2147483648  # ES_CONTINUOUS

[System.Windows.Forms.Application]::EnableVisualStyles()

$Deep = [System.Drawing.ColorTranslator]::FromHtml('#12363a')
$Petrol = [System.Drawing.ColorTranslator]::FromHtml('#0b6b60')
$Page = [System.Drawing.ColorTranslator]::FromHtml('#f3f7f6')
$Ink = [System.Drawing.ColorTranslator]::FromHtml('#16302f')
$Muted = [System.Drawing.ColorTranslator]::FromHtml('#506664')
$Mark = [System.Drawing.ColorTranslator]::FromHtml('#ffe14d')
$White = [System.Drawing.Color]::White

$State = New-State
$Job = $null
$ShownLines = 0

function New-Font([single]$Size, [string]$Style = 'Regular') { New-Object System.Drawing.Font('Segoe UI', $Size, [System.Drawing.FontStyle]$Style) }

function Add-Label($Parent, [string]$Text, [int]$X, [int]$Y, $Font, $Color) {
    $label = New-Object System.Windows.Forms.Label
    $label.Text = $Text; $label.Font = $Font; $label.ForeColor = $Color; $label.AutoSize = $true
    $label.Location = New-Object System.Drawing.Point($X, $Y)
    $Parent.Controls.Add($label)
    return $label
}

function Add-Button($Parent, [string]$Text, [int]$X, [int]$Y, [int]$Width, [bool]$Primary, [scriptblock]$OnClick) {
    $button = New-Object System.Windows.Forms.Button
    $button.Text = $Text; $button.Font = New-Font 10 'Bold'; $button.FlatStyle = 'Flat'
    $button.Location = New-Object System.Drawing.Point($X, $Y)
    $button.Size = New-Object System.Drawing.Size($Width, 38)
    $button.FlatAppearance.BorderColor = $Petrol
    if ($Primary) { $button.BackColor = $Petrol; $button.ForeColor = $White } else { $button.BackColor = $White; $button.ForeColor = $Petrol }
    $button.Add_Click($OnClick)
    $Parent.Controls.Add($button)
    return $button
}

# ---------- Finestra ----------

$Form = New-Object System.Windows.Forms.Form
$Form.Text = 'docqa'; $Form.BackColor = $Page; $Form.FormBorderStyle = 'FixedSingle'; $Form.MaximizeBox = $false
$Form.StartPosition = 'CenterScreen'; $Form.AutoScaleMode = 'Dpi'
$Form.ClientSize = New-Object System.Drawing.Size(560, 520)

$Header = New-Object System.Windows.Forms.Panel
$Header.BackColor = $Deep; $Header.Dock = 'Top'; $Header.Height = 84
$Form.Controls.Add($Header)
[void](Add-Label $Header 'docqa' 22 12 (New-Object System.Drawing.Font('Georgia', 18, [System.Drawing.FontStyle]::Bold)) $White)
$Summary = Add-Label $Header 'Spento' 24 48 (New-Font 10.5) $Mark

$StartButton = Add-Button $Form 'Accendi' 24 104 130 $true { Start-Work 'Start' }
$StopButton = Add-Button $Form 'Spegni' 164 104 130 $false { Start-Work 'Stop' }
$ResetButton = Add-Button $Form 'Nuove credenziali' 366 104 170 $false {
    $answer = [System.Windows.Forms.MessageBox]::Show($Form, 'Il nome utente e la password attuali smetteranno di funzionare. Continuare?', 'Nuove credenziali', 'YesNo', 'Warning')
    if ($answer -eq 'Yes') { Start-Work 'Reset' }
}

$Services = @(
    @{ Name = 'Database'; Test = { Test-Port 5432 } },
    @{ Name = 'Ollama'; Test = { Test-Port 11434 } },
    @{ Name = 'docqa'; Test = { Test-Port 8080 } },
    @{ Name = 'Accesso da internet'; Test = { [bool]$State.Url } }
)
$y = 162
foreach ($service in $Services) {
    [void](Add-Label $Form $service.Name 24 $y (New-Font 10) $Ink)
    $service.Label = Add-Label $Form 'spento' 220 $y (New-Font 10 'Bold') $Muted
    $y += 26
}

[void](Add-Label $Form 'Indirizzo' 24 278 (New-Font 10 'Bold') $Ink)
$UrlBox = New-Object System.Windows.Forms.TextBox
$UrlBox.ReadOnly = $true; $UrlBox.Font = New-Font 10; $UrlBox.BackColor = $White
$UrlBox.Location = New-Object System.Drawing.Point(24, 302); $UrlBox.Size = New-Object System.Drawing.Size(330, 28)
$Form.Controls.Add($UrlBox)
$CopyButton = Add-Button $Form 'Copia' 364 296 80 $false { [System.Windows.Forms.Clipboard]::SetText($UrlBox.Text) }
$OpenButton = Add-Button $Form 'Apri' 454 296 82 $false { Start-Process $UrlBox.Text }

$LogBox = New-Object System.Windows.Forms.TextBox
$LogBox.Multiline = $true; $LogBox.ReadOnly = $true; $LogBox.ScrollBars = 'Vertical'; $LogBox.BackColor = $White
$LogBox.Font = New-Font 9.5
$LogBox.Location = New-Object System.Drawing.Point(24, 350); $LogBox.Size = New-Object System.Drawing.Size(512, 146)
$Form.Controls.Add($LogBox)

# ---------- Credenziali ----------

function Show-Credentials($Credentials) {
    $dialog = New-Object System.Windows.Forms.Form
    $dialog.Text = 'Le tue credenziali'; $dialog.BackColor = $Page; $dialog.FormBorderStyle = 'FixedDialog'
    $dialog.MaximizeBox = $false; $dialog.MinimizeBox = $false; $dialog.StartPosition = 'CenterParent'; $dialog.AutoScaleMode = 'Dpi'
    $dialog.ClientSize = New-Object System.Drawing.Size(460, 270)
    $note = Add-Label $dialog 'Salvale subito nel tuo gestore di password: qui non le vedrai più. Se le perdi, premi Nuove credenziali.' 22 18 (New-Font 10) $Ink
    $note.MaximumSize = New-Object System.Drawing.Size(416, 0)
    $y = 74
    foreach ($field in @(@('Nome utente', $Credentials.Username), @('Password', $Credentials.Password))) {
        [void](Add-Label $dialog $field[0] 22 $y (New-Font 10 'Bold') $Ink)
        $box = New-Object System.Windows.Forms.TextBox
        $box.ReadOnly = $true; $box.Text = $field[1]; $box.BackColor = $White
        $box.Font = New-Object System.Drawing.Font('Consolas', 11)
        $box.Location = New-Object System.Drawing.Point(22, ($y + 24)); $box.Size = New-Object System.Drawing.Size(320, 28)
        $dialog.Controls.Add($box)
        $copy = Add-Button $dialog 'Copia' 354 ($y + 18) 84 $false { [System.Windows.Forms.Clipboard]::SetText($this.Tag) }
        $copy.Tag = $field[1]
        $y += 68
    }
    $done = Add-Button $dialog 'Le ho salvate' 288 218 150 $true { $this.FindForm().Close() }
    $dialog.AcceptButton = $done
    if ($Snapshot) { return $dialog }
    [void]$dialog.ShowDialog($Form)
    $dialog.Dispose()
}

# ---------- Lavoro in background ----------

function Start-Work([string]$Action) {
    if ($script:Job) { return }
    $State.Failed = $false
    $shell = [powershell]::Create()
    [void]$shell.AddScript({
        param($ServicesPath, $State, $Action)
        . $ServicesPath
        switch ($Action) {
            'Start' { Start-Docqa $State }
            'Reset' { Start-Docqa $State $true }
            'Stop' { Stop-Docqa $State }
        }
    }).AddArgument((Join-Path $PSScriptRoot 'docqa-services.ps1')).AddArgument($State).AddArgument($Action)
    $script:Job = @{ Shell = $shell; Result = $shell.BeginInvoke(); Action = $Action }
    Update-Panel
}

function Update-Panel {
    while ($script:ShownLines -lt $State.Log.Count) {
        $LogBox.AppendText($State.Log[$script:ShownLines] + "`r`n")
        $script:ShownLines++
    }
    if ($State.OpenPage) {
        $page = $State.OpenPage
        $State.OpenPage = $null
        Start-Process $page
    }
    if ($script:Job -and $script:Job.Result.IsCompleted) {
        try { [void]$script:Job.Shell.EndInvoke($script:Job.Result) } catch { $LogBox.AppendText("$_`r`n") }
        $script:Job.Shell.Dispose()
        $script:Job = $null
    }
    foreach ($service in $Services) {
        $on = & $service.Test
        $service.Label.Text = if ($on) { 'acceso' } else { 'spento' }
        $service.Label.ForeColor = if ($on) { $Petrol } else { $Muted }
    }
    $busy = [bool]$script:Job
    $online = [bool]$State.Url
    $UrlBox.Text = [string]$State.Url
    $StartButton.Enabled = -not $busy -and -not $online
    $StopButton.Enabled = -not $busy
    $ResetButton.Enabled = -not $busy
    $CopyButton.Enabled = $online
    $OpenButton.Enabled = $online
    $Summary.Text = if ($busy) { if ($script:Job.Action -eq 'Stop') { 'Spegnimento in corso' } else { 'Accensione in corso' } }
        elseif ($State.Failed) { 'Qualcosa non va: leggi il messaggio in basso' }
        elseif ($online) { 'Acceso: raggiungibile da internet' }
        else { 'Spento' }
    [void][Docqa.Power]::SetThreadExecutionState($(if ($online) { $KeepAwake } else { $AllowSleep }))

    if ($State.Credentials) {
        $credentials = $State.Credentials
        $State.Credentials = $null
        if (-not $Snapshot) { Show-Credentials $credentials }
    }
}

# Se il pannello era stato chiuso lasciando tutto acceso, ritrova l'indirizzo.
function Restore-Session {
    if ((Get-OwnProcess $AppPidFile 'java') -and (Test-App)) {
        $tailscale = Get-Tailscale
        if ($tailscale -and (Invoke-Tool $tailscale 'funnel status' 15).Output -match '8080') {
            $State.Url = Get-PublicUrl $tailscale
        }
    }
}

$Timer = New-Object System.Windows.Forms.Timer
$Timer.Interval = 1500
$Timer.Add_Tick({ $Timer.Stop(); try { Update-Panel } finally { $Timer.Start() } })

$Form.Add_FormClosing({
    param($sender, $event)
    if ($script:Job) {
        [void][System.Windows.Forms.MessageBox]::Show($Form, 'Aspetta che l''operazione in corso finisca.', 'docqa', 'OK', 'Information')
        $event.Cancel = $true
    } elseif ($State.Url) {
        $answer = [System.Windows.Forms.MessageBox]::Show($Form, "docqa è raggiungibile da internet. Vuoi spegnerlo prima di chiudere?`r`n`r`nCon No resta acceso, ma il PC potrà andare in sospensione.", 'docqa', 'YesNoCancel', 'Question')
        if ($answer -eq 'Cancel') { $event.Cancel = $true }
        if ($answer -eq 'Yes') { Stop-Docqa $State }
    }
})

if ($Snapshot) {
    # Immagini con dati finti, per controllare l'aspetto della finestra
    $State.Url = 'https://pc-di-prova.esempio.ts.net'
    foreach ($line in 'Avvio il database', 'Avvio docqa', 'Apro l''accesso da internet', 'Tutto acceso') { Write-Step $State $line }
    $dialog = Show-Credentials ([pscustomobject]@{ Username = 'docqa-esempio'; Password = 'abcde-fghij-kmnpq-rstuv' })
    foreach ($window in @(@($Form, 'pannello'), @($dialog, 'credenziali'))) {
        $window[0].Show()
        Update-Panel
        [System.Windows.Forms.Application]::DoEvents()
        $image = New-Object System.Drawing.Bitmap($window[0].Width, $window[0].Height)
        $window[0].DrawToBitmap($image, (New-Object System.Drawing.Rectangle(0, 0, $image.Width, $image.Height)))
        $image.Save((Join-Path $Snapshot "$($window[1]).png"))
    }
    return
}

Restore-Session
Update-Panel
$Timer.Start()
[void]$Form.ShowDialog()
$Timer.Stop()
[void][Docqa.Power]::SetThreadExecutionState($AllowSleep)
