@echo off
setlocal EnableDelayedExpansion
rem ============================================================
rem  Customizr - PUBLICA a versao atual do programa.
rem
rem  Cria a etiqueta mesa-v1.0.N no commit atual e manda pro
rem  GitHub. La o instalador PUBLICO e montado (so o SRD 5.2.1, com
rem  os creditos), testado e publicado em Releases; ai aparece o botao
rem  "Atualizar" no programa de todo mundo.
rem
rem  E PUBLICO: qualquer pessoa pode baixar. Antes, envie o
rem  codigo pra seccond-branch.
rem ============================================================

cd /d "%~dp0"
git diff --quiet HEAD -- .
if errorlevel 1 (
    echo [ERRO] Tem mudanca sem commit na pasta do programa.
    pause
    exit /b 1
)
git fetch -q origin seccond-branch --tags
if errorlevel 1 (
    echo [ERRO] Nao deu pra falar com o GitHub.
    pause
    exit /b 1
)
git merge-base --is-ancestor HEAD origin/seccond-branch
if errorlevel 1 (
    echo [ERRO] Este commit ainda nao foi enviado pra seccond-branch.
    pause
    exit /b 1
)
set "BUILD="
for /f %%C in ('git rev-list --count HEAD -- .') do set "BUILD=%%C"
if not defined BUILD exit /b 1
set "TAG=mesa-v1.0.%BUILD%"
git rev-parse -q --verify "refs/tags/%TAG%" >nul
if not errorlevel 1 (
    echo A versao %TAG% ja foi publicada.
    pause
    exit /b 0
)
choice /c SN /m "Publicar %TAG% pra todo mundo"
if errorlevel 2 exit /b 0
git tag %TAG%
git push origin "refs/tags/%TAG%"
if errorlevel 1 (
    git tag -d %TAG%
    echo [ERRO] O GitHub nao aceitou. Nada foi publicado.
    pause
    exit /b 1
)
echo.
echo Pronto. Em uns 20 minutos o instalador aparece em:
echo     https://github.com/Lionel-Rocha/customizr/releases
pause
exit /b 0
