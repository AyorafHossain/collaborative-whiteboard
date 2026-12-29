@echo off
rem ---------------------------------------------------------------
rem  Shared compile step using RELATIVE paths + -sourcepath so
rem  spaces in folder names ("DS LAB PROJECTS") never break javac.
rem ---------------------------------------------------------------
cd /d "%~dp0.."

where javac >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Java JDK was not found on this computer.
    echo         Please install JDK 17 or newer, then try again.
    exit /b 1
)

if not exist "bin" mkdir "bin"
javac -encoding UTF-8 -d bin -sourcepath src ^
    src\com\ds\whiteboard\server\WhiteboardServer.java ^
    src\com\ds\whiteboard\Main.java ^
    src\com\ds\whiteboard\tools\WhiteboardSelfTest.java
exit /b %errorlevel%
