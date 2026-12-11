@echo off
setlocal enabledelayedexpansion
::
SET "SCRIPT_PATH=%~dp0"
SET "PROJECT_ROOT=%SCRIPT_PATH%..\..\.."
SET /P PACKAGE_NAME=< "%PROJECT_ROOT%\scripts\debug\package_id.txt"
::
where adb >NUL: 2>&1 || (echo [ERROR] adb is missing. Please install it first. Stop. & goto :eof)
::
echo [INFO] Looking for app [%PACKAGE_NAME%]
SET PID=
FOR /F "delims=" %%I IN ('adb shell pidof %PACKAGE_NAME%') DO SET PID=--pid=%%I
IF NOT DEFINED PID echo [ERROR] Syncthing-Fork DEBUG is NOT installed or NOT running. & FOR /F "delims=" %%I IN ('adb shell pidof %PACKAGE_NAME:.debug=%') DO SET PID=--pid=%%I
IF NOT DEFINED PID echo [ERROR] Syncthing-Fork RELEASE is NOT installed or NOT running.
::
IF DEFINED PID echo [INFO] Found %PID%
timeout /nobreak 2 >NUL:
adb logcat %PID% *:V | findstr /i /v /c:"EGL_emulation" /c:"D HWUI" /c:"TrafficStats" /c:"E Volley" /c:"WindowOnBackDispatcher"
::
goto :eof
