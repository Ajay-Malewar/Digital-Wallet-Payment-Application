<#
  End-to-end smoke test: register -> top-up -> transfer -> notifications.
  Needs: docker compose up, plus user-service (8081), wallet-service (8082) and notification-service (8083)
  and api-gateway (8084) running. User and wallet API calls go through the gateway.
  Usage:  .\scripts\smoke-test.ps1
#>
param(
    [string]$UserUrl = "http://localhost:8084",
    [string]$WalletUrl = "http://localhost:8084",
    [string]$GatewayUrl = "http://localhost:8084",
    [string]$UserHealthUrl = "http://localhost:8081",
    [string]$WalletHealthUrl = "http://localhost:8082",
    [string]$NotificationUrl = "http://localhost:8083",
    [string]$PostgresContainer = "wallet-postgres",
    [int]$WaitSeconds = 30
)

$ErrorActionPreference = "Stop"
$script:failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = "") {
    if ($ok) {
        Write-Host "PASS  $name" -ForegroundColor Green
    } else {
        Write-Host "FAIL  $name $detail" -ForegroundColor Red
        $script:failures++
    }
}

function New-TestUser([string]$label) {
    $stamp = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $email = "smoke.$label.$stamp@example.com"
    $first = Get-Random -Minimum 6 -Maximum 10
    $rest = Get-Random -Minimum 100000000 -Maximum 1000000000
    $phone = "+91$first$rest"
    $password = "Str0ngPass!"

    $registerBody = @{ email = $email; phone = $phone; password = $password; fullName = "Smoke $label" } | ConvertTo-Json
    Invoke-RestMethod -Method Post -Uri "$UserUrl/api/v1/auth/register" -ContentType "application/json" -Body $registerBody | Out-Null

    $loginBody = @{ email = $email; password = $password } | ConvertTo-Json
    $login = Invoke-RestMethod -Method Post -Uri "$UserUrl/api/v1/auth/login" -ContentType "application/json" -Body $loginBody
    $headers = @{ Authorization = "Bearer $($login.accessToken)" }

    $me = Invoke-RestMethod -Uri "$UserUrl/api/v1/users/me" -Headers $headers
    $wallet = Invoke-RestMethod -Uri "$WalletUrl/api/v1/wallets/me" -Headers $headers
    [pscustomobject]@{ Headers = $headers; UserId = $me.id; WalletId = $wallet.id }
}

function Get-Notifications([long]$transactionId) {
    $sql = "select user_id || ':' || kind from notifications where transaction_id = $transactionId order by user_id"
    $out = docker exec $PostgresContainer psql -U wallet_user -d wallet_notifications -t -A -c $sql
    if ($LASTEXITCODE -ne 0) { throw "Could not query the notifications database (is $PostgresContainer running?)" }
    @($out | Where-Object { $_ -and $_.Trim() })
}

function Wait-ForNotifications([long]$transactionId, [int]$expected) {
    $deadline = (Get-Date).AddSeconds($WaitSeconds)
    do {
        $rows = @(Get-Notifications $transactionId)
        if ($rows.Count -ge $expected) { return $rows }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $deadline)
    return $rows
}

try {
    Write-Host "== Health =="
    foreach ($service in @(@("api-gateway", $GatewayUrl), @("user-service", $UserHealthUrl), @("wallet-service", $WalletHealthUrl), @("notification-service", $NotificationUrl))) {
        try {
            $health = Invoke-RestMethod -Uri "$($service[1])/actuator/health" -TimeoutSec 5
            Check "$($service[0]) is UP" ($health.status -eq "UP")
        } catch {
            Check "$($service[0]) is UP" $false "(cannot reach $($service[1]))"
        }
    }
    if ($script:failures -gt 0) {
        Write-Host "`nStart every service first (see README), then run this again." -ForegroundColor Yellow
        exit 1
    }
    
    Write-Host "== Users and wallets =="
    $a = New-TestUser "a"
    $b = New-TestUser "b"
    Check "two users with different wallets were created" ($a.WalletId -and $b.WalletId -and ($a.WalletId -ne $b.WalletId))

    Write-Host "== Top-up of 100.00 for user A =="
    $topUpKey = "smoke-topup-" + [guid]::NewGuid()
    $topUp = Invoke-RestMethod -Method Post -Uri "$WalletUrl/api/v1/wallets/me/topup" `
        -Headers ($a.Headers + @{ "Idempotency-Key" = $topUpKey }) `
        -ContentType "application/json" -Body '{"amount":100.00}'
    Check "top-up completed" ($topUp.type -eq "TOPUP" -and [decimal]$topUp.balanceAfter -eq 100)
    $rows = @(Wait-ForNotifications $topUp.transactionId 1)
    Check "top-up notification was created for user A" ($rows -contains "$($a.UserId):TOPUP") "(found: $($rows -join ', '))"

    Write-Host "== Transfer of 30.00 from A to B =="
    $transferKey = "smoke-transfer-" + [guid]::NewGuid()
    $transferBody = "{`"toWalletId`":$($b.WalletId),`"amount`":30.00}"
    $transfer = Invoke-RestMethod -Method Post -Uri "$WalletUrl/api/v1/transfers" `
        -Headers ($a.Headers + @{ "Idempotency-Key" = $transferKey }) `
        -ContentType "application/json" -Body $transferBody
    Check "transfer completed" ($transfer.status -eq "COMPLETED" -and [decimal]$transfer.balanceAfter -eq 70)
    $rows = @(Wait-ForNotifications $transfer.transactionId 2)
    Check "sender was notified (SENT)" ($rows -contains "$($a.UserId):SENT") "(found: $($rows -join ', '))"
    Check "receiver was notified (RECEIVED)" ($rows -contains "$($b.UserId):RECEIVED") "(found: $($rows -join ', '))"

    Write-Host "== Replay of the same request =="
    $replay = Invoke-RestMethod -Method Post -Uri "$WalletUrl/api/v1/transfers" `
        -Headers ($a.Headers + @{ "Idempotency-Key" = $transferKey }) `
        -ContentType "application/json" -Body $transferBody
    Check "replay returns the same transaction" ($replay.transactionId -eq $transfer.transactionId)
    Start-Sleep -Seconds 3
    $rowsAfter = @(Get-Notifications $transfer.transactionId)
    Check "replay created no extra notifications" ($rowsAfter.Count -eq 2) "(rows: $($rowsAfter.Count))"

    Write-Host "== Balances and statement =="
    $walletA = Invoke-RestMethod -Uri "$WalletUrl/api/v1/wallets/me" -Headers $a.Headers
    $walletB = Invoke-RestMethod -Uri "$WalletUrl/api/v1/wallets/me" -Headers $b.Headers
    Check "user A has 70.00" ([decimal]$walletA.balance -eq 70)
    Check "user B has 30.00" ([decimal]$walletB.balance -eq 30)
    $statement = Invoke-RestMethod -Uri "$WalletUrl/api/v1/transactions" -Headers $a.Headers
    Check "user A's statement has 2 entries" ($statement.totalItems -eq 2) "(found: $($statement.totalItems))"
}
catch {
    Write-Host "ERROR: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}

if ($script:failures -eq 0) {
    Write-Host "`nAll checks passed." -ForegroundColor Green
    exit 0
}
Write-Host "`n$($script:failures) check(s) failed." -ForegroundColor Red
exit 1