@echo off
rem Runs Cake. Java 24 or later is required (JAVA_HOME is used first, then java on PATH).
setlocal
set "CAKE_LIB=%~dp0..\lib"
set "CAKE_JAVA=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "CAKE_JAVA=%JAVA_HOME%\bin\java.exe"
if not "%CAKE_JAVA%"=="java" goto run
where java >nul 2>nul
if errorlevel 1 (
    echo Java was not found. Install Java 24 or later, and add it to PATH or set JAVA_HOME. 1>&2
    exit /b 1
)
:run
"%CAKE_JAVA%" -Xss8m -cp "%CAKE_LIB%\launcher.jar;%CAKE_LIB%\cake.jar;%CAKE_LIB%\kotlin-stdlib.jar" org.crpth.cake.launcher.Launcher %*
exit /b %errorlevel%
