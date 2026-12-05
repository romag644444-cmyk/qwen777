@echo off
chcp 65001 >nul
echo === Сборка WarpVPN.exe ===
python -m pip install --upgrade pip
python -m pip install pyinstaller "qrcode[pil]"
python -m PyInstaller --onefile --noconsole --uac-admin --name WarpVPN warp_generator.py
echo.
echo Готово! Файл: dist\WarpVPN.exe
pause
