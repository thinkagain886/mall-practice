# 关闭 Cursor / IDEA 后，在上级目录执行本脚本：
#   powershell -ExecutionPolicy Bypass -File E:\Working\WorkProject\IntelliJ_IDEA\Java_Microservice_start\scripts\rename-project-dir.ps1

$ErrorActionPreference = "Stop"
$Parent = "E:\Working\WorkProject\IntelliJ_IDEA"
$Old = Join-Path $Parent "Java_Microservice_start"
$New = Join-Path $Parent "mall-practice"

if (-not (Test-Path $Old)) {
    if (Test-Path $New) {
        Write-Host "Already renamed: $New"
        exit 0
    }
    throw "Source folder not found: $Old"
}

Rename-Item -Path $Old -NewName "mall-practice"
Write-Host "OK: $New"
Write-Host "Re-open this folder in Cursor/IDEA, then: docker compose --profile core up -d mysql redis"
