#Requires -Version 5.1
[CmdletBinding()]
param([switch]$Preview)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/scripts/ReleaseVersion.ps1"

function Invoke-ReleaseGit {
    & git @args
    if ($LASTEXITCODE -ne 0) { throw "git $args 失败" }
}
Push-Location $PSScriptRoot
try {
    if ((Invoke-ReleaseGit branch --show-current) -ne 'dev') { throw '请先切换到 dev' }
    if (Invoke-ReleaseGit status --porcelain) { throw '请先提交所有变更，包括 pending.md' }
    $gradle = 'app/build.gradle.kts'
    $pending = 'docs/releases/pending.md'
    $config = Get-Content $gradle -Raw -Encoding UTF8
    $previous = Read-AppVersion $config -AllowLegacy
    $next = Get-NextAppVersion $previous
    $version = $next.Name
    $code = $next.Code
    $notes = "docs/releases/$version.md"
    Write-Host "dev -> master   v$version (versionCode $code)"
    if (Test-Path $notes) { throw "$notes 已存在" }
    $content = Get-Content $pending -Raw -Encoding UTF8
    $body = ($content -replace '(?s)<!--.*?-->','').Trim()
    if (!$body) { throw '请填写 docs/releases/pending.md 并提交' }
    if ($Preview) { Write-Output $body; return }

    Invoke-ReleaseGit fetch origin --tags
    if ((Invoke-ReleaseGit rev-parse master) -ne (Invoke-ReleaseGit rev-parse origin/master)) {
        throw '请先同步 master'
    }
    Invoke-ReleaseGit merge-base --is-ancestor origin/dev dev
    Invoke-ReleaseGit merge-base --is-ancestor master dev
    if (Invoke-ReleaseGit tag --list "v$version") { throw '目标标签已存在' }

    $utf8 = New-Object System.Text.UTF8Encoding($false)
    $config = $versionNamePattern.Replace($config, '${1}' + $version + '"')
    $config = $versionCodePattern.Replace($config, '${1}' + $code)
    [IO.File]::WriteAllText("$PSScriptRoot/$gradle", $config, $utf8)
    [IO.File]::WriteAllText("$PSScriptRoot/$notes", "# 随手写 $version`n`n$body`n", $utf8)
    [IO.File]::WriteAllText("$PSScriptRoot/$pending", "<!-- 在此下方写给用户的发布说明。标题和版本号由 release.ps1 添加。 -->`n", $utf8)
    & .\gradlew.bat verifyLocal
    if ($LASTEXITCODE -ne 0) { throw '验证失败，保留本地变更供检查，未提交或推送' }
    Invoke-ReleaseGit diff --check
    Invoke-ReleaseGit add -- $gradle $pending $notes
    Invoke-ReleaseGit diff --cached --check
    Invoke-ReleaseGit commit -m "为发布 v$version 递增安装版本并归档用户说明" -- $gradle $pending $notes
    Invoke-ReleaseGit switch master
    try {
        Invoke-ReleaseGit merge --no-ff dev -m "合并 dev 以发布 v$version"
    } finally {
        Invoke-ReleaseGit switch dev
    }
    Invoke-ReleaseGit merge --ff-only master
    Invoke-ReleaseGit push --atomic origin dev master
} finally {
    Pop-Location
}
