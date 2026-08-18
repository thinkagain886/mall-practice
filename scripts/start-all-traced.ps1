<#
.SYNOPSIS
  一键按推荐顺序启动「链路追踪全套」Java 服务（各开一个新窗口）

.EXAMPLE
  .\scripts\start-all-traced.ps1
#>
param(
    [switch]$SkipBuild,
    [string]$Collector = "127.0.0.1:11800"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Script = Join-Path $PSScriptRoot "start-with-skywalking.ps1"

# 下游先起，Gateway 最后：拓扑根在 mall-gateway
$Order = @(
    "mall-user",
    "mall-goods",
    "mall-third-mock",
    "mall-order",
    "mall-payment",
    "mall-gateway"
)

foreach ($m in $Order) {
    $args = @("-NoExit", "-File", $Script, "-Module", $m, "-Collector", $Collector)
    if ($SkipBuild) { $args += "-SkipBuild" }
    Start-Process -FilePath "powershell" -WorkingDirectory $Root -ArgumentList $args
    Start-Sleep -Seconds 3
}

Write-Host "Launched: $($Order -join ', ')"
Write-Host "UI: http://localhost:18090  |  打一笔秒杀后看 Topology: mall-gateway -> mall-order -> mall-goods"
