# Accende e spegne i servizi di docqa. Lo usa il pannello, che esegue Start-Docqa e Stop-Docqa in background
# passando una tabella condivisa ($State) in cui queste funzioni scrivono avanzamento, indirizzo e credenziali.

$ErrorActionPreference = 'Stop'

$Root = Split-Path -Parent $PSScriptRoot
$RunDir = Join-Path $PSScriptRoot '.run'
$AppPidFile = Join-Path $RunDir 'app.pid'
$OllamaPidFile = Join-Path $RunDir 'ollama.pid'
$OwnerFile = Join-Path $RunDir 'credenziali-create'
$Jar = Join-Path $Root 'backend\target\docqa-backend-0.0.1-SNAPSHOT.jar'
$AppUrl = 'http://127.0.0.1:8080'

function Write-Step($State, [string]$Text) {
    [void]$State.Log.Add(('{0:HH:mm:ss}  {1}' -f (Get-Date), $Text))
}

# Esegue un programma e ne raccoglie l'uscita. Allo scadere del tempo lo ferma e restituisce ExitCode $null.
function Invoke-Tool([string]$File, [string]$Arguments, [int]$TimeoutSeconds) {
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = 'cmd.exe'
    $info.Arguments = '/d /s /c ""{0}" {1} 2>&1"' -f $File, $Arguments
    $info.WorkingDirectory = $Root
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $process = [System.Diagnostics.Process]::Start($info)
    $reading = $process.StandardOutput.ReadToEndAsync()
    $exitCode = $null
    if ($process.WaitForExit($TimeoutSeconds * 1000)) {
        $process.WaitForExit()
        $exitCode = $process.ExitCode
    } else {
        & taskkill.exe /T /F /PID $process.Id 2>&1 | Out-Null
    }
    $output = if ($reading.Wait(5000)) { $reading.Result } else { '' }
    [pscustomobject]@{ ExitCode = $exitCode; Output = $output.Trim() }
}

function Find-Tool([string]$Name, [string[]]$Fallbacks) {
    $command = Get-Command $Name -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($command) { return $command.Source }
    foreach ($path in $Fallbacks) {
        if ($path -and (Test-Path $path)) { return $path }
    }
    return $null
}

function Get-Docker { Find-Tool 'docker' @("$env:ProgramFiles\Docker\Docker\resources\bin\docker.exe") }
function Get-Ollama { Find-Tool 'ollama' @("$env:LOCALAPPDATA\Programs\Ollama\ollama.exe") }
function Get-Tailscale { Find-Tool 'tailscale' @("$env:ProgramFiles\Tailscale\tailscale.exe") }

function Test-Port([int]$Port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try { return $client.ConnectAsync('127.0.0.1', $Port).Wait(1000) -and $client.Connected }
    catch { return $false }
    finally { $client.Close() }
}

function Test-App {
    try {
        $response = Invoke-WebRequest "$AppUrl/api/auth/me" -UseBasicParsing -TimeoutSec 3
        return $response.StatusCode -eq 200
    } catch { return $false }
}

function Wait-Until([scriptblock]$Condition, [int]$Seconds, [string]$Failure) {
    $deadline = (Get-Date).AddSeconds($Seconds)
    while (-not (& $Condition)) {
        if ((Get-Date) -gt $deadline) { throw $Failure }
        Start-Sleep -Seconds 1
    }
}

# Il processo indicato nel file, solo se è ancora il programma che avevamo avviato noi.
function Get-OwnProcess([string]$PidFile, [string]$ProcessName) {
    if (-not (Test-Path $PidFile)) { return $null }
    $process = Get-Process -Id ([int](Get-Content $PidFile)) -ErrorAction SilentlyContinue
    if ($process -and $process.ProcessName -like "$ProcessName*") { return $process }
    return $null
}

function Stop-OwnProcess([string]$PidFile, [string]$ProcessName) {
    $process = Get-OwnProcess $PidFile $ProcessName
    if ($process) {
        Stop-Process -Id $process.Id -Force
        [void]$process.WaitForExit(10000)
    }
    Remove-Item $PidFile -ErrorAction SilentlyContinue
}

# Senza caratteri che si confondono (0 O 1 l I) e con un generatore casuale adatto alle password.
function New-RandomText([int]$Length) {
    $alphabet = 'abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789'
    $limit = 256 - (256 % $alphabet.Length)
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $byte = New-Object byte[] 1
    $text = ''
    while ($text.Length -lt $Length) {
        $random.GetBytes($byte)
        if ($byte[0] -lt $limit) { $text += $alphabet[$byte[0] % $alphabet.Length] }
    }
    $random.Dispose()
    return $text
}

function New-Credentials {
    [pscustomobject]@{
        Username = 'docqa-' + (New-RandomText 6).ToLower()
        Password = (1..4 | ForEach-Object { New-RandomText 5 }) -join '-'
    }
}

function Start-Database($State) {
    $docker = Get-Docker
    if (-not $docker) { throw 'Docker Desktop non è installato.' }
    if ((Invoke-Tool $docker 'info' 20).ExitCode -ne 0) {
        $desktop = "$env:ProgramFiles\Docker\Docker\Docker Desktop.exe"
        if (-not (Test-Path $desktop)) { throw 'Docker non risponde: avvia Docker Desktop e riprova.' }
        Write-Step $State 'Avvio Docker Desktop, può volerci un paio di minuti'
        Start-Process $desktop
        Wait-Until { (Invoke-Tool $docker 'info' 20).ExitCode -eq 0 } 240 'Docker Desktop non si è avviato: aprilo a mano e riprova.'
    }
    Write-Step $State 'Avvio il database'
    $result = Invoke-Tool $docker 'compose up -d' 300
    if ($result.ExitCode -ne 0) { throw "Il database non parte:`r`n$($result.Output)" }
    Wait-Until { Test-Port 5432 } 60 'Il database non risponde.'
}

function Start-Ollama($State) {
    if (Test-Port 11434) { return }
    $ollama = Get-Ollama
    if (-not $ollama) { throw 'Ollama non è installato.' }
    Write-Step $State 'Avvio Ollama'
    $process = Start-Process $ollama 'serve' -WindowStyle Hidden -PassThru
    Set-Content $OllamaPidFile $process.Id
    Wait-Until { Test-Port 11434 } 60 'Ollama non risponde.'
}

function Build-App($State) {
    $sources = Get-ChildItem (Join-Path $Root 'backend\src\main') -Recurse -File
    $sources = @($sources) + (Get-Item (Join-Path $Root 'backend\pom.xml'))
    $newest = ($sources | Measure-Object LastWriteTime -Maximum).Maximum
    if ((Test-Path $Jar) -and (Get-Item $Jar).LastWriteTime -gt $newest) { return }
    Write-Step $State 'Preparo il programma: la prima volta scarica le librerie e può volerci qualche minuto'
    $result = Invoke-Tool (Join-Path $Root 'backend\mvnw.cmd') '-q -B -f backend\pom.xml -DskipTests package' 900
    if ($result.ExitCode -ne 0) { throw "La preparazione non è riuscita:`r`n$($result.Output)" }
}

function Start-App($State, [bool]$ResetCredentials) {
    if (Get-OwnProcess $AppPidFile 'java') {
        if (-not $ResetCredentials -and (Test-App)) { return }
        Stop-OwnProcess $AppPidFile 'java'
    }
    if (Test-Port 8080) { throw 'La porta 8080 è occupata: se docqa è in esecuzione in IntelliJ, fermalo e riprova.' }
    Build-App $State

    $credentials = $null
    if ($ResetCredentials -or -not (Test-Path $OwnerFile)) { $credentials = New-Credentials }

    Write-Step $State 'Avvio docqa'
    $java = Find-Tool 'java' @("$env:JAVA_HOME\bin\java.exe")
    if (-not $java) { throw 'Java 21 non è installato.' }
    try {
        # Le credenziali passano solo dall'ambiente del processo: nel database resta la loro impronta.
        if ($credentials) {
            $env:DOCQA_OWNER_USERNAME = $credentials.Username
            $env:DOCQA_OWNER_PASSWORD = $credentials.Password
        }
        $process = Start-Process $java "-Xmx768m -jar `"$Jar`" --spring.profiles.active=online" -WorkingDirectory $Root `
            -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $RunDir 'app.log') `
            -RedirectStandardError (Join-Path $RunDir 'app-errori.log')
    } finally {
        $env:DOCQA_OWNER_USERNAME = $null
        $env:DOCQA_OWNER_PASSWORD = $null
    }
    Set-Content $AppPidFile $process.Id
    Wait-Until { if ($process.HasExited) { throw 'docqa si è fermato: i dettagli sono in online\.run\app.log' }; Test-App } `
        120 'docqa non risponde: i dettagli sono in online\.run\app.log'
    if ($credentials) {
        Set-Content $OwnerFile (Get-Date -Format s)
        $State.Credentials = $credentials
    }
}

function Get-PublicUrl([string]$Tailscale) {
    $result = Invoke-Tool $Tailscale 'status --json' 15
    if ($result.ExitCode -ne 0) { return $null }
    try { $status = $result.Output | ConvertFrom-Json } catch { return $null }
    if ($status.BackendState -ne 'Running' -or -not $status.Self.DNSName) { return $null }
    return 'https://' + $status.Self.DNSName.TrimEnd('.')
}

function Open-Access($State) {
    $tailscale = Get-Tailscale
    if (-not $tailscale) { throw 'Tailscale non è installato: scaricalo da tailscale.com/download, accedi e riprova.' }
    $url = Get-PublicUrl $tailscale
    if (-not $url) { throw 'Tailscale non è connesso: aprilo, fai l''accesso e riprova.' }

    Write-Step $State 'Apro l''accesso da internet'
    $result = Invoke-Tool $tailscale 'funnel --bg --yes 8080' 30
    if ($result.ExitCode -ne 0) {
        # La prima volta Tailscale chiede di abilitare Funnel da una sua pagina e resta in attesa.
        if ($result.Output -match 'https://login\.tailscale\.com/\S+') {
            $State.OpenPage = $Matches[0]
            throw 'Manca l''autorizzazione di Tailscale: approvala nella pagina che si è aperta e premi di nuovo Accendi.'
        }
        throw "Tailscale non ha aperto l'accesso:`r`n$($result.Output)"
    }
    $State.Url = $url
}

function Close-Access($State) {
    $State.Url = $null
    $tailscale = Get-Tailscale
    if (-not $tailscale) { return }
    $result = Invoke-Tool $tailscale 'funnel --https=443 off' 30
    if ($result.ExitCode -ne 0 -and $result.Output -notmatch 'does not exist|not.*(running|connected)') {
        Write-Step $State "Attenzione: Tailscale non ha chiuso l'accesso: $($result.Output)"
    }
}

function Start-Docqa($State, [bool]$ResetCredentials = $false) {
    New-Item $RunDir -ItemType Directory -Force | Out-Null
    try {
        Start-Database $State
        Start-Ollama $State
        Start-App $State $ResetCredentials
        Open-Access $State
        Write-Step $State 'Tutto acceso'
    } catch {
        Write-Step $State $_.Exception.Message
        $State.Failed = $true
    }
}

function Stop-Docqa($State) {
    try {
        # Prima si chiude l'accesso da internet, poi il resto
        Write-Step $State 'Chiudo l''accesso da internet'
        Close-Access $State
        Write-Step $State 'Spengo docqa e il database'
        Stop-OwnProcess $AppPidFile 'java'
        Stop-OwnProcess $OllamaPidFile 'ollama'
        $docker = Get-Docker
        if ($docker) { [void](Invoke-Tool $docker 'compose stop' 60) }
        Write-Step $State 'Tutto spento'
    } catch {
        Write-Step $State $_.Exception.Message
        $State.Failed = $true
    }
}

function New-State {
    [hashtable]::Synchronized(@{
        Log         = [System.Collections.ArrayList]::Synchronized((New-Object System.Collections.ArrayList))
        Url         = $null
        Credentials = $null
        OpenPage    = $null
        Failed      = $false
    })
}
