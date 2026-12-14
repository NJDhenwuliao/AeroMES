$ErrorActionPreference='Stop'
$extensionRoot=Split-Path $PSScriptRoot -Parent
$records=@(Get-ChildItem -LiteralPath (Join-Path $extensionRoot 'logs') -Filter '*process*.json' -File)
foreach($record in $records){
foreach($entry in (Get-Content -LiteralPath $record.FullName -Raw | ConvertFrom-Json)){
    $scriptPath=[System.IO.Path]::GetFullPath($entry.Script)
    if(-not $scriptPath.StartsWith($extensionRoot+[System.IO.Path]::DirectorySeparatorChar,[System.StringComparison]::OrdinalIgnoreCase)){throw 'Recorded script outside extensions; refusing to stop.'}
    $current=Get-CimInstance Win32_Process -Filter "ProcessId = $($entry.ProcessId)"
    if($current -and $current.ExecutablePath -eq $entry.Executable -and $current.CommandLine.Contains($scriptPath)){
        Stop-Process -Id $entry.ProcessId
        Write-Output "Stopped extension $($entry.Name)"
    }
}
}
