# Synthetic drill only. Inputs are monotonic TimeSpan readings from the same clock.
function Measure-RecoveryObjectives {
    param(
        [Parameter(Mandatory)][TimeSpan]$Database,
        [Parameter(Mandatory)][TimeSpan]$Files,
        [Parameter(Mandatory)][TimeSpan]$Keys,
        [Parameter(Mandatory)][TimeSpan]$Stopped,
        [Parameter(Mandatory)][TimeSpan]$Verified
    )
    $limits = [ordered]@{ database = 900000; files = 86400000; keys = 86400000; download = 14400000 }
    $elapsed = [ordered]@{}
    foreach ($name in 'database','files','keys') {
        $point = @{ database = $Database; files = $Files; keys = $Keys }[$name]
        if ($point -lt [TimeSpan]::Zero -or $point -gt $Stopped) { throw "Invalid $name recovery point." }
        $elapsed[$name] = [long][Math]::Ceiling(($Stopped - $point).TotalMilliseconds)
    }
    if ($Verified -lt $Stopped) { throw 'Invalid download verification time.' }
    $elapsed.download = [long][Math]::Ceiling(($Verified - $Stopped).TotalMilliseconds)
    $over = @($limits.psbase.Keys | Where-Object { $elapsed[$_] -gt $limits[$_] })
    [pscustomobject]@{ scope = 'synthetic'; elapsedMs = $elapsed; targetMs = $limits
        exceeded = $over; withinTargets = ($over.Count -eq 0); deploymentApproved = $false }
}
