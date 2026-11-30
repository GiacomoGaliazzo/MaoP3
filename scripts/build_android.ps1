param(
    [string]$SdkRoot = '',
    [string]$ApplicationId = ''
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$buildScript = Join-Path $projectRoot 'android\build_apk.py'
$pythonArgs = @($buildScript)
if ($SdkRoot) { $pythonArgs += @('--sdk', $SdkRoot) }
if ($ApplicationId) { $pythonArgs += @('--application-id', $ApplicationId) }
if (Get-Command py -ErrorAction SilentlyContinue) {
    & py -3 @pythonArgs
} elseif (Get-Command python -ErrorAction SilentlyContinue) {
    & python @pythonArgs
} else {
    throw 'Installare Python 3 e riaprire PowerShell.'
}
if ($LASTEXITCODE -ne 0) { throw "Compilazione Android fallita ($LASTEXITCODE)." }
Write-Host 'APK firmato disponibile in dist\android.'
Write-Host 'Conservare privatamente android\.private-signing per gli aggiornamenti.'
