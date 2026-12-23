# Installa gli strumenti di sviluppo su Windows con winget.
# Eseguire PowerShell come utente normale (non come amministratore) e confermare le finestre di installazione.
$ErrorActionPreference = "Stop"

$packages = @(
    "Git.Git",
    "EclipseAdoptium.Temurin.21.JDK",
    "OpenJS.NodeJS.LTS",
    "Docker.DockerDesktop",
    "Ollama.Ollama"
)

foreach ($id in $packages) {
    Write-Host "Installazione di $id ..." -ForegroundColor Cyan
    winget install --id $id --exact --silent --accept-package-agreements --accept-source-agreements
}

Write-Host ""
Write-Host "Fatto. Riavvia il PC (Docker Desktop lo richiede di solito), poi avvia Docker Desktop" -ForegroundColor Green
Write-Host "e verifica con: docker --version ; java -version ; node -v ; ollama --version"
