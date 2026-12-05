# SPDX-License-Identifier: AGPL-3.0-only
# Caller has verified the download and waited for the old launcher to release the destination.
function Install-VerifiedUpdate([string]$Target,[string]$Stage,[string]$Version,[string]$Log) {
    $backup=Join-Path $Stage 'previous.exe'
    $marker=Join-Path $Stage 'ready'
    $previousMarker=$env:APRSERJ64_UPDATE_READY
    $installed=$false
    try {
        [IO.File]::Replace((Join-Path $Stage 'download.exe'),$Target,$backup)
        $installed=$true
        $env:APRSERJ64_UPDATE_READY=$marker
        $new=Start-Process -FilePath $Target -PassThru
        $deadline=(Get-Date).AddMinutes(2)
        do {
            if((Test-Path -LiteralPath $marker) -and ([IO.File]::ReadAllText($marker) -ceq $Version)){
                Add-Content -LiteralPath $Log -Value "$([DateTime]::Now.ToString("o")) Confirmed startup of $Version"
                Remove-Item -LiteralPath $backup -ErrorAction SilentlyContinue
                return
            }
            if($new.HasExited){break}
            [Threading.Thread]::Sleep(250)
        } while((Get-Date) -lt $deadline)
        if(!$new.HasExited){
            & (Join-Path $env:WINDIR 'System32/taskkill.exe') /PID $new.Id /T /F | Out-Null
            if (!$new.WaitForExit(10000)) { throw 'Unable to stop the unconfirmed update for rollback' }
        }
        throw 'New version did not confirm startup'
    } catch {
        if($installed){[IO.File]::Replace($backup,$Target,(Join-Path $Stage 'failed.exe'))}
        $env:APRSERJ64_UPDATE_READY=$previousMarker
        [IO.File]::WriteAllText((Join-Path (Split-Path $Log) 'update-result.txt'),'The update did not confirm startup. The previous version was restored. '+$_.Exception.Message)
        Start-Process -FilePath $Target
        throw
    } finally {
        $env:APRSERJ64_UPDATE_READY=$previousMarker
        if(Test-Path -LiteralPath $marker){Remove-Item -LiteralPath $marker}
    }
}
