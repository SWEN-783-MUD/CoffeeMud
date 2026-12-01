@echo off
setlocal
REM Run from the repository root even when launched from another directory.
cd /d "%~dp0"

REM Prefer JAVA_HOME so this launcher uses the configured JDK.
set "JAVA_EXE=java"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"

REM Enable prototype encounters only in the area named New Area.
"%JAVA_EXE%" "-Dcoffeemud.encounterArea=New Area" -Djava.awt.headless=true -Xmx512m -classpath ".;lib/js.jar;lib/jzlib.jar" com.planet_ink.coffee_mud.application.MUD "Prototype"
exit /b %ERRORLEVEL%
