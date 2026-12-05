@echo off
setlocal
cd /d "%~dp0"

rem ============================================================
rem  Drop a PDF onto this file, or double-click and paste its path.
rem  Output: <same name>.json next to the PDF (import it in the app:
rem  Library -> + -> Bank file).
rem ============================================================

set "PDF=%~1"
if "%PDF%"=="" (
    echo.
    echo Drag the PDF onto this window, or paste its full path below.
    set /p "PDF=PDF path: "
)

if not exist "%PDF%" (
    echo.
    echo [ERROR] file not found: %PDF%
    pause
    exit /b 1
)

echo.
echo === OCR: %PDF%
echo.

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0ocr2json.ps1" -Pdf "%PDF%"

echo.
if errorlevel 1 (
    echo [FAILED] see the error above.
) else (
    echo [OK] JSON generated. Send it to your phone, then import it in the app.
)
pause
