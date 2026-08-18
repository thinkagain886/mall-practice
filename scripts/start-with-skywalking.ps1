<#
.SYNOPSIS
  带 SkyWalking Agent 启动本仓库某个模块（先 package 再 java -jar）

.EXAMPLE
  .\scripts\start-with-skywalking.ps1 -Module mall-gateway
  .\scripts\start-with-skywalking.ps1 -Module mall-order -SkipBuild
#>
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("mall-gateway", "mall-user", "mall-goods", "mall-order", "mall-payment", "mall-third-mock", "mall-canal")]
    [string]$Module,

    [switch]$SkipBuild,

    [string]$Collector = "127.0.0.1:11800"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$AgentJar = Join-Path $Root "skywalking-agent\skywalking-agent.jar"

if (-not (Test-Path $AgentJar)) {
    Write-Host "Agent missing. Run: .\scripts\download-skywalking-agent.ps1"
    exit 1
}

if (-not $SkipBuild) {
    Push-Location $Root
    try {
        mvn -pl $Module -am -DskipTests package
        if ($LASTEXITCODE -ne 0) { throw "mvn package failed" }
    }
    finally {
        Pop-Location
    }
}

$Jar = Get-ChildItem -Path (Join-Path $Root "$Module\target") -Filter "*.jar" |
    Where-Object { $_.Name -notlike "*.jar.original" -and $_.Name -notlike "*-sources.jar" } |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1

if (-not $Jar) {
    throw "Jar not found under $Module/target. Build first."
}

New-Item -ItemType Directory -Force -Path (Join-Path $Root "logs") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $Root "dump") | Out-Null

$JvmOpts = @(
    "-javaagent:$AgentJar",
    "-Dskywalking.agent.service_name=$Module",
    "-Dskywalking.collector.backend_service=$Collector",
    "-Dskywalking.agent.instance_name=$Module-$PID",
    "-Xms256m",
    "-Xmx512m",
    "-XX:+UseG1GC",
    "-XX:+HeapDumpOnOutOfMemoryError",
    "-XX:HeapDumpPath=$(Join-Path $Root "dump\$Module-oom.hprof")"
)

# 入口链路建议：先起下游，最后起 gateway
Write-Host "Starting $Module with SkyWalking -> $Collector"
Write-Host ("java " + ($JvmOpts -join " ") + " -jar " + $Jar.FullName)

& java @JvmOpts -jar $Jar.FullName
