@echo off
setlocal
cd /d "%~dp0"
title Starting Collaborative Whiteboard Server...

call "%~dp0scripts\compile.bat"
if errorlevel 1 (
    echo.
    echo [ERROR] Compile failed. Please read the message above.
    pause
    exit /b 1
)

start "" javaw -cp bin com.ds.whiteboard.server.WhiteboardServer --port 5250
