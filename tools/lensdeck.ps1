<#
.SYNOPSIS
    LensDeck v2 — Windows companion CLI for the *Lens Android & Wear OS suite.
    Features:
      - status        : version, git branch & dirty state across all 9 repos
      - build         : assembleRelease + SHA256SUMS.txt
      - push          : push local APK over TLS LAN Sync (with SHA-256 verification)
      - pull-vault    : pull latest .lensbundle over TLS LAN Sync
      - verify/inspect/unpack : offline .lensbundle decryptor & verifier (PowerShell 7+ / .NET AesGcm)
      - sign-studio   : generate unified personal lens-suite.jks & audit APK signing certs
      - release       : draft/create a GitHub Release with APK + SHA256SUMS.txt via `gh`
      - adb-watch     : connect & install Wear OS APK to Galaxy Watch8 Classic
.EXAMPLE
    pwsh .\tools\lensdeck.ps1 status
    pwsh .\tools\lensdeck.ps1 verify .\LensHub-backup.lensbundle
    pwsh .\tools\lensdeck.ps1 inspect .\LensHub-backup.lensbundle
    pwsh .\tools\lensdeck.ps1 unpack .\LensHub-backup.lensbundle -OutDir .\restored
    pwsh .\tools\lensdeck.ps1 sign-studio
    pwsh .\tools\lensdeck.ps1 release LensHub v4.0.0
#>
param(
    [Parameter(Position = 0)]
    [ValidateSet('status', 'build', 'push', 'pull-vault', 'catalog-pull', 'mirror-droiddeck', 'verify', 'inspect', 'unpack', 'sign-studio', 'release', 'adb-watch')]
    [string]$Command = 'status',

    [Parameter(Position = 1)]
    [string]$Target = '',

    [Parameter(Position = 2)]
    [string]$Tag = '',

    [string]$PhoneUrl = '',
    [string]$Pin = '',
    [string]$ApkPath = '',
    [string]$Passphrase = '',
    [string]$OutDir = "$env:USERPROFILE\LensBackups",
    [string]$WatchAddr = '192.168.1.50:5555',
    [switch]$SkipTlsCheck
)

$ErrorActionPreference = 'Stop'

$SuiteRepos = @{
    LensHub           = 'C:\Users\user\.gemini\antigravity\scratch\LensHub'
    CarLens           = 'C:\Users\user\.gemini\antigravity\scratch\CarLens'
    DealLens          = 'C:\Users\user\.gemini\antigravity\scratch\DealLens'
    MoneyLens         = 'C:\Users\user\Projects\MoneyLens'
    CareerLens        = 'C:\Users\user\Projects\CareerLens'
    BatteryLens       = 'C:\Users\user\Projects\BatteryLens-v3.4'
    StorageLens       = 'C:\Users\user\Projects\StorageLens'
    BatteryCompanion  = 'C:\Users\user\Projects\BatteryCompanionWearOS_v1.2'
    LunarComplication = 'C:\Users\user\Projects\LunarComplicationWearOS_v1.4'
}

function Get-VersionInfo([string]$RepoPath) {
    $gradle = Get-ChildItem -Path (Join-Path $RepoPath 'app') -Filter 'build.gradle*' -File -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $gradle) { return 'unknown' }
    $raw = Get-Content $gradle.FullName -Raw
    if ($raw -match 'versionName\s*=?\s*["'']([^"'']+)["'']') { return $Matches[1] }
    return 'unknown'
}

function Require-Pwsh7ForAesGcm {
    if ($PSVersionTable.PSVersion.Major -lt 7) {
        throw "Offline .lensbundle decrypt/verify requires PowerShell 7+ (run with: pwsh .\tools\lensdeck.ps1 $Command ...)."
    }
}

function Read-PassphraseString([string]$Provided) {
    if ($Provided) { return $Provided }
    $sec = Read-Host -Prompt 'Enter .lensbundle passphrase or Recovery Key' -AsSecureString
    $ptr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
    try { return [System.Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
    finally { [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
}

function Decrypt-LensBundleBytes([string]$BundlePath, [string]$Pass) {
    Require-Pwsh7ForAesGcm
    if (-not (Test-Path $BundlePath)) { throw "Bundle not found: $BundlePath" }
    $all = [System.IO.File]::ReadAllBytes((Resolve-Path $BundlePath).Path)
    if ($all.Length -lt 48) { throw 'File too short to be a valid .lensbundle archive.' }
    $magic = [System.Text.Encoding]::UTF8.GetString($all, 0, 4)
    if ($magic -ne 'LHB1') { throw "Invalid magic header '$magic' (expected LHB1)." }

    $header = [byte[]]::new(32); [Array]::Copy($all, 0, $header, 0, 32)
    $salt   = [byte[]]::new(16); [Array]::Copy($all, 4, $salt, 0, 16)
    $iv     = [byte[]]::new(12); [Array]::Copy($all, 20, $iv, 0, 12)
    $cipherLen = $all.Length - 32 - 16
    $ciphertext = [byte[]]::new($cipherLen); [Array]::Copy($all, 32, $ciphertext, 0, $cipherLen)
    $tag        = [byte[]]::new(16); [Array]::Copy($all, $all.Length - 16, $tag, 0, 16)

    $kdf = [System.Security.Cryptography.Rfc2898DeriveBytes]::new(
        [System.Text.Encoding]::UTF8.GetBytes($Pass),
        $salt,
        120000,
        [System.Security.Cryptography.HashAlgorithmName]::SHA256
    )
    $key = $kdf.GetBytes(32)
    $plain = [byte[]]::new($cipherLen)
    $aes = [System.Security.Cryptography.AesGcm]::new($key, 16)
    try {
        $aes.Decrypt($iv, $ciphertext, $tag, $plain, $header)
        return $plain
    } catch {
        throw 'Wrong passphrase or corrupted .lensbundle (AES-256-GCM authentication failed).'
    } finally {
        [Array]::Clear($key, 0, $key.Length)
        $aes.Dispose()
        $kdf.Dispose()
    }
}

function Invoke-LanRequest([string]$Uri, [string]$Method = 'Get', [hashtable]$Headers = @{}, [byte[]]$Body = $null, [string]$OutFile = '') {
    $params = @{ Uri = $Uri; Method = $Method; Headers = $Headers }
    if ($Body) { $params.Body = $Body; $params.ContentType = 'application/vnd.android.package-archive' }
    if ($OutFile) { $params.OutFile = $OutFile }
    if ($SkipTlsCheck -and $PSVersionTable.PSVersion.Major -ge 7) {
        $params.SkipCertificateCheck = $true
    }
    if ($OutFile) { Invoke-WebRequest @params } else { Invoke-RestMethod @params }
}

switch ($Command) {
    'status' {
        Write-Host '=== DarrenHub Suite Status (LensDeck v3) ===' -ForegroundColor Cyan
        foreach ($entry in $SuiteRepos.GetEnumerator() | Sort-Object Name) {
            $path = $entry.Value
            if (-not (Test-Path $path)) {
                Write-Host ("{0,-18} MISSING ({1})" -f $entry.Key, $path) -ForegroundColor DarkGray
                continue
            }
            $ver = Get-VersionInfo $path
            $branch = '-'
            $dirty = ''
            if (Test-Path (Join-Path $path '.git')) {
                $branch = (git -C $path rev-parse --abbrev-ref HEAD 2>$null)
                $changes = @(git -C $path status -s 2>$null).Count
                if ($changes -gt 0) { $dirty = " [$changes dirty]" }
            } else {
                $branch = 'NO-GIT'
            }
            Write-Host ("{0,-18} v{1,-10} branch={2}{3}" -f $entry.Key, $ver, $branch, $dirty)
        }
    }

    'build' {
        if (-not $Target -or -not $SuiteRepos.ContainsKey($Target)) {
            throw "Specify a valid app name: $($SuiteRepos.Keys -join ', ')"
        }
        $repo = $SuiteRepos[$Target]
        Push-Location $repo
        try {
            if (Test-Path '.\gradlew.bat') { .\gradlew.bat :app:assembleRelease --console=plain }
            else { gradle :app:assembleRelease --console=plain }
            $apks = Get-ChildItem 'app\build\outputs\apk\release' -Filter '*.apk' -File -ErrorAction SilentlyContinue
            if ($apks) {
                $sums = $apks | ForEach-Object {
                    $h = (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
                    "$h  $($_.Name)"
                }
                $sumsPath = Join-Path $apks[0].DirectoryName 'SHA256SUMS.txt'
                Set-Content -Path $sumsPath -Value $sums -Encoding Ascii
                Write-Host "Wrote checksums to $sumsPath" -ForegroundColor Green
            }
        } finally { Pop-Location }
    }

    'verify' {
        $pass = Read-PassphraseString $Passphrase
        $plain = Decrypt-LensBundleBytes $Target $pass
        Add-Type -AssemblyName System.IO.Compression
        $ms = [System.IO.MemoryStream]::new($plain)
        $zip = [System.IO.Compression.ZipArchive]::new($ms, [System.IO.Compression.ZipArchiveMode]::Read)
        try {
            $mfEntry = $zip.GetEntry('vault-manifest.json')
            if (-not $mfEntry) { throw 'Bundle missing vault-manifest.json.' }
            $sr = [System.IO.StreamReader]::new($mfEntry.Open())
            $manifest = ($sr.ReadToEnd() | ConvertFrom-Json); $sr.Dispose()
            foreach ($e in $manifest.entries) {
                $ze = $zip.GetEntry($e.archiveEntryPath)
                if (-not $ze) { throw "Missing entry: $($e.archiveEntryPath)" }
                $s = $ze.Open(); $sha = [System.Security.Cryptography.SHA256]::Create()
                $hash = ([BitConverter]::ToString($sha.ComputeHash($s)) -replace '-', '').ToLowerInvariant()
                $s.Dispose(); $sha.Dispose()
                if ($hash -ne $e.sha256) { throw "SHA-256 mismatch on $($e.originalFileName)!" }
            }
            Write-Host "VERIFIED OK: $($manifest.entries.Count) backup(s) from $($manifest.sourceDevice)" -ForegroundColor Green
        } finally { $zip.Dispose(); $ms.Dispose() }
    }

    'inspect' {
        $pass = Read-PassphraseString $Passphrase
        $plain = Decrypt-LensBundleBytes $Target $pass
        Add-Type -AssemblyName System.IO.Compression
        $ms = [System.IO.MemoryStream]::new($plain)
        $zip = [System.IO.Compression.ZipArchive]::new($ms, [System.IO.Compression.ZipArchiveMode]::Read)
        try {
            $sr = [System.IO.StreamReader]::new($zip.GetEntry('vault-manifest.json').Open())
            $manifest = ($sr.ReadToEnd() | ConvertFrom-Json); $sr.Dispose()
            $created = [DateTimeOffset]::FromUnixTimeMilliseconds([long]$manifest.createdAtMs).ToLocalTime()
            Write-Host "Device: $($manifest.sourceDevice) | Created: $created | Entries: $($manifest.entries.Count)" -ForegroundColor Cyan
            $manifest.entries | Format-Table appId, originalFileName, sizeBytes, appVersionName, @{Label='sha12';Expression={$_.sha256.Substring(0,12)}} -AutoSize
        } finally { $zip.Dispose(); $ms.Dispose() }
    }

    'unpack' {
        $pass = Read-PassphraseString $Passphrase
        $plain = Decrypt-LensBundleBytes $Target $pass
        Add-Type -AssemblyName System.IO.Compression
        $outFull = [System.IO.Path]::GetFullPath($OutDir)
        New-Item -ItemType Directory -Force -Path $outFull | Out-Null
        $ms = [System.IO.MemoryStream]::new($plain)
        $zip = [System.IO.Compression.ZipArchive]::new($ms, [System.IO.Compression.ZipArchiveMode]::Read)
        try {
            $sr = [System.IO.StreamReader]::new($zip.GetEntry('vault-manifest.json').Open())
            $manifest = ($sr.ReadToEnd() | ConvertFrom-Json); $sr.Dispose()
            foreach ($e in $manifest.entries) {
                $rel = ($e.archiveEntryPath -replace '\\', '/').TrimStart('/')
                if ($rel -match '(^|/)\.\.(/|$)' -or $rel.Contains(':')) { throw "Unsafe path blocked: $rel" }
                $dest = [System.IO.Path]::GetFullPath((Join-Path $outFull $rel))
                if (-not $dest.StartsWith($outFull + [System.IO.Path]::DirectorySeparatorChar)) { throw "Zip-slip blocked: $rel" }
                New-Item -ItemType Directory -Force -Path ([System.IO.Path]::GetDirectoryName($dest)) | Out-Null
                $ze = $zip.GetEntry($e.archiveEntryPath)
                if (-not $ze) { throw "Missing entry: $($e.archiveEntryPath)" }
                [System.IO.Compression.ZipFileExtensions]::ExtractToFile($ze, $dest, $true)
                $actual = (Get-FileHash $dest -Algorithm SHA256).Hash.ToLowerInvariant()
                if ($actual -ne $e.sha256) { Remove-Item $dest -Force; throw "SHA-256 mismatch on $($e.originalFileName)!" }
            }
            Write-Host "Extracted & verified $($manifest.entries.Count) backup(s) to $outFull" -ForegroundColor Green
        } finally { $zip.Dispose(); $ms.Dispose() }
    }

    'sign-studio' {
        $ksPath = Join-Path $env:USERPROFILE '.android\lens-suite.jks'
        $propsPath = Join-Path $env:USERPROFILE '.android\lens-suite.properties'
        Write-Host '=== LensSuite Unified Keystore Studio ===' -ForegroundColor Cyan
        if (-not (Test-Path $ksPath)) {
            Write-Host "No unified keystore found at $ksPath." -ForegroundColor Yellow
            Write-Host 'Generating one interactively (your password is never logged):'
            $sp = Read-Host -Prompt 'Choose keystore password (min 12 chars)' -AsSecureString
            $ptr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($sp)
            $plainPass = [System.Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
            [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
            if ($plainPass.Length -lt 8) { throw 'Password must be at least 8 characters.' }
            $env:LENS_GEN_PASS = $plainPass
            try {
                & keytool -genkeypair -v -keystore $ksPath -storetype JKS -alias lenssuite -keyalg RSA -keysize 4096 -validity 10000 -storepass:env LENS_GEN_PASS -keypass:env LENS_GEN_PASS -dname 'CN=Darren LensSuite, O=Personal, C=MY'
            } finally { Remove-Item Env:\LENS_GEN_PASS -ErrorAction SilentlyContinue }
            $propsContent = @(
                "storeFile=$($ksPath -replace '\\', '/')"
                "storePassword=$plainPass"
                "keyAlias=lenssuite"
                "keyPassword=$plainPass"
            )
            Set-Content -Path $propsPath -Value $propsContent -Encoding Ascii
            Write-Host "Created $ksPath and $propsPath" -ForegroundColor Green
            Write-Host "IMPORTANT: Back up $ksPath + password offline. Switching from debug.keystore requires a ONE-TIME backup -> uninstall -> reinstall of each *Lens app." -ForegroundColor Yellow
        } else {
            Write-Host "Found unified keystore: $ksPath" -ForegroundColor Green
            Write-Host "Properties file: $propsPath (exists=$(Test-Path $propsPath))"
        }
        Write-Host "`nAuditing debug.keystore SHA-256:" -ForegroundColor Cyan
        $dbg = Join-Path $env:USERPROFILE '.android\debug.keystore'
        if (Test-Path $dbg) { & keytool -list -v -keystore $dbg -storepass android -alias androiddebugkey 2>$null | Select-String 'SHA256:' }
    }

    'release' {
        if (-not $Target -or -not $SuiteRepos.ContainsKey($Target) -or -not $Tag) {
            throw 'Usage: lensdeck release <AppName> <vX.Y.Z>'
        }
        $repo = $SuiteRepos[$Target]
        Push-Location $repo
        try {
            if (Test-Path '.\gradlew.bat') { .\gradlew.bat :app:assembleRelease --console=plain }
            else { gradle :app:assembleRelease --console=plain }
            $relDir = 'app\build\outputs\apk\release'
            $apks = Get-ChildItem $relDir -Filter '*.apk' -File
            if (-not $apks) { throw "No APKs found in $relDir" }
            $sumsPath = Join-Path $relDir 'SHA256SUMS.txt'
            $sums = $apks | ForEach-Object { "$((Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant())  $($_.Name)" }
            Set-Content -Path $sumsPath -Value $sums -Encoding Ascii
            $files = @($apks.FullName) + @($sumsPath)
            gh release create $Tag @files --title "$Target $Tag" --generate-notes --draft
            Write-Host "Draft GitHub Release $Tag created for $Target." -ForegroundColor Green
        } finally { Pop-Location }
    }

    'push' {
        if (-not $PhoneUrl -or -not $Pin) { throw 'Provide -PhoneUrl and -Pin from LensHub Settings -> Local Wi-Fi Sync.' }
        $fileToPush = $ApkPath
        if (-not $fileToPush) {
            if (-not $Target -or -not $SuiteRepos.ContainsKey($Target)) { throw 'Provide either -ApkPath or a valid app name.' }
            $relDir = Join-Path $SuiteRepos[$Target] 'app\build\outputs\apk\release'
            $found = Get-ChildItem $relDir -Filter '*.apk' -File -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
            if (-not $found) { throw "No release APK found in $relDir. Run 'lensdeck build $Target' first." }
            $fileToPush = $found.FullName
        }
        $sha = (Get-FileHash $fileToPush -Algorithm SHA256).Hash.ToLowerInvariant()
        $fileName = [System.IO.Path]::GetFileName($fileToPush)
        $appId = if ($Target) { $Target.ToLowerInvariant() } else { 'lan_pushed' }
        $uri = "$($PhoneUrl.TrimEnd('/'))/api/apk/push?appId=$([uri]::EscapeDataString($appId))&file=$([uri]::EscapeDataString($fileName))"
        $bytes = [System.IO.File]::ReadAllBytes($fileToPush)
        $resp = Invoke-LanRequest -Uri $uri -Method 'Post' -Headers @{ 'X-DarrenHub-Pin' = $Pin; 'X-Sha256' = $sha } -Body $bytes
        Write-Host "Pushed $fileName -> SHA $sha" -ForegroundColor Green
        Write-Output $resp
    }

    'pull-vault' {
        if (-not $PhoneUrl -or -not $Pin) { throw 'Provide -PhoneUrl and -Pin from LensHub Settings -> Local Wi-Fi Sync.' }
        New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
        $stamp = Get-Date -Format 'yyyy-MM-dd_HHmm'
        $dest = Join-Path $OutDir "LensHub-vault-$stamp.lensbundle"
        $uri = "$($PhoneUrl.TrimEnd('/'))/api/vault/latest.lensbundle"
        Invoke-LanRequest -Uri $uri -Headers @{ 'X-DarrenHub-Pin' = $Pin } -OutFile $dest | Out-Null
        Write-Host "Saved latest bundle to $dest" -ForegroundColor Green
    }

    'catalog-pull' {
        if (-not $PhoneUrl -or -not $Pin) { throw 'Provide -PhoneUrl and -Pin from DarrenHub Settings -> Local Wi-Fi Sync.' }
        New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
        $dest = Join-Path $OutDir "darrenhub-catalog-$(Get-Date -Format 'yyyy-MM-dd').json"
        $uri = "$($PhoneUrl.TrimEnd('/'))/api/catalog"
        Invoke-LanRequest -Uri $uri -Headers @{ 'X-DarrenHub-Pin' = $Pin } -OutFile $dest | Out-Null
        Write-Host "Saved catalog export to $dest" -ForegroundColor Green
    }

    'mirror-droiddeck' {
        $gl = Invoke-RestMethod -Uri 'https://gitlab.com/api/v4/projects/droiddeck%2FDroidDeck/releases?per_page=1' -TimeoutSec 20
        if (-not $gl -or $gl.Count -eq 0) { throw 'No GitLab releases found.' }
        $rel = $gl[0]
        $tag = $rel.tag_name
        $existing = gh release view $tag -R Darren7218/DroidDeck --json tagName 2>$null
        if ($LASTEXITCODE -eq 0 -and $existing) {
            Write-Host "Darren7218/DroidDeck already mirrors tag $tag." -ForegroundColor Green
            return
        }
        $tmp = Join-Path $env:TEMP "droiddeck_mirror_$tag"
        New-Item -ItemType Directory -Force -Path $tmp | Out-Null
        try {
            $files = @()
            foreach ($link in $rel.assets.links) {
                $dest = Join-Path $tmp $link.name
                Write-Host "Downloading $($link.name)..."
                & curl.exe -fsSL -o $dest $link.direct_asset_url
                if ($LASTEXITCODE -ne 0) { throw "Download failed for $($link.name)" }
                $files += $dest
            }
            $sumsPath = Join-Path $tmp 'SHA256SUMS.txt'
            if (Test-Path $sumsPath) {
                foreach ($line in (Get-Content $sumsPath)) {
                    if ($line -match '^\s*([0-9a-fA-F]{64})\s+\*?(.+?)\s*$') {
                        $f = Join-Path $tmp $Matches[2]
                        if (Test-Path $f) {
                            $act = (Get-FileHash $f -Algorithm SHA256).Hash.ToLowerInvariant()
                            if ($act -ne $Matches[1].ToLowerInvariant()) { throw "SHA-256 mismatch for $($Matches[2])!" }
                        }
                    }
                }
            }
            gh release create $tag @files -R Darren7218/DroidDeck --title "DroidDeck $tag" --notes "Mirrored from https://gitlab.com/droiddeck/DroidDeck/-/releases/$tag" --target main
            Write-Host "Mirrored DroidDeck $tag -> Darren7218/DroidDeck" -ForegroundColor Green
        } finally {
            Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
        }
    }

    'adb-watch' {
        if (-not $ApkPath -or -not (Test-Path $ApkPath)) { throw 'Provide a valid -ApkPath to a Wear OS APK.' }
        adb connect $WatchAddr
        adb -s $WatchAddr install -r "$ApkPath"
    }
}
