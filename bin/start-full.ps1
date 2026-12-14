param([switch]$WithNacos,[string]$JdkPath=$env:JAVA_HOME)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
if (-not $JdkPath) {throw 'Set JAVA_HOME to a JDK 17 directory.'}
foreach ($name in @('DB_PASSWORD','REDIS_PASSWORD','JWT_SECRET')) {
    if (-not [Environment]::GetEnvironmentVariable($name)) {throw "Set $name before starting."}
}
if ($env:JWT_SECRET.Length -lt 32) {throw 'JWT_SECRET must be at least 32 characters.'}
if (-not $env:DB_PORT) {$env:DB_PORT='15432'}
if (-not $env:REDIS_PORT) {$env:REDIS_PORT='16379'}
$java=Join-Path $JdkPath 'bin\java.exe'
if (-not (Test-Path -LiteralPath $java)) {throw 'JDK 17 not found'}
$serviceList=@('material-service','order-service','process-service','labor-service','board-service','gateway')
$sharedChanges=@(
    Get-ChildItem -LiteralPath (Join-Path $projectRoot 'aero-common\src') -File -Recurse
    Get-ChildItem -LiteralPath (Join-Path $projectRoot 'aero-api\src') -File -Recurse
    Get-ChildItem -LiteralPath $projectRoot -Filter 'pom.xml' -File
)|Sort-Object LastWriteTimeUtc -Descending|Select-Object -First 1
foreach($service in $serviceList) {
    $module="aero-$service"
    $jar=Join-Path $projectRoot "$module\target\$module-1.0.0.jar"
    if(-not(Test-Path -LiteralPath $jar)){throw "Build all modules first: $jar"}
    $newestSource=Get-ChildItem -LiteralPath (Join-Path $projectRoot "$module\src") -File -Recurse | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
    if($newestSource -and $newestSource.LastWriteTimeUtc -gt (Get-Item -LiteralPath $jar).LastWriteTimeUtc){throw "Source changed after build. Run Maven verify before starting: $module"}
    if($sharedChanges -and $sharedChanges.LastWriteTimeUtc -gt (Get-Item -LiteralPath $jar).LastWriteTimeUtc){throw "Shared source changed after build. Run Maven verify before starting all services."}
}
$listeners=[System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
$busyPorts=@($listeners|Where-Object {$_.Port -ge 8080 -and $_.Port -le 8085}|Select-Object -ExpandProperty Port -Unique)
if($busyPorts.Count -gt 0){throw "Ports already in use: $($busyPorts -join ', '). Stop the existing services first."}
$env:NACOS_ENABLED=if($WithNacos){'true'}else{'false'}
$env:SPRING_CONFIG_IMPORT=''
foreach($entry in @(@('ORDER',8081),@('MATERIAL',8082),@('PROCESS',8083),@('LABOR',8084),@('BOARD',8085))) {
    $serviceName=$entry[0].ToLower()
    Set-Item -Path "env:$($entry[0])_SERVICE_URI" -Value $(if($WithNacos){"lb://aero-$serviceName-service"}else{"http://127.0.0.1:$($entry[1])"})
}
$logRoot=Join-Path $projectRoot 'logs'
New-Item -ItemType Directory -Path $logRoot -Force | Out-Null
$processes=@()
try {
foreach($service in $serviceList) {
    $module="aero-$service";$jar=Join-Path $projectRoot "$module\target\$module-1.0.0.jar"
    if(-not(Test-Path -LiteralPath $jar)){throw "Build first: $jar"}
    $argsList=@('-Xms64m','-Xmx384m','-jar',('"'+$jar+'"'),'--management.health.rabbit.enabled=false','--aero.messaging.enabled=false','--spring.main.banner-mode=off')
    if(-not $WithNacos){$argsList+=@('--spring.cloud.nacos.config.enabled=false','--spring.cloud.nacos.config.import-check.enabled=false','--spring.cloud.nacos.discovery.enabled=false','--aero.clients.order-url=http://127.0.0.1:8081','--aero.clients.material-url=http://127.0.0.1:8082','--aero.clients.process-url=http://127.0.0.1:8083','--aero.clients.labor-url=http://127.0.0.1:8084')}
    $process=Start-Process -FilePath $java -ArgumentList $argsList -WorkingDirectory $projectRoot -WindowStyle Hidden -RedirectStandardOutput (Join-Path $logRoot "$module.out.log") -RedirectStandardError (Join-Path $logRoot "$module.err.log") -PassThru
    $processes+=[pscustomobject]@{Module=$module;ProcessId=$process.Id;Executable=$java;Jar=$jar}
    $processes|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $logRoot 'full-processes.json') -Encoding utf8
}
}catch {
    foreach($started in $processes) {
        $current=Get-CimInstance Win32_Process -Filter "ProcessId = $($started.ProcessId)" -ErrorAction SilentlyContinue
        if($current -and $current.ExecutablePath -eq $started.Executable -and $current.CommandLine.Contains($started.Jar)){Stop-Process -Id $started.ProcessId -ErrorAction SilentlyContinue}
    }
    throw
}
$processes|Format-Table Module,ProcessId
