param([Parameter(Mandatory)][string]$Target,[Parameter(Mandatory)][int]$LauncherId,
      [Parameter(Mandatory)][string]$Current,[Parameter(Mandatory)][string]$ReleaseApi)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
Add-Type -AssemblyName System.Windows.Forms
$stage = $PSScriptRoot
$ready = Join-Path $stage 'ready'
$backup = Join-Path $stage 'previous.exe'
$download = Join-Path $stage 'download.exe'
$log = Join-Path (Split-Path $Target) 'logs/update.log'
$installed = $false
$closed = $false
. (Join-Path $stage 'install-verified-update.ps1')
function Notice([string]$message) {
    [Windows.Forms.MessageBox]::Show($message, 'APRSERJ64 Update') | Out-Null
}
try {
    if ($ReleaseApi -ine 'https://api.github.com/repos/kj4dxk/APRSERJ64/releases/latest') {throw 'Use the official APRSERJ64 stable-release endpoint'}
    Set-Content -LiteralPath (Join-Path $stage 'status') -Value 'Checking GitHub'
    # Open the original process handle before network work, preventing PID-reuse races.
    $old = Get-Process -Id $LauncherId -ErrorAction SilentlyContinue
    if (!$old) { return }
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
    $reply = [Windows.Forms.MessageBox]::Show("Install $version and restart APRSERJ64?`n`n$($release.body)", 'APRSERJ64 Update','YesNo')
    if ($reply -ne 'Yes') { return }
    Write-Host "Downloading APRSERJ64 $version..."
    Set-Content -LiteralPath (Join-Path $stage 'status') -Value "Downloading $version"
    Add-Type -AssemblyName System.Net.Http
    $http = New-Object Net.Http.HttpClient
    $http.Timeout = [TimeSpan]::FromMinutes(10)
    $response = $null; $stream = $null; $output = $null
    try {
        $response = $http.GetAsync($url,[Net.Http.HttpCompletionOption]::ResponseHeadersRead).GetAwaiter().GetResult()
        $null = $response.EnsureSuccessStatusCode()
        $stream = $response.Content.ReadAsStreamAsync().GetAwaiter().GetResult()
        $output = [IO.File]::Create($download)
        $buffer = New-Object byte[] 131072
        $bytes = 0L; $last = [DateTime]::MinValue
        while ($true) {
            $pending = $stream.ReadAsync($buffer,0,$buffer.Length)
            $deadline = [DateTime]::UtcNow.AddSeconds(30)
            while (!$pending.Wait(500)) {
                if ($old.HasExited) { Add-Content -LiteralPath $log -Value 'Update cancelled: application closed during download'; return }
                if ([DateTime]::UtcNow -ge $deadline) { throw 'Download stalled for 30 seconds. Check your connection and try Update again.' }
            }
            $read = $pending.GetAwaiter().GetResult()
            if ($read -eq 0) { break }
            if ($old.HasExited) { Add-Content -LiteralPath $log -Value 'Update cancelled: application closed during download'; return }
            $output.Write($buffer,0,$read); $bytes += $read
            if (([DateTime]::UtcNow-$last).TotalSeconds -ge 1) {
                Set-Content -LiteralPath (Join-Path $stage 'status') -Value ("Downloading {0}: {1:N1} MiB" -f $version,($bytes/1MB))
                $last = [DateTime]::UtcNow
            }
        }
    } finally {
        if ($output) {$output.Dispose()}; if ($stream) {$stream.Dispose()}
        if ($response) {$response.Dispose()}; $http.Dispose()
    }
    if ((Get-FileHash -LiteralPath $download).Hash -ne $asset[0].digest.Substring(7) -or
        (Get-Item -LiteralPath $download).VersionInfo.ProductVersion -cne $version) { throw 'Downloaded executable failed verification' }
    if ($old.HasExited) { Add-Content -LiteralPath $log -Value 'Update cancelled: application closed before installation'; return }
    [IO.File]::WriteAllText((Join-Path $stage 'restart'),'')
    if (!$old.WaitForExit(90000)) { throw 'Timed out waiting for APRSERJ64 to close' }
    Install-VerifiedUpdate $Target $stage $version $log
} catch {
    Add-Content -LiteralPath $log -Value "$(Get-Date -Format o) $($_.Exception.Message)"
    Notice "Update failed: $($_.Exception.Message)"
} finally {
    foreach ($name in 'download.exe','restart','failed.exe','status','install-verified-update.ps1') {
        $file = Join-Path $stage $name
        if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
    }
    if (!(Test-Path -LiteralPath $backup)) {
        Remove-Item -LiteralPath $PSCommandPath
        [IO.Directory]::Delete($stage)
    }
}
