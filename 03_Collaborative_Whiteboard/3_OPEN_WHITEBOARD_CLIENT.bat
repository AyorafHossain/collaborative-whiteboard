@echo off
setlocal
cd /d "%~dp0"
title Opening Collaborative Whiteboard Client...

rem Optional: pass server laptop IP, e.g.  3_OPEN_WHITEBOARD_CLIENT.bat 192.168.0.105
set "HOST=%~1"
if "%HOST%"=="" set "HOST=127.0.0.1"

call "%~dp0scripts\compile.bat"
if errorlevel 1 (
    echo.
    echo [ERROR] Compile failed. Please read the message above.
    pause
    exit /b 1
)

start "" javaw -cp bin com.ds.whiteboard.Main --host %HOST% --port 5250
