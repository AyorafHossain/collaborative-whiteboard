@echo off
setlocal
cd /d "%~dp0"
title Collaborative Whiteboard - Automated Verification Tests

call "%~dp0scripts\compile.bat"
if errorlevel 1 (
    echo.
    echo [ERROR] Compile failed. Please read the message above.
    pause
    exit /b 1
)

echo ====================================================================
echo   RUNNING AUTOMATED VERIFICATION SUITE (W-01 .. W-10)
echo ====================================================================
echo.
java -cp bin com.ds.whiteboard.tools.WhiteboardSelfTest
echo.
pause
