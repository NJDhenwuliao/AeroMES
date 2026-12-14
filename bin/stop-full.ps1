$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
$record=Join-Path $projectRoot 'logs\full-processes.json'
if(-not(Test-Path -LiteralPath $record)){Write-Output 'No recorded full processes.';exit 0}
foreach($item in (Get-Content -LiteralPath $record -Raw|ConvertFrom-Json)) {
    $process=Get-CimInstance Win32_Process -Filter "ProcessId = $($item.ProcessId)"
    if($process -and $process.ExecutablePath -eq $item.Executable -and $process.CommandLine.Contains($item.Jar)){Stop-Process -Id $item.ProcessId;Write-Output "Stopped $($item.Module)"}
}
