param(
    [Parameter(Mandatory = $true)][string]$Apk,
    [Parameter(Mandatory = $true)][ValidatePattern('^[0-9a-fA-F]{64}$')][string]$CertificateSha256,
    [Parameter(Mandatory = $true)][ValidateNotNullOrEmpty()][string]$VersionName,
    [Parameter(Mandatory = $true)][ValidateRange(1, 2100000000)][int]$VersionCode,
    [string]$BuildTools = '36.0.0'
)

$ErrorActionPreference = 'Stop'
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (-not $sdk) { throw 'Android SDK location is not configured.' }
$tools = Join-Path $sdk "build-tools/$BuildTools"
$signer = Join-Path $tools 'apksigner.bat'
$aapt = Join-Path $tools 'aapt2.exe'
if (!(Test-Path -LiteralPath $signer -PathType Leaf) -or !(Test-Path -LiteralPath $aapt -PathType Leaf)) {
    throw 'Required Android build tools are unavailable.'
}
$file = Get-Item -LiteralPath $Apk
if ($file.PSIsContainer -or $file.Extension -ne '.apk') { throw 'Expected an APK file.' }

$signature = (& $signer verify --verbose --print-certs $file.FullName | Out-String)
if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
if ($signature -notmatch 'Verified using v[23](?:\.1)? scheme[^\r\n]*:\s*true' -or
    $signature -notmatch '(?m)^Number of signers:\s*1\s*$') {
    throw 'Expected a single signer and APK Signature Scheme v2 or newer.'
}
$matches = [regex]::Matches($signature, '(?m)^Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\s*$')
if ($matches.Count -ne 1 -or $matches[0].Groups[1].Value -ne $CertificateSha256) {
    throw 'Signing certificate does not match the expected release certificate.'
}

$badging = (& $aapt dump badging $file.FullName | Out-String)
if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect APK metadata.' }
if ($badging -match '(?m)^application-debuggable\s*$' -or
    $signature -match '(?mi)^Signer #1 certificate DN:.*CN=Android Debug(?:,|\s*$)') {
    throw 'Debug APK or debug signing certificate is not allowed.'
}
$package = [regex]::Match($badging, "(?m)^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'")
if (!$package.Success -or $package.Groups[1].Value -ne 'dev.yummyglass.app' -or
    $package.Groups[2].Value -cne [string]$VersionCode -or $package.Groups[3].Value -cne $VersionName) {
    throw 'APK package or version differs from the release configuration.'
}
$hash = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Output ("{0}  {1}" -f $hash, $file.Name)
