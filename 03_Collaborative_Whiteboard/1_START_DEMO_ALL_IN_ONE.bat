@echo off
setlocal
cd /d "%~dp0"
title Starting Collaborative Whiteboard Demo (Server + Rahim, Karim, Nayeem)...

echo ====================================================================
echo   COLLABORATIVE WHITEBOARD ^& CHAT  -  ONE-CLICK 3-USER DEMO
echo ====================================================================
echo.
echo [1/4] Compiling Java files (takes a few seconds)...
call "%~dp0scripts\compile.bat"
if errorlevel 1 (
    echo.
    echo [ERROR] Compile failed. Please read the message above.
    pause
    exit /b 1
)

echo [2/4] Starting Whiteboard Server Control Panel (port 5250)...
start "" javaw -cp bin com.ds.whiteboard.server.WhiteboardServer --port 5250

timeout /t 2 /nobreak >nul

echo [3/4] Opening Rahim (Owner) creating "Project Whiteboard - NSTU" (NSTU-01)...
start "" javaw -cp bin com.ds.whiteboard.Main --host 127.0.0.1 --port 5250 --auto-user Rahim --auto-pass 1234 --auto-create-code NSTU-01 --auto-create-name "Project Whiteboard - NSTU" --x 20 --y 20

timeout /t 2 /nobreak >nul

echo [4/4] Opening Karim and Nayeem joining NSTU-01...
start "" javaw -cp bin com.ds.whiteboard.Main --host 127.0.0.1 --port 5250 --auto-user Karim --auto-pass 1234 --auto-join-code NSTU-01 --x 180 --y 70
start "" javaw -cp bin com.ds.whiteboard.Main --host 127.0.0.1 --port 5250 --auto-user Nayeem --auto-pass 1234 --auto-join-code NSTU-01 --x 340 --y 120

echo.
echo Done! Server + 3 user windows (Rahim, Karim, Nayeem) are opening now.
timeout /t 3 /nobreak >nul
