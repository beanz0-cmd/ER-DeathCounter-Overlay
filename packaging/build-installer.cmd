@echo off
setlocal EnableExtensions

rem ==========================================================================
rem  Builds the DeathCounter Windows installer (.exe) with jlink + jpackage.
rem
rem  Usage:   packaging\build-installer.cmd [version]
rem           e.g. packaging\build-installer.cmd 1.3.1
rem  Output:  target\output\DeathCounter-<version>.exe
rem
rem  Needs:   JDK 21 (with jmods), Maven, JavaFX 21 jmods, WiX Toolset 3.x.
rem           The paths below are defaults; set the variables before calling
rem           the script to override them.
rem ==========================================================================

set "APP_VERSION=%~1"
if "%APP_VERSION%"=="" set "APP_VERSION=1.3.0"

rem --- Tool locations -------------------------------------------------------
if not defined JAVA_HOME    set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
if not defined JAVAFX_JMODS set "JAVAFX_JMODS=D:\Eclipse\javafx-jmods-21.0.8"
if not defined WIX_DIR      set "WIX_DIR=C:\Tools\wix314"
rem Maven needs its full path: a quoted "mvn.cmd" found via PATH can't locate itself.
if not defined MAVEN_CMD for /f "delims=" %%M in ('where mvn.cmd 2^>nul') do if not defined MAVEN_CMD set "MAVEN_CMD=%%M"
if not defined MAVEN_CMD set "MAVEN_CMD=D:\Eclipse\apache-maven-3.10.0-rc-1-bin\apache-maven-3.10.0-rc-1\bin\mvn.cmd"
if not exist "%MAVEN_CMD%" ( echo [ERROR] Maven not found: %MAVEN_CMD% & exit /b 1 )

rem --- Installer settings ---------------------------------------------------
rem Never change the upgrade UUID: it lets new versions replace old installs.
set "UPGRADE_UUID=44656174-682d-436f-756e-746172727272"
set "VENDOR=beanZ"

rem --- Sanity checks --------------------------------------------------------
if not exist "%JAVA_HOME%\bin\jpackage.exe"       ( echo [ERROR] JDK not found: %JAVA_HOME% & exit /b 1 )
if not exist "%JAVA_HOME%\jmods\java.base.jmod"   ( echo [ERROR] JDK has no jmods folder: %JAVA_HOME% & exit /b 1 )
if not exist "%JAVAFX_JMODS%\javafx.controls.jmod" ( echo [ERROR] JavaFX jmods not found: %JAVAFX_JMODS% & exit /b 1 )
if not exist "%WIX_DIR%\candle.exe"               ( echo [ERROR] WiX 3.x not found: %WIX_DIR% & exit /b 1 )

set "PATH=%JAVA_HOME%\bin;%WIX_DIR%;%PATH%"
pushd "%~dp0.."

rem --- 1) Build the shaded jar ---------------------------------------------
echo [1/4] Building jar with Maven...
rem jpackage marks some outputs read-only, which "mvn clean" cannot delete.
if exist "target" attrib -R "target\*" /S /D >nul
call "%MAVEN_CMD%" -B -q clean package
if errorlevel 1 goto :fail

set "JAR_NAME="
for %%F in (target\*-shaded.jar) do set "JAR_NAME=%%~nxF"
if not defined JAR_NAME ( echo [ERROR] No shaded jar found in target\ & goto :fail )

rem --- 2) jpackage input folder: only the shaded jar ------------------------
echo [2/4] Preparing package input...
mkdir "target\package-input"
copy /Y "target\%JAR_NAME%" "target\package-input\" >nul
if errorlevel 1 goto :fail

rem --- 3) Custom Java runtime (JDK + JavaFX) --------------------------------
echo [3/4] Creating runtime with jlink...
jlink --module-path "%JAVA_HOME%\jmods;%JAVAFX_JMODS%" ^
      --add-modules java.desktop,java.logging,jdk.jfr,jdk.unsupported,javafx.controls ^
      --strip-debug --no-header-files --no-man-pages ^
      --output "target\runtime"
if errorlevel 1 goto :fail

rem --- 4) Installer ---------------------------------------------------------
echo [4/4] Creating installer with jpackage + WiX...
rem English installer UI regardless of the Windows language.
set "JAVA_TOOL_OPTIONS=-Duser.language=en -Duser.country=US"
jpackage --name DeathCounter --type exe ^
         --input "target\package-input" ^
         --main-jar "%JAR_NAME%" ^
         --main-class autodeathcounter.Main ^
         --runtime-image "target\runtime" ^
         --icon "packaging\DeathCounter.ico" ^
         --app-version %APP_VERSION% ^
         --vendor "%VENDOR%" ^
         --dest "target\output" ^
         --win-shortcut ^
         --win-menu ^
         --win-menu-group "DeathCounter" ^
         --win-per-user-install ^
         --win-dir-chooser ^
         --win-upgrade-uuid %UPGRADE_UUID%
set "JPACKAGE_RESULT=%errorlevel%"
set "JAVA_TOOL_OPTIONS="
if not "%JPACKAGE_RESULT%"=="0" goto :fail

echo.
echo Done: %CD%\target\output\DeathCounter-%APP_VERSION%.exe
popd
exit /b 0

:fail
echo.
echo [ERROR] Build failed.
popd
exit /b 1
