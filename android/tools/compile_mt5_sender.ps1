# CI tooling only. Installs the official compiler on an ephemeral Windows runner.
# No account creation/login, no EA attachment, no broker credentials or trading.
$ErrorActionPreference = 'Stop'
$report = Join-Path $env:GITHUB_WORKSPACE 'mt5-compiler-report'
New-Item -ItemType Directory -Force $report | Out-Null
$setup = Join-Path $env:RUNNER_TEMP 'mt5setup.exe'
$install = Join-Path $env:RUNNER_TEMP 'enaverse-mt5-compiler'
$download = 'https://download.terminal.free/cdn/web/metaquotes.ltd/mt5/mt5setup.exe'
Invoke-WebRequest -Uri $download -OutFile $setup -TimeoutSec 90
$signature = Get-AuthenticodeSignature $setup
if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch 'MetaQuotes') {
    throw 'Official installer publisher verification failed'
}
@{download=$download;sha256=(Get-FileHash $setup -Algorithm SHA256).Hash;publisher=$signature.SignerCertificate.Subject;source_sha=$env:GITHUB_SHA} |
    ConvertTo-Json | Set-Content (Join-Path $report 'installer.json')
$process = Start-Process -FilePath $setup -ArgumentList @('/auto', "/path:`"$install`"") -PassThru
if (-not $process.WaitForExit(240000)) { Stop-Process -Id $process.Id -Force; throw 'MT5 installer timed out' }
Get-Process terminal64 -ErrorAction SilentlyContinue | Stop-Process -Force
$editor = Join-Path $install 'metaeditor64.exe'
if (-not (Test-Path $editor)) { throw 'MetaEditor not installed; no compilation result' }
$editorSignature = Get-AuthenticodeSignature $editor
if ($editorSignature.Status -ne 'Valid' -or $editorSignature.SignerCertificate.Subject -notmatch 'MetaQuotes') { throw 'Compiler publisher verification failed' }
@{version=(Get-Item $editor).VersionInfo.FileVersion;sha256=(Get-FileHash $editor -Algorithm SHA256).Hash;publisher=$editorSignature.SignerCertificate.Subject;scope='Compilation only; not Android/Wine or live broker verification'} |
    ConvertTo-Json | Set-Content (Join-Path $report 'compiler.json')
$template = Get-Content 'android/app/src/main/assets/mt5/EnaverseQuotes.mq5' -Raw
foreach ($mode in @('true','false','portable')) {
    $name = "EnaverseQuotes-$mode"
    $source = Join-Path $report "$name.mq5"
    $rendered = $template.Replace('@TOKEN@',('a' * 64)).Replace('@PORT@','17835').Replace('@SERVER@','Fixture-Demo').Replace('@DEMO@',$mode)
    if ($mode -eq 'portable') {
        $rendered = $template.Replace('@TOKEN@','').Replace('@PORT@','0').Replace('@SERVER@','').Replace('@DEMO@','true')
    }
    [IO.File]::WriteAllText($source,$rendered,[Text.UTF8Encoding]::new($true))
    $compile = Start-Process -FilePath $editor -ArgumentList @("/compile:`"$source`"",'/log') -PassThru
    if (-not $compile.WaitForExit(60000)) { Stop-Process -Id $compile.Id -Force; throw 'MetaEditor timed out' }
    $log = Join-Path $report "$name.log"
    if (-not (Test-Path $log)) { throw 'Compiler log missing' }
    $result = Get-Content $log -Raw
    Write-Output $result
    if ($result -notmatch '\b0 errors, 0 warnings\b') { throw 'MQL5 compilation did not pass cleanly' }
    $binary = Join-Path $report "$name.ex5"
    if (-not (Test-Path $binary) -or (Get-Item $binary).Length -eq 0) { throw 'Compiled sender missing' }
}
@{compiled=$true;configurations=3;broker_connected=$false;phone_runtime_verified=$false;sender_executed=$false} |
    ConvertTo-Json | Set-Content (Join-Path $report 'result.json')
