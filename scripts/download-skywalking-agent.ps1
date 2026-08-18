# 下载 SkyWalking Java Agent（与 OAP 9.7.0 对齐）
# 用法: powershell -ExecutionPolicy Bypass -File scripts/download-skywalking-agent.ps1

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$AgentDir = Join-Path $Root "skywalking-agent"
$Version = "9.7.0"
$ZipName = "apache-skywalking-java-agent-$Version.tgz"
$TmpDir = Join-Path $Root ".tmp"
New-Item -ItemType Directory -Force -Path $TmpDir | Out-Null
$Tmp = Join-Path $TmpDir $ZipName

$Urls = @(
    "https://dlcdn.apache.org/skywalking/java-agent/$Version/$ZipName",
    "https://downloads.apache.org/skywalking/java-agent/$Version/$ZipName",
    "https://archive.apache.org/dist/skywalking/java-agent/$Version/$ZipName"
)

function Enable-GatewayOptionalPlugins {
    $opt = Join-Path $AgentDir "optional-plugins"
    $dst = Join-Path $AgentDir "plugins"
    @(
        "apm-spring-cloud-gateway-4.x-plugin-9.7.0.jar",
        "apm-spring-webflux-6.x-plugin-9.7.0.jar"
    ) | ForEach-Object {
        $src = Join-Path $opt $_
        if (Test-Path $src) {
            Copy-Item -Force $src $dst
            Write-Host "Enabled optional plugin: $_"
        }
    }
}

if (Test-Path (Join-Path $AgentDir "skywalking-agent.jar")) {
    Write-Host "Agent already exists: $AgentDir"
    Enable-GatewayOptionalPlugins
    exit 0
}

$downloaded = $false
foreach ($Url in $Urls) {
    try {
        Write-Host "Trying $Url ..."
        # 使用 curl.exe 支持断点与超时（Windows 自带）
        & curl.exe -L --connect-timeout 20 --max-time 300 -o $Tmp $Url
        if ($LASTEXITCODE -eq 0 -and (Test-Path $Tmp) -and ((Get-Item $Tmp).Length -gt 1MB)) {
            $downloaded = $true
            break
        }
    }
    catch {
        Write-Host "Failed: $($_.Exception.Message)"
    }
}

if (-not $downloaded) {
    throw @"
Download failed. Manual steps:
1. Open https://skywalking.apache.org/downloads/
2. Download Java Agent $Version
3. Extract so that skywalking-agent/skywalking-agent.jar exists under repo root
"@
}

$ExtractRoot = Join-Path $env:TEMP "sw-agent-$Version"
if (Test-Path $ExtractRoot) { Remove-Item -Recurse -Force $ExtractRoot }
New-Item -ItemType Directory -Path $ExtractRoot | Out-Null
tar -xzf $Tmp -C $ExtractRoot

$Found = Get-ChildItem -Path $ExtractRoot -Recurse -Filter "skywalking-agent.jar" | Select-Object -First 1
if (-not $Found) {
    throw "skywalking-agent.jar not found after extract"
}

$SrcAgentHome = $Found.Directory.FullName
if (Test-Path $AgentDir) { Remove-Item -Recurse -Force $AgentDir }
Copy-Item -Recurse -Force $SrcAgentHome $AgentDir

$Overlay = Join-Path $Root "config\skywalking\agent.config"
if (Test-Path $Overlay) {
    Copy-Item -Force $Overlay (Join-Path $AgentDir "config\agent.config")
}

Enable-GatewayOptionalPlugins
Write-Host "OK -> $AgentDir"
Write-Host "Next: docker compose --profile observe up -d"
Write-Host "Then: .\scripts\start-with-skywalking.ps1 -Module mall-gateway"
