# Compila el APK firmado (misma llave que GitHub, para poder actualizar encima).
# Uso (desde PowerShell en esta carpeta):   .\build.ps1
$ErrorActionPreference = "Stop"
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.20.101-hotspot"
if (-not (Test-Path "$PSScriptRoot\keystore.properties")) { throw "Falta keystore.properties (llave de firma)" }
& "$PSScriptRoot\gradlew.bat" testReleaseUnitTest assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw "Las pruebas o la compilación fallaron" }
$apk = Join-Path $PSScriptRoot "app\build\outputs\apk\release\app-release.apk"
Copy-Item $apk (Join-Path $PSScriptRoot "R1ProViewer.apk") -Force
Write-Host "`nListo: $PSScriptRoot\R1ProViewer.apk"
