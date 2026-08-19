@echo off
rem Launch the toolkit.
rem
rem Usage: run.bat [path-to-rscd-server]
rem
rem The argument is the rscd-server checkout whose data the toolkit edits; it
rem defaults to a sibling ..\rscd-server, which is where a "clone the repos
rem side by side" setup puts it. If rscd-toolkit.jar is missing and a JDK is
rem installed, this builds it first.

setlocal
cd /d "%~dp0"

if defined JDK (
   set "JAVA=%JDK%\bin\java.exe"
   set "JAVAC=%JDK%\bin\javac.exe"
) else if defined JAVA_HOME (
   set "JAVA=%JAVA_HOME%\bin\java.exe"
   set "JAVAC=%JAVA_HOME%\bin\javac.exe"
) else (
   set "JAVA=java"
   set "JAVAC=javac"
)

"%JAVA%" -version >nul 2>&1
if errorlevel 1 (
   echo.
   echo The toolkit needs Java, and java was not found on this machine. 1>&2
   echo.
   echo   Download it from https://adoptium.net, 1>&2
   echo   or in a terminal:  winget install EclipseAdoptium.Temurin.21.JRE 1>&2
   echo.
   echo If Java is already installed, set JAVA_HOME to its folder. 1>&2
   exit /b 1
)

if not exist rscd-toolkit.jar (
   "%JAVAC%" -version >nul 2>&1
   if errorlevel 1 (
      echo rscd-toolkit.jar is missing, and there is no Java compiler ^(JDK^) 1>&2
      echo here to build it with. Install a JDK ^(https://adoptium.net^) and 1>&2
      echo run this script again; it will build the jar itself. 1>&2
      exit /b 1
   )
   echo rscd-toolkit.jar is not built yet -- building it now ^(first run only^)...
   call build.bat
   if errorlevel 1 exit /b 1
)

set "SERVER_ROOT=%~1"
if "%SERVER_ROOT%"=="" set "SERVER_ROOT=..\rscd-server"
if not exist "%SERVER_ROOT%" (
   echo.
   echo No rscd-server checkout at "%SERVER_ROOT%". 1>&2
   echo.
   echo The toolkit edits a server's data files, so it needs to know where the 1>&2
   echo server is. Either clone the repos side by side ^(then the default just 1>&2
   echo works^), or pass the path:  run.bat C:\path\to\rscd-server 1>&2
   exit /b 1
)

"%JAVA%" -jar rscd-toolkit.jar "%SERVER_ROOT%"
