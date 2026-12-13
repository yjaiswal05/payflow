$projectRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $projectRoot '.env'
$pgDumpExecutable = 'C:\Program Files\PostgreSQL\18\bin\pg_dump.exe'

function Get-EnvValue {
    param(
        [string]$Name
    )

    foreach ($line in Get-Content -LiteralPath $envFile) {
        $line = $line.Trim()
        if ($line -eq '' -or $line.StartsWith('#')) {
            continue
        }

        $separatorIndex = $line.IndexOf('=')
        if ($separatorIndex -le 0) {
            continue
        }

        $key = $line.Substring(0, $separatorIndex).Trim()
        if ($key -ne $Name) {
            continue
        }

        $value = $line.Substring($separatorIndex + 1).Trim()
        if ($value.Length -ge 2) {
            $first = $value.Substring(0, 1)
            $last = $value.Substring($value.Length - 1, 1)
            if (($first -eq '"' -and $last -eq '"') -or ($first -eq "'" -and $last -eq "'")) {
                $value = $value.Substring(1, $value.Length - 2)
            }
        }

        return $value
    }

    return $null
}

if (-not (Test-Path -LiteralPath $envFile -PathType Leaf)) {
    Write-Error "Missing .env file: $envFile"
    exit 1
}

if (-not (Test-Path -LiteralPath $pgDumpExecutable -PathType Leaf)) {
    Write-Error "Missing pg_dump executable: $pgDumpExecutable"
    exit 1
}

$postgresUser = Get-EnvValue -Name 'POSTGRES_USER'
$postgresPassword = Get-EnvValue -Name 'POSTGRES_PASSWORD'

if ([string]::IsNullOrWhiteSpace($postgresUser) -or [string]::IsNullOrWhiteSpace($postgresPassword)) {
    Write-Error 'Missing POSTGRES_USER or POSTGRES_PASSWORD credential in the root .env file.'
    exit 1
}

$backupsDirectory = Join-Path $projectRoot 'backups'
if (-not (Test-Path -LiteralPath $backupsDirectory -PathType Container)) {
    New-Item -ItemType Directory -Path $backupsDirectory | Out-Null
}

$timestamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$backupFileName = "payflow_$timestamp.dump"
$backupPath = Join-Path $backupsDirectory $backupFileName

$previousPgPassword = [Environment]::GetEnvironmentVariable('PGPASSWORD', 'Process')
$pgDumpSucceeded = $false

try {
    [Environment]::SetEnvironmentVariable('PGPASSWORD', $postgresPassword, 'Process')

    $pgDumpArguments = @(
        '-h', 'localhost'
        '-p', '5434'
        '-U', $postgresUser
        '-d', 'payflow_db'
        '-F', 'c'
        '-b'
        '-f', $backupPath
    )

    & $pgDumpExecutable @pgDumpArguments
    $exitCode = $LASTEXITCODE

    if ($exitCode -ne 0) {
        if (Test-Path -LiteralPath $backupPath -PathType Leaf) {
            Remove-Item -LiteralPath $backupPath -Force
        }
        Write-Error "pg_dump failed with exit code $exitCode. Incomplete backup removed."
        exit 1
    }

    $pgDumpSucceeded = $true
}
catch {
    if (Test-Path -LiteralPath $backupPath -PathType Leaf) {
        Remove-Item -LiteralPath $backupPath -Force
    }
    Write-Error "pg_dump failed: $($_.Exception.Message)"
    exit 1
}
finally {
    [Environment]::SetEnvironmentVariable('PGPASSWORD', $previousPgPassword, 'Process')
}

if (-not (Test-Path -LiteralPath $backupPath -PathType Leaf)) {
    Write-Error "Backup file was not created: $backupPath"
    exit 1
}

$backupFile = Get-Item -LiteralPath $backupPath
if ($backupFile.Length -le 0) {
    Remove-Item -LiteralPath $backupPath -Force
    Write-Error 'pg_dump created an empty backup file. The incomplete backup was removed.'
    exit 1
}

if ($pgDumpSucceeded) {
    Write-Output "Backup created: $($backupFile.FullName)"
    Write-Output "Backup size: $($backupFile.Length) bytes"
}
