$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/measure-objectives.ps1"

$boundary = @{
    Database = [TimeSpan]::FromMinutes(1425)
    Files = [TimeSpan]::Zero
    Keys = [TimeSpan]::Zero
    Stopped = [TimeSpan]::FromDays(1)
    Verified = [TimeSpan]::FromHours(28)
}
$result = Measure-RecoveryObjectives @boundary
if (!$result.withinTargets -or $result.exceeded.Count -or $result.deploymentApproved) {
    throw 'The exact objective boundaries must pass without approving deployment.'
}
foreach ($name in 'Database','Files','Keys','Verified') {
    $sample = $boundary.Clone()
    $expected = $name.ToLowerInvariant()
    if ($name -eq 'Verified') {
        $sample.Verified += [TimeSpan]::FromTicks(1)
        $expected = 'download'
    } else {
        foreach ($key in $boundary.psbase.Keys) {
            if ($key -ne $name) { $sample[$key] += [TimeSpan]::FromTicks(1) }
        }
    }
    $result = Measure-RecoveryObjectives @sample
    if ($result.withinTargets -or ($result.exceeded -join ',') -ne $expected) {
        throw "Expected only $expected to exceed its target."
    }
}
foreach ($name in 'Database','Files','Keys','Verified') {
    $sample = $boundary.Clone()
    $sample[$name] = if ($name -eq 'Verified') { [TimeSpan]::Zero } else { $boundary.Verified }
    try {
        Measure-RecoveryObjectives @sample | Out-Null
    } catch {
        if ($_.Exception.Message -like 'Invalid *') { continue }
        throw
    }
    throw "Invalid $name chronology accepted."
}
Write-Output 'Recovery objective boundary and chronology checks passed.'
