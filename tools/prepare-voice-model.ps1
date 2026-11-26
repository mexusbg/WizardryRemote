$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$modelName = 'vosk-model-small-en-us-0.15'
$expectedHash = '30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498'
$downloadFolder = Join-Path $projectRoot 'build\voice-downloads'
New-Item -ItemType Directory -Force $downloadFolder | Out-Null
$archive = Join-Path $downloadFolder "$modelName.zip"
if (!(Test-Path -LiteralPath $archive)) {
    Invoke-WebRequest "https://alphacephei.com/vosk/models/$modelName.zip" -OutFile $archive
}
if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expectedHash) {
    throw 'Voice-model checksum mismatch. No model was installed.'
}
Expand-Archive -LiteralPath $archive -DestinationPath $downloadFolder -Force
$modelTarget = Join-Path $projectRoot 'app\voice-assets\model-en-us'
New-Item -ItemType Directory -Force $modelTarget | Out-Null
Get-ChildItem -LiteralPath (Join-Path $downloadFolder $modelName) | Copy-Item -Destination $modelTarget -Recurse -Force
Set-Content -LiteralPath (Join-Path $modelTarget 'uuid') -Value 'vosk-small-en-us-0.15-wizardry-1' -NoNewline
Write-Output 'Verified offline English model is ready for packaging.'
