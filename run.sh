#!/bin/bash
# Launch the toolkit.
#
# Usage: ./run.sh [path-to-rscd-server]
#
# The argument is the rscd-server checkout whose data the toolkit edits; it
# defaults to a sibling ../rscd-server, which is where a "clone the repos side
# by side" setup puts it. If rscd-toolkit.jar is missing and a JDK is
# installed, this builds it first.
#
# The toolkit is a desktop (Swing) application -- it needs a graphical
# session, not a bare ssh terminal.

cd "$(dirname "$0")" || exit 1

if [ -n "$JDK" ]; then
   JAVA="$JDK/bin/java"
   JAVAC="$JDK/bin/javac"
elif [ -n "$JAVA_HOME" ]; then
   JAVA="$JAVA_HOME/bin/java"
   JAVAC="$JAVA_HOME/bin/javac"
else
   JAVA=java
   JAVAC=javac
fi

if ! command -v "$JAVA" >/dev/null 2>&1; then
   echo "" >&2
   echo "The toolkit needs Java, and 'java' was not found on this machine." >&2
   echo "" >&2
   echo "  Ubuntu/Debian:  sudo apt install default-jre" >&2
   echo "  Fedora/RHEL:    sudo dnf install java-latest-openjdk" >&2
   echo "  macOS:          brew install --cask temurin" >&2
   echo "  Anywhere else:  https://adoptium.net" >&2
   echo "" >&2
   echo "If Java is installed but not on your PATH, set JAVA_HOME to its folder." >&2
   exit 1
fi
# Existing is not the same as working: macOS ships a placeholder
# /usr/bin/java that is present before Java is installed and only prints
# an error when run. Catch that here with a friendly message instead of
# letting Apple's cryptic one through.
if ! "$JAVA" -version >/dev/null 2>&1; then
   echo "" >&2
   echo "A 'java' command exists on this machine, but it does not work." >&2
   echo "On macOS this means Java is not really installed yet -- Apple ships a" >&2
   echo "placeholder that only prints an error until the real thing is installed." >&2
   echo "" >&2
   echo "  macOS:          brew install --cask temurin" >&2
   echo "                  (no Homebrew? download the .pkg from https://adoptium.net)" >&2
   echo "  Anywhere else:  reinstall Java from https://adoptium.net" >&2
   exit 1
fi


if [ ! -f rscd-toolkit.jar ]; then
   if [ -x ./build.sh ] && command -v "$JAVAC" >/dev/null 2>&1; then
      echo "rscd-toolkit.jar is not built yet -- building it now (first run only)..."
      ./build.sh || exit 1
   else
      echo "rscd-toolkit.jar is missing, and there is no Java compiler (JDK) here" >&2
      echo "to build it with. Install a JDK (https://adoptium.net) and run this" >&2
      echo "script again; it will build the jar itself." >&2
      exit 1
   fi
fi

SERVER_ROOT="${1:-../rscd-server}"
if [ ! -d "$SERVER_ROOT" ]; then
   echo "" >&2
   echo "No rscd-server checkout at '$SERVER_ROOT'." >&2
   echo "" >&2
   echo "The toolkit edits a server's data files, so it needs to know where the" >&2
   echo "server is. Either clone the repos side by side (then the default just" >&2
   echo "works), or pass the path:  ./run.sh /path/to/rscd-server" >&2
   exit 1
fi

exec "$JAVA" -jar rscd-toolkit.jar "$SERVER_ROOT"
