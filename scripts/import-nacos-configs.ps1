# 将 config/nacos/ 目录下所有 yaml 批量发布到 Nacos
# Group = nacos（与各服务 application.yml 中 spring.cloud.nacos.config.group 一致）
# 用法：.\scripts\import-nacos-configs.ps1
# 可选参数：-NacosAddr 127.0.0.1:8848 -Username nacos -Password nacos

param(
    [string]$NacosAddr = "127.0.0.1:8848",
    [string]$Username  = "nacos",
    [string]$Password  = "nacos",
    [string]$Group     = "nacos",
    [string]$ConfigDir = "$PSScriptRoot\..\config\nacos"
)

$baseUrl = "http://$NacosAddr/nacos/v1/cs/configs"

# 先登录拿 accessToken（Nacos 2.x 开启鉴权时需要）
try {
    $loginResp = Invoke-RestMethod -Method Post `
        -Uri "http://$NacosAddr/nacos/v1/auth/login" `
        -Body "username=$Username&password=$Password" `
        -ContentType "application/x-www-form-urlencoded" `
        -ErrorAction Stop
    $token = $loginResp.accessToken
    Write-Host "[INFO] 登录成功，获取到 accessToken"
} catch {
    $token = ""
    Write-Host "[WARN] 登录失败或未开启鉴权，将不带 token 发布配置"
}

# 遍历 config/nacos/ 下所有 .yaml 文件
$files = Get-ChildItem -Path $ConfigDir -Filter "*.yaml"
if ($files.Count -eq 0) {
    Write-Host "[ERROR] 未找到任何 yaml 文件，路径：$ConfigDir"
    exit 1
}

foreach ($file in $files) {
    $dataId  = $file.Name          # 例如 mall-order.yaml
    $content = Get-Content -Path $file.FullName -Raw -Encoding UTF8

    $body = "dataId=$dataId&group=$Group&type=yaml&content=" + [Uri]::EscapeDataString($content)
    if ($token) { $body += "&accessToken=$token" }

    try {
        $resp = Invoke-RestMethod -Method Post -Uri $baseUrl `
            -Body $body `
            -ContentType "application/x-www-form-urlencoded" `
            -ErrorAction Stop
        if ($resp -eq $true -or $resp -eq "true") {
            Write-Host "[OK]   $dataId → Group=$Group"
        } else {
            Write-Host "[FAIL] $dataId → 响应：$resp"
        }
    } catch {
        Write-Host "[ERROR] $dataId → $($_.Exception.Message)"
    }
}

Write-Host "`n全部完成。请在 Nacos 控制台 http://$NacosAddr/nacos 确认 Group=$Group 下的配置。"
