# Generate a safe local .env, refusing to overwrite existing credentials.
Set-Location (Join-Path $PSScriptRoot '..')
if (Test-Path .env) { Write-Host '.env already exists; edit it instead.'; exit 0 }
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$rng.Dispose()
$secret = -join ($bytes | ForEach-Object { $_.ToString('x2') })
(Get-Content .env.example -Raw).Replace('replace-this-with-your-own-32-plus-byte-random-secret', $secret) | Set-Content .env -Encoding ASCII
Write-Host 'Created .env with a random JWT secret. Add your LLM credentials and optional admin values.'
