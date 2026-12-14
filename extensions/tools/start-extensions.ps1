param([switch]$WithoutAgent,[switch]$WithoutException,[switch]$WithSupply,[switch]$WithMessaging)
$ErrorActionPreference='Stop'
$extensionRoot=Split-Path $PSScriptRoot -Parent
$pythonPath=(Get-Command python -ErrorAction Stop).Source
$agentPython=Join-Path $extensionRoot 'agent-service\.venv\Scripts\python.exe'
if(-not $WithoutAgent -and -not(Test-Path -LiteralPath $agentPython)){throw 'Install extensions/agent-service/requirements.txt in its .venv first.'}
$terminal=Join-Path $extensionRoot 'tools\serve_terminal.py'
$agent=Join-Path $extensionRoot 'agent-service\server.py'
if(-not $WithoutException -or $WithSupply){
    $jdk=if($env:EXT_JAVA_HOME){$env:EXT_JAVA_HOME}else{$env:JAVA_HOME}
    if(-not $jdk){throw 'Set JAVA_HOME to a JDK 17 directory.'}
    $javaPath=Join-Path $jdk 'bin\java.exe'
    if(-not(Test-Path -LiteralPath $javaPath)){throw 'JDK 17 not found.'}
    if(-not $env:JWT_SECRET -or $env:JWT_SECRET.Length -lt 32){throw 'Set the same JWT_SECRET as the MES (at least 32 characters).'}
    if(-not $env:EXT_DB_PORT){$env:EXT_DB_PORT=if($env:DB_PORT){$env:DB_PORT}else{'15432'}}
    if(-not $env:SUPPLY_DB_PORT){$env:SUPPLY_DB_PORT=if($env:DB_PORT){$env:DB_PORT}else{'15432'}}
}
if(-not $WithoutException -and -not $env:EXT_DB_PASSWORD){throw 'Set EXT_DB_PASSWORD.'}
if($WithSupply -and -not $env:SUPPLY_DB_PASSWORD){throw 'Set SUPPLY_DB_PASSWORD.'}
if($WithMessaging -and -not $env:EXT_MQ_PASSWORD){throw 'Set EXT_MQ_PASSWORD before enabling messaging.'}
$index=Join-Path $extensionRoot 'terminal-web\dist\index.html'
if(-not(Test-Path -LiteralPath $index)){throw 'Run npm run build in extensions/terminal-web first.'}
$latestSource=Get-ChildItem -LiteralPath (Join-Path $extensionRoot 'terminal-web\src') -Recurse -File | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
if($latestSource.LastWriteTimeUtc -gt (Get-Item -LiteralPath $index).LastWriteTimeUtc){throw 'Terminal source changed. Run npm run build before starting.'}
$serviceList=@([pscustomobject]@{Name='terminal';Port=5175;Script=$terminal})
if(-not $WithoutAgent){$serviceList+= [pscustomobject]@{Name='agent';Port=8092;Script=$agent}}
if(-not $WithoutException){
    $jar=Join-Path $extensionRoot 'exception-service\target\exception-service.jar'
    if(-not(Test-Path -LiteralPath $jar)){throw 'Build extensions/exception-service with JDK17 first.'}
    $serviceList+= [pscustomobject]@{Name='exception';Port=8091;Script=$jar}
}
if($WithSupply){
    $supplyJar=Join-Path $extensionRoot 'supply-service\target\supply-service.jar'
    if(-not(Test-Path -LiteralPath $supplyJar)){throw 'Build extensions/supply-service first.'}
    $serviceList+=[pscustomobject]@{Name='supply';Port=8094;Script=$supplyJar}
}
$listeners=[System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
$busy=@($listeners | Where-Object {$_.Port -in $serviceList.Port} | Select-Object -ExpandProperty Port -Unique)
if($busy.Count){throw "Extension ports in use: $($busy -join ', '). Existing processes were not stopped."}
$logRoot=Join-Path $extensionRoot 'logs'
New-Item -ItemType Directory -Path $logRoot -Force | Out-Null
$record=Join-Path $logRoot 'extension-processes.json'
$started=@()
$priorMqEnabled=$env:EXT_MQ_ENABLED
if($WithMessaging){$env:EXT_MQ_ENABLED='true'}
try {
    foreach($service in $serviceList){
        if($service.Name -in @('exception','supply')){
            $runtimeRoot=Join-Path $logRoot 'runtime'
            New-Item -ItemType Directory -Force -Path $runtimeRoot | Out-Null
            $runtimeJar=Join-Path $runtimeRoot ($service.Name+'-'+[guid]::NewGuid().ToString()+'.jar')
            Copy-Item -LiteralPath $service.Script -Destination $runtimeJar
            $service.Script=$runtimeJar
        }
        $executable=if($service.Name -in @('exception','supply')){$javaPath}elseif($service.Name -eq 'agent'){$agentPython}else{$pythonPath}
        $arguments=if($service.Name -in @('exception','supply')){@('-Xms64m','-Xmx256m','-jar',('"'+$service.Script+'"'))}else{@('-u',('"'+$service.Script+'"'))}
        $process=Start-Process -FilePath $executable -ArgumentList $arguments -WorkingDirectory $extensionRoot -WindowStyle Hidden -RedirectStandardOutput (Join-Path $logRoot "$($service.Name).out.log") -RedirectStandardError (Join-Path $logRoot "$($service.Name).err.log") -PassThru
        $started+=[pscustomobject]@{Name=$service.Name;Port=$service.Port;ProcessId=$process.Id;Executable=$executable;Script=$service.Script}
        ConvertTo-Json -InputObject @($started) | Set-Content -LiteralPath $record -Encoding utf8
    }
    foreach($entry in $started){
        $deadline=[DateTime]::UtcNow.AddSeconds(30)
        $ready=$false
        $url=if($entry.Name -eq 'terminal'){"http://127.0.0.1:$($entry.Port)/"}else{"http://127.0.0.1:$($entry.Port)/health"}
        while([DateTime]::UtcNow -lt $deadline){
            if(-not(Get-Process -Id $entry.ProcessId -ErrorAction SilentlyContinue)){throw "$($entry.Name) stopped; inspect extensions/logs."}
            try{$response=Invoke-WebRequest -Uri $url -TimeoutSec 2 -UseBasicParsing;if($response.StatusCode -eq 200){$ready=$true;break}}catch{}
            Start-Sleep -Milliseconds 300
        }
        if(-not $ready){throw "$($entry.Name) failed health check; inspect extensions/logs."}
    }
}catch{
    foreach($entry in $started){
        $current=Get-CimInstance Win32_Process -Filter "ProcessId = $($entry.ProcessId)" -ErrorAction SilentlyContinue
        if($current -and $current.ExecutablePath -eq $entry.Executable -and $current.CommandLine.Contains($entry.Script)){Stop-Process -Id $entry.ProcessId -ErrorAction SilentlyContinue}
    }
    throw
}finally{$env:EXT_MQ_ENABLED=$priorMqEnabled}
$started | Format-Table Name,Port,ProcessId
