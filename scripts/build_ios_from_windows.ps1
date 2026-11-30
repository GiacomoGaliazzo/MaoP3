param(
    [Parameter(Mandatory = $true)][string]$Repository,
    [ValidateSet('simulator','unsigned-device','ipa')][string]$Mode = 'simulator',
    [string]$BundleId = 'it.paolo.maop3',
    [string]$TeamId = '',
    [ValidateSet('app-store-connect','release-testing','debugging')][string]$ExportMethod = 'app-store-connect',
    [switch]$UploadTestFlight
)
$ErrorActionPreference = 'Stop'
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'Installare GitHub CLI e completare gh auth login.' }
if ($Mode -eq 'ipa' -and -not $TeamId) { throw 'Per una IPA firmata occorre -TeamId.' }
if ($UploadTestFlight -and ($Mode -ne 'ipa' -or $ExportMethod -ne 'app-store-connect')) {
    throw 'TestFlight richiede -Mode ipa -ExportMethod app-store-connect.'
}
$upload = if ($UploadTestFlight) { 'true' } else { 'false' }
& gh workflow run ios.yml --repo $Repository --ref main `
    -f "mode=$Mode" -f "bundle_id=$BundleId" -f "team_id=$TeamId" `
    -f "export_method=$ExportMethod" -f "upload_testflight=$upload"
if ($LASTEXITCODE -ne 0) { throw 'Avvio del workflow iOS non riuscito.' }
Write-Host 'Compilazione richiesta sul Mac di GitHub. Aprire Actions per seguire il risultato.'
& gh run list --repo $Repository --workflow ios.yml --limit 3
Write-Host 'Per scaricare: gh run download NUMERO_RUN --repo PROPRIETARIO/MaoP3 --dir .\dist\ios'
