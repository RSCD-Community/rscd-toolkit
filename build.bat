@echo off
rem Compile the toolkit and pack rscd-toolkit.jar.
rem
rem Usage: build.bat
rem
rem The Windows twin of build.sh. Same contract as rscd-server\build.bat:
rem needs nothing but a JDK. Java comes from JDK, then JAVA_HOME, then PATH.
rem Java 8 is targeted (--release 8 on a modern JDK, -source/-target on JDK 8
rem itself, which predates the --release flag); set RELEASE to change it.

setlocal enabledelayedexpansion
cd /d "%~dp0"

if defined JDK (
   set "JBIN=%JDK%\bin\"
) else if defined JAVA_HOME (
   set "JBIN=%JAVA_HOME%\bin\"
) else (
   set "JBIN="
)

set "JAVAC=%JBIN%javac"
set "JAR=%JBIN%jar"
if not defined RELEASE set "RELEASE=8"

"%JAVAC%" -version >nul 2>&1
if errorlevel 1 (
   echo.
   echo Building needs a JDK ^(the Java compiler^), and javac was not found. 1>&2
   echo.
   echo   Download one from https://adoptium.net ^(pick the JDK, not the JRE^), 1>&2
   echo   or in a terminal:  winget install EclipseAdoptium.Temurin.21.JDK 1>&2
   echo.
   echo If a JDK is already installed, set JAVA_HOME to its folder, e.g. 1>&2
   echo   set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21" 1>&2
   exit /b 1
)

rem JDK 8's javac has no --release flag (it arrived in JDK 9), so pick the
rem spelling this javac understands. javac -version prints "javac 1.8.0_431"
rem on 8 and "javac 17.0.2" on later ones.
set "JAVAC_VER="
for /f "tokens=2" %%V in ('"%JAVAC%" -version 2^>^&1') do if not defined JAVAC_VER set "JAVAC_VER=%%V"
if "%JAVAC_VER:~0,2%"=="1." (
   set "TARGET_FLAGS=-source %RELEASE% -target %RELEASE%"
) else (
   set "TARGET_FLAGS=--release %RELEASE%"
)

if exist build rmdir /s /q build
mkdir build

rem Paths are quoted AND slashes flipped -- see rscd-server\build.bat for the
rem full story; the short version is that javac argument files break on paths
rem with spaces unless you do both.
for /f "delims=" %%F in ('dir /s /b src\*.java') do (
   set "SRC=%%F"
   echo "!SRC:\=/!">> build\sources.txt
)
"%JAVAC%" -nowarn %TARGET_FLAGS% -d build "@build\sources.txt"
if errorlevel 1 (
   echo.
   echo The compile failed -- the errors above name the file and line. 1>&2
   exit /b 1
)
del build\sources.txt

if exist rscd-toolkit.jar del rscd-toolkit.jar
"%JAR%" cfe rscd-toolkit.jar org.rscd.toolkit.Main -C build .
if errorlevel 1 exit /b 1

rem Counted through a temp file rather than a pipe inside for /f -- see
rem rscd-server\build.bat.
"%JAR%" tf rscd-toolkit.jar > "%TEMP%\rscd-toolkit-jarlist.txt"
for /f %%N in ('find /c ".class" ^< "%TEMP%\rscd-toolkit-jarlist.txt"') do set "COUNT=%%N"
del "%TEMP%\rscd-toolkit-jarlist.txt"
echo rscd-toolkit.jar packed: %COUNT% classes
echo Run run.bat [path-to-rscd-server] to open it.
