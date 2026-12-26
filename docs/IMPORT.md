# Import baseline

The actual local Android and ESP32 source trees were copied without applying the failed v4 patch.
The original directories, Git history, SD data and SDK installations stay untouched.
Android version: see android/app/build.gradle.kts.
Firmware target: see firmware/platformio.ini; environment esp32s3_lcd147.
Generated dependencies are rebuilt; license notices from firmware are preserved.
No full device build or flash is performed by the importer.
