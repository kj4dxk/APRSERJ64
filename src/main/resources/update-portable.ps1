param([Parameter(Mandatory)][string]$Target,[Parameter(Mandatory)][int]$LauncherId,
      [Parameter(Mandatory)][string]$Current,[Parameter(Mandatory)][string]$ReleaseApi)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$stage = $PSScriptRoot
$ready = Join-Path $stage 'ready'
$backup = Join-Path $stage 'previous.exe'
$download = Join-Path $stage 'download.exe'
$log = Join-Path (Split-Path $Target) 'logs/update.log'
$installed = $false
$closed = $false
. (Join-Path $stage 'install-verified-update.ps1')
function Notice([string]$message) {
    [IO.File]::WriteAllText((Join-Path $stage 'notice'),$message)
    if ($old -and $old.HasExited) { [IO.File]::WriteAllText((Join-Path (Split-Path $log) 'update-result.txt'),$message) }
}
try {
    if ($ReleaseApi -ine 'https://api.github.com/repos/kj4dxk/APRSERJ64/releases/latest') {throw 'Use the official APRSERJ64 stable-release endpoint'}
    Set-Content -LiteralPath (Join-Path $stage 'status') -Value 'Checking GitHub'
    # Open the original process handle before network work, preventing PID-reuse races.
    try { $old = [Diagnostics.Process]::GetProcessById($LauncherId) } catch { return }
    $null = $old.Handle
    $release = Invoke-RestMethod -Uri $ReleaseApi -TimeoutSec 30
    $version = [string]$release.tag_name
    if ($release.draft -or $release.prerelease -or $version -notmatch '^\d{4}\.\d{2}\.\d{2}\.\d{4}$') { throw 'Invalid stable release' }
    if ([string]::CompareOrdinal($Current,$version) -ge 0) {
        Notice "No newer stable release is available.`n`nInstalled: $Current`nLatest on GitHub: $version"
        return
    }
    $asset = @($release.assets | Where-Object name -eq 'APRSERJ64.exe')
    $url = "https://github.com/kj4dxk/APRSERJ64/releases/download/$version/APRSERJ64.exe"
    if ($asset.Count -ne 1 -or $asset[0].browser_download_url -cne $url -or $asset[0].digest -notmatch '^sha256:[a-f0-9]{64}$') { throw 'Release executable or checksum missing' }
    [IO.File]::WriteAllText((Join-Path $stage 'confirm'),$version)
    Set-Content -LiteralPath (Join-Path $stage 'status') -Value "Update $version is available."
    while (![IO.File]::Exists((Join-Path $stage 'decision'))) {
        if ($old.HasExited -or [IO.File]::Exists((Join-Path $stage 'cancel'))) { return }
        [Threading.Thread]::Sleep(100)
    }
    $reply = [IO.File]::ReadAllText((Join-Path $stage 'decision')).Trim()
    [IO.File]::Delete((Join-Path $stage 'confirm'))
    if ($reply -cne 'yes') { Notice 'Update cancelled.'; return }
    Write-Host "Downloading APRSERJ64 $version..."
    Set-Content -LiteralPath (Join-Path $stage 'status') -Value "Downloading $version"
    Add-Type -AssemblyName System.Net.Http
    $http = New-Object Net.Http.HttpClient
    $http.Timeout = [TimeSpan]::FromSeconds(30)
    $response = $null; $stream = $null; $output = $null
    try {
        $response = $http.GetAsync($url,[Net.Http.HttpCompletionOption]::ResponseHeadersRead).GetAwaiter().GetResult()
        $null = $response.EnsureSuccessStatusCode()
        $expected = $response.Content.Headers.ContentLength
        $stream = $response.Content.ReadAsStreamAsync().GetAwaiter().GetResult()
        $output = [IO.File]::Create($download)
        $buffer = New-Object byte[] 131072
        $bytes = 0L; $last = [DateTime]::MinValue
        while ($true) {
            $pending = $stream.ReadAsync($buffer,0,$buffer.Length)
            $deadline = [DateTime]::UtcNow.AddSeconds(30)
            while (!$pending.Wait(500)) {
                if ($old.HasExited -or [IO.File]::Exists((Join-Path $stage 'cancel'))) { Add-Content -LiteralPath $log -Value 'Update cancelled: application closed during download'; return }
                if ([DateTime]::UtcNow -ge $deadline) { throw 'Download stalled for 30 seconds. Check your connection and try Update again.' }
            }
            $read = $pending.GetAwaiter().GetResult()
            if ($read -eq 0) { break }
            if ($old.HasExited -or [IO.File]::Exists((Join-Path $stage 'cancel'))) { Add-Content -LiteralPath $log -Value 'Update cancelled: application closed during download'; return }
            $output.Write($buffer,0,$read); $bytes += $read
            if (([DateTime]::UtcNow-$last).TotalSeconds -ge 1) {
                $progressText = "Downloading {0}: {1:N1} MiB" -f $version,($bytes/1MB)
                if ($expected -gt 0) { $progressText += " of {0:N1} MiB ({1:P0})" -f ($expected/1MB),($bytes/$expected) }
                Set-Content -LiteralPath (Join-Path $stage 'status') -Value $progressText
                $last = [DateTime]::UtcNow
            }
        }
    } finally {
        if ($output) {$output.Dispose()}; if ($stream) {$stream.Dispose()}
        if ($response) {$response.Dispose()}; $http.Dispose()
    }
    if ($null -ne $expected -and $bytes -ne $expected) {throw 'Download incomplete. Try Update again.'}
    Set-Content -LiteralPath (Join-Path $stage 'status') -Value 'Verifying downloaded executable…'
    $sha = [Security.Cryptography.SHA256]::Create()
    $file = [IO.File]::OpenRead($download)
    try { $hash = [BitConverter]::ToString($sha.ComputeHash($file)).Replace('-','').ToLowerInvariant() }
    finally { $file.Dispose(); $sha.Dispose() }
    if ($hash -cne $asset[0].digest.Substring(7) -or
        [Diagnostics.FileVersionInfo]::GetVersionInfo($download).ProductVersion -cne $version) { throw 'Downloaded executable failed verification' }
    if ($old.HasExited -or [IO.File]::Exists((Join-Path $stage 'cancel'))) { Add-Content -LiteralPath $log -Value 'Update cancelled: application closed before installation'; return }
    [IO.File]::WriteAllText((Join-Path $stage 'restart'),'')
    while (![IO.File]::Exists((Join-Path $stage 'activate'))) {
        if ($old.HasExited -or [IO.File]::Exists((Join-Path $stage 'cancel'))) {return}
        [Threading.Thread]::Sleep(100)
    }
    if (!$old.WaitForExit(90000)) { throw 'Timed out waiting for APRSERJ64 to close' }
    if ([IO.File]::Exists((Join-Path $stage 'cancel'))) {return}
    $sha = [Security.Cryptography.SHA256]::Create()
    $file = [IO.File]::OpenRead($download)
    try { $finalHash = [BitConverter]::ToString($sha.ComputeHash($file)).Replace('-','').ToLowerInvariant() }
    finally { $file.Dispose(); $sha.Dispose() }
    if ($finalHash -cne $hash) {throw 'Update changed after verification. Check for updates again.'}
    $installStarted = $true
    Install-VerifiedUpdate $Target $stage $version $log
} catch {
    Add-Content -LiteralPath $log -Value "$([DateTime]::Now.ToString("o")) $($_.Exception.Message)"
    Notice "Update failed: $($_.Exception.Message) Check for updates to retry."
    if ($old -and $old.HasExited -and !$installStarted -and [IO.File]::Exists((Join-Path $stage 'activate'))) {
        Start-Process -FilePath $Target
    }
} finally {
    foreach ($name in 'download.exe','activate','restart','failed.exe','install-verified-update.ps1','install.ps1') {
        $file = Join-Path $stage $name
        if ([IO.File]::Exists($file)) { [IO.File]::Delete($file) }
    }
    if ($old -and $old.HasExited -and ![IO.File]::Exists($backup)) {
        foreach ($name in 'confirm','decision','cancel','notice','status') {
            $file=Join-Path $stage $name
            if([IO.File]::Exists($file)){[IO.File]::Delete($file)}
        }
        try {[IO.Directory]::Delete($stage)} catch {}
    }
}
