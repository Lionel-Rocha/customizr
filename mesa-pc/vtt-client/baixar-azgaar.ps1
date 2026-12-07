# Copia o gerador do Azgaar (Fantasy Map Generator, licenca MIT) pra dentro do instalador, pra abrir sem internet.
# A lista de arquivos vem do proprio site publicado (o sw.js dele lista tudo que o site usa).
# Uso: powershell -NoProfile -ExecutionPolicy Bypass -File baixar-azgaar.ps1 -Dest target\dist\azgaar [-Atualizar]
# A copia fica guardada em .azgaar (fora do git); -Atualizar baixa de novo.
param(
    [Parameter(Mandatory = $true)][string]$Dest,
    [string]$Cache = '',
    [switch]$Atualizar
)
$ErrorActionPreference = 'Stop'
if (-not $Cache) { $Cache = Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) '.azgaar' }
$base = 'https://azgaar.github.io/Fantasy-Map-Generator/'
$license = 'https://raw.githubusercontent.com/Azgaar/Fantasy-Map-Generator/master/LICENSE'
$done = Join-Path $Cache 'completo.txt'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

function Get-File([string]$url, [string]$file) {
    $dir = Split-Path -Parent $file
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Force $dir | Out-Null }
    for ($try = 1; $try -le 3; $try++) {
        try {
            (New-Object Net.WebClient).DownloadFile($url, $file)
            return
        } catch {
            if ($try -eq 3) { throw "Falhou ao baixar ${url}: $($_.Exception.Message)" }
            Start-Sleep -Seconds 2
        }
    }
}

if ($Atualizar -or -not (Test-Path $done)) {
    $tmp = "$Cache.baixando"
    if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
    New-Item -ItemType Directory -Force $tmp | Out-Null
    Get-File ($base + 'sw.js') (Join-Path $tmp 'sw.js')
    $sw = [IO.File]::ReadAllText((Join-Path $tmp 'sw.js'))
    $urls = [regex]::Matches($sw, '"url":"([^"]+)"') | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
    if ($urls.Count -lt 100 -or -not ($urls -contains 'index.html')) { throw "Lista de arquivos do Azgaar estranha ($($urls.Count) arquivos)." }
    $i = 0
    foreach ($u in $urls) {
        # so caminhos relativos simples (nada de ..\ ou endereco de outro site)
        if ($u -match '\.\.|^[/\\]|:' ) { throw "Caminho estranho na lista: $u" }
        $i++
        if ($i % 50 -eq 0) { Write-Host "  Azgaar: $i de $($urls.Count) arquivos" }
        Get-File ($base + $u) (Join-Path $tmp ($u -replace '/', '\'))
    }
    Get-File $license (Join-Path $tmp 'LICENSE-Azgaar.txt')
    Set-Content -Encoding UTF8 (Join-Path $tmp 'completo.txt') "$($urls.Count) arquivos de $base em $(Get-Date -Format s)"
    if (Test-Path $Cache) { Remove-Item -Recurse -Force $Cache }
    Move-Item $tmp $Cache
}

if (Test-Path $Dest) { Remove-Item -Recurse -Force $Dest }
New-Item -ItemType Directory -Force $Dest | Out-Null
Copy-Item -Recurse -Force (Join-Path $Cache '*') $Dest
Write-Host "Azgaar embutido: $(Get-Content $done)"
