# Prova accensione, spegnimento e finestra del pannello su Windows, con Docker, Ollama, Tailscale e docqa simulati.
# Da usare nella CI: sostituisce il jar compilato con un programma finto.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '..\docqa-services.ps1')

$work = Join-Path $env:TEMP "docqa-prova-$PID"
New-Item $work -ItemType Directory | Out-Null
$calls = Join-Path $work 'chiamate.txt'

function Assert([bool]$Condition, [string]$What) {
    if (-not $Condition) { $State.Log | Out-Host; throw "ERRORE: $What" }
    Write-Host "ok: $What"
}

# Comandi finti, trovati prima di quelli veri
Set-Content "$work\docker.cmd" "@echo docker %*>>`"$calls`"" -Encoding Ascii
Set-Content "$work\tailscale.cmd" @"
@echo tailscale %*>>"$calls"
@if "%1"=="status" echo {"BackendState":"Running","Self":{"DNSName":"pc.prova.ts.net."}}
@if exist "$work\da-autorizzare" if "%2"=="--bg" (echo To enable, visit: https://login.tailscale.com/f/funnel?node=prova& ping -n 60 127.0.0.1 >nul)
"@ -Encoding Ascii
$env:PATH = "$work;$env:PATH"

# Database e Ollama finti: basta che le porte rispondano
$listeners = 5432, 11434 | ForEach-Object {
    $listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Loopback, $_)
    try { $listener.Start(); $listener } catch { Write-Host "Porta $_ già in uso, va bene lo stesso" }
}

# docqa finto: risponde e annota le credenziali ricevute
$State = New-State
Build-App $State
Assert (Test-Path $Jar) 'il programma si compila con mvnw.cmd'
Set-Content "$work\Finto.java" @'
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
public class Finto {
    public static void main(String[] args) throws Exception {
        Files.writeString(Path.of(System.getenv("TEMP"), "docqa-ambiente.txt"), String.join(" ", args) + "\n"
            + System.getenv("DOCQA_OWNER_USERNAME") + "\n" + System.getenv("DOCQA_OWNER_PASSWORD") + "\n" + Path.of("").toAbsolutePath());
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 8080), 0);
        server.createContext("/", x -> { x.sendResponseHeaders(200, 2); x.getResponseBody().write("{}".getBytes()); x.close(); });
        server.start();
    }
}
'@ -Encoding Ascii
Push-Location $work
& javac Finto.java
& jar --create --file $Jar --main-class Finto Finto.class 'Finto$1.class' 2>$null
if (-not (Test-Path 'Finto$1.class')) { & jar --create --file $Jar --main-class Finto Finto.class }
Pop-Location
$received = Join-Path $env:TEMP 'docqa-ambiente.txt'

try {
    Start-Docqa $State
    Assert (-not $State.Failed) 'accensione riuscita'
    Assert ($State.Url -eq 'https://pc.prova.ts.net') 'indirizzo pubblico trovato'
    $first = $State.Credentials
    Assert ($first.Password -cmatch '^[A-Za-z2-9]{5}(-[A-Za-z2-9]{5}){3}$') 'password generata'
    $lines = Get-Content $received
    Assert ($lines[0] -match 'profiles\.active=online') 'profilo online'
    Assert ($lines[1] -ceq $first.Username -and $lines[2] -ceq $first.Password) 'credenziali consegnate al programma'
    Assert ($lines[3] -eq $Root) 'cartella di lavoro giusta, la stessa di IntelliJ'
    Assert (-not $env:DOCQA_OWNER_PASSWORD) 'password tolta dall''ambiente del pannello'
    $leaks = Get-ChildItem $RunDir -File | Where-Object { (Get-Content $_.FullName -Raw) -clike "*$($first.Password)*" }
    Assert (-not $leaks) 'password non scritta nei file del pannello'
    Assert (-not (($State.Log -join "`n") -clike "*$($first.Password)*")) 'password non scritta nel registro'

    $State.Credentials = $null
    $before = Get-Content $AppPidFile
    Start-Docqa $State
    Assert (-not $State.Credentials -and (Get-Content $AppPidFile) -eq $before) 'riaccendere non cambia nulla'

    Start-Docqa $State $true
    Assert ($State.Credentials -and $State.Credentials.Password -cne $first.Password) 'nuove credenziali diverse'

    Stop-Docqa $State
    Assert (-not (Test-Port 8080) -and -not $State.Url) 'spegnimento riuscito'
    $log = Get-Content $calls
    $off = [array]::IndexOf($log, ($log -like 'tailscale funnel --https=443 off*')[0])
    $stop = [array]::IndexOf($log, ($log -like 'docker compose stop*')[0])
    Assert ($off -ge 0 -and $off -lt $stop) 'l''accesso da internet si chiude per primo'

    $State.Credentials = $null
    Start-Docqa $State
    Assert (-not $State.Failed -and -not $State.Credentials) 'le volte dopo la prima non crea altre credenziali'
    Assert ((Get-Content $received)[2] -eq 'null') 'nessuna password passata se non serve'
    Stop-Docqa $State

    New-Item "$work\da-autorizzare" | Out-Null
    Start-Docqa $State
    Assert ($State.Failed -and $State.OpenPage -eq 'https://login.tailscale.com/f/funnel?node=prova') 'prima autorizzazione di Tailscale spiegata'
    Stop-Docqa $State

    powershell -NoProfile -ExecutionPolicy Bypass -STA -File (Join-Path $PSScriptRoot '..\docqa-panel.ps1') -Snapshot $work
    foreach ($name in 'pannello', 'credenziali') {
        Assert (Test-Path "$work\$name.png") "finestra: $name"
        Write-Host "IMMAGINE $name $([Convert]::ToBase64String([IO.File]::ReadAllBytes("$work\$name.png")))"
    }
} finally {
    Stop-OwnProcess $AppPidFile 'java'
    $listeners | Where-Object { $_ } | ForEach-Object { $_.Stop() }
}
Write-Host 'Tutto a posto.'
