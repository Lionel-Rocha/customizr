@echo off
setlocal EnableDelayedExpansion
rem ============================================================
rem  Customizr - cria o INSTALADOR (Customizr-1.0.N.exe).
rem
rem  Quem recebe so da dois cliques e "Avancar": instala na pasta
rem  do usuario (nao pede senha de administrador), cria atalho no
rem  menu Iniciar e (se quiser) na area de trabalho, aparece em
rem  "Adicionar ou remover programas" e uma versao nova instala
rem  no lugar da antiga. CUIDADO: trocar ou desinstalar apaga a pasta
rem  INTEIRA do programa. Mesa guardada dentro dela some (ver README).
rem
rem  Precisa do JDK 25+ (com jpackage) e do WiX Toolset 3.14
rem  (D:\tools\wix314, ou instalado, ou no PATH).
rem  Sai na pasta "instalador" ao lado de vtt-client:
rem    instalador\completo-nao-publicar  com o conteudo dos livros que houver neste PC (NUNCA publique)
rem    instalador\publico                com /publico: so o SRD 5.2.1 (CC BY 4.0), com os creditos
rem  Opcoes (em qualquer ordem): /semparar  /msi  /publico
rem ============================================================

cd /d "%~dp0"
set "SEMPARAR="
set "MSI="
set "PUBLICO="
for %%A in (%*) do (
    set "ACHOU="
    if /i "%%~A"=="/semparar" set "SEMPARAR=1" & set "ACHOU=1"
    if /i "%%~A"=="/msi" set "MSI=1" & set "ACHOU=1"
    if /i "%%~A"=="/publico" set "PUBLICO=1" & set "ACHOU=1"
    rem opcao escrita errada nao pode virar o instalador completo sem ninguem perceber
    if not defined ACHOU (
        echo [ERRO] Opcao desconhecida: %%~A
        exit /b 1
    )
)
set "EDICAO=completo-nao-publicar"
if defined PUBLICO set "EDICAO=publico"
for %%I in ("%~dp0..") do set "OUT=%%~fI\instalador\%EDICAO%"

set "FOUND="
if defined JAVA_HOME call :check "%JAVA_HOME%"
if not defined FOUND for /d %%D in ("%USERPROFILE%\.jdks\*") do if not defined FOUND call :check "%%~fD"
if not defined FOUND for /d %%D in ("%ProgramFiles%\Java\*") do if not defined FOUND call :check "%%~fD"
if not defined FOUND for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\*") do if not defined FOUND call :check "%%~fD"
if not defined FOUND for /d %%D in ("%ProgramFiles%\Microsoft\*") do if not defined FOUND call :check "%%~fD"
if not defined FOUND (
    echo [ERRO] Nao achei um JDK 25 ou mais novo ^(precisa ter o jpackage^).
    if not defined SEMPARAR pause
    exit /b 1
)
set "JAVA_HOME=%FOUND%"
echo Usando o JDK em: %JAVA_HOME%

rem ---- WiX (o jpackage usa o candle.exe e o light.exe pra montar o instalador)
where candle.exe >nul 2>nul
if errorlevel 1 (
    if exist "D:\tools\wix314\candle.exe" set "PATH=D:\tools\wix314;!PATH!"
    if exist "%ProgramFiles(x86)%\WiX Toolset v3.14\bin\candle.exe" set "PATH=%ProgramFiles(x86)%\WiX Toolset v3.14\bin;!PATH!"
    if defined WIX if exist "%WIX%bin\candle.exe" set "PATH=%WIX%bin;!PATH!"
)
where candle.exe >nul 2>nul
if errorlevel 1 (
    echo [ERRO] Nao achei o WiX Toolset 3.14 ^(candle.exe^). Baixe em github.com/wixtoolset/wix3/releases
    echo        e descompacte em D:\tools\wix314.
    if not defined SEMPARAR pause
    exit /b 1
)

rem ---- versao: 1.0.N, N = quantas mudancas o programa ja teve (sempre cresce: o instalador novo substitui o velho)
set "BUILD=0"
for /f %%C in ('git -C "%~dp0." rev-list --count HEAD -- . 2^>nul') do set "BUILD=%%C"
set "VERSION=1.0.%BUILD%"
echo Versao do instalador: %VERSION% (%EDICAO%)

echo.
echo [1/3] Compilando o Customizr...
rem apaga o que sobrou da montagem anterior: o conteudo de uma versao nunca passa pra outra
if exist "target\classes\seed" rmdir /s /q "target\classes\seed"
if exist "target\classes\srd" rmdir /s /q "target\classes\srd"
rem o "Baixar do 5etools" so existe na completa: o compilado de uma montagem anterior nao pode sobrar na publica
if exist "target\classes\com\vttcaseiro\fivetools" rmdir /s /q "target\classes\com\vttcaseiro\fivetools"
if exist "target\classes\com\vttcaseiro\fivetools" goto failed
if exist "target\customizr.jar" del /q "target\customizr.jar"
if exist "target\classes\seed" goto failed
if exist "target\customizr.jar" goto failed
set "PERFIL="
if defined PUBLICO set "PERFIL=-Ppublico"
call "%~dp0mvnw.cmd" -q -DskipTests %PERFIL% package
if errorlevel 1 (
    echo [ERRO] A compilacao falhou. Veja as mensagens acima.
    if not defined SEMPARAR pause
    exit /b 1
)

echo [2/3] Juntando os arquivos...
if exist "target\dist" rmdir /s /q "target\dist"
mkdir "target\dist\lib"
copy /y "target\customizr.jar" "target\dist\" >nul
copy /y "target\lib\*.jar" "target\dist\lib\" >nul
rem versao: o commit, a data e o numero (o atualizador compara o numero com o instalador publicado)
git -C "%~dp0." log -1 --format="%%H %%cI %VERSION%" -- . > "target\dist\versao.txt" 2>nul

rem gerador do Azgaar embutido (abre sem internet); sem ele, o programa abre o site online como antes
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0baixar-azgaar.ps1" -Dest "target\dist\azgaar"
if errorlevel 1 echo [AVISO] Nao deu pra embutir o Azgaar: este instalador abre o gerador pelo site ^(precisa de internet^).

copy /y "src\main\resources\srd\CREDITOS.txt" "target\dist\CREDITOS-SRD.txt" >nul
if not exist "target\dist\CREDITOS-SRD.txt" goto failed
if defined PUBLICO (
    "%JAVA_HOME%\bin\jar.exe" tf "target\dist\customizr.jar" > "target\lista-publico.txt"
    if errorlevel 1 goto failed
    findstr /b /c:"srd/CREDITOS.txt" "target\lista-publico.txt" >nul
    if errorlevel 1 (
        echo [ERRO] Faltam os creditos do SRD dentro do programa.
        goto failed
    )
    findstr /b /c:"seed/" "target\lista-publico.txt" >nul
    if not errorlevel 1 (
        echo [ERRO] Conteudo dos livros dentro da versao publica: nada foi criado.
        goto failed
    )
    findstr /b /c:"com/vttcaseiro/fivetools/" "target\lista-publico.txt" >nul
    if not errorlevel 1 (
        echo [ERRO] O "Baixar do 5etools" ficou dentro da versao publica: nada foi criado.
        goto failed
    )
)

echo [3/3] Criando o instalador ^(leva alguns minutos^)...
if not exist "%OUT%" mkdir "%OUT%"
rem o .exe e pra quem instala na mao; o .msi (so com /msi) e o que o atualizador do programa usa
call :build exe
if errorlevel 1 goto failed
if not defined MSI goto built
call :build msi
if errorlevel 1 goto failed
:built

echo.
echo Pronto: %OUT%\Customizr-%VERSION%.exe
if defined PUBLICO (
    echo Versao PUBLICA: so o SRD 5.2.1, com os creditos.
) else (
    echo Versao COMPLETA: NAO publique nem ponha em link aberto ^(tem conteudo dos livros^).
)
if not defined SEMPARAR pause
exit /b 0

:failed
echo [ERRO] A montagem falhou. Veja as mensagens acima.
if not defined SEMPARAR pause
exit /b 1

rem ---- :build <exe ou msi>
:build
if exist "%OUT%\Customizr-%VERSION%.%~1" del /q "%OUT%\Customizr-%VERSION%.%~1"
rem upgrade-uuid FIXO: e por ele que o Windows sabe que a versao nova substitui a antiga (nunca troque)
"%JAVA_HOME%\bin\jpackage.exe" --type %~1 --name Customizr --dest "%OUT%" ^
    --input "target\dist" --main-jar customizr.jar --main-class com.vttcaseiro.app.Launcher ^
    --icon "src\main\resources\icons\customizr.ico" --app-version %VERSION% --vendor Customizr ^
    --description "Customizr - mesa virtual de RPG" ^
    --jlink-options "--strip-debug --no-man-pages --no-header-files" ^
    --java-options "--enable-native-access=ALL-UNNAMED" --java-options "-Dprism.maxvram=2G" ^
    --win-per-user-install --win-dir-chooser --win-menu --win-menu-group Customizr ^
    --win-shortcut --win-shortcut-prompt ^
    --win-upgrade-uuid 79ec7380-1563-454a-8504-48ad68f64ec5
exit /b %ERRORLEVEL%

rem ---- :check <pasta> -> define FOUND se for um JDK 25+
:check
set "CANDIDATE=%~1"
if not exist "%CANDIDATE%\bin\javac.exe" exit /b 0
if not exist "%CANDIDATE%\release" exit /b 0
if not exist "%CANDIDATE%\bin\jpackage.exe" exit /b 0
set "VER="
for /f "tokens=2 delims==" %%V in ('findstr /b "JAVA_VERSION=" "%CANDIDATE%\release"') do set "VER=%%~V"
if not defined VER exit /b 0
for /f "tokens=1 delims=." %%M in ("%VER%") do set "MAJOR=%%M"
if !MAJOR! GEQ 25 set "FOUND=%CANDIDATE%"
exit /b 0
