@echo off
cd /d "%~dp0"
title enaverse analytics
"%~dp0runtime\python.exe" "%~dp0analytics_app.py"
if errorlevel 1 pause
