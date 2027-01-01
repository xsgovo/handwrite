#Requires -Version 5.1
$versionNamePattern = [regex]'(?m)^([ \t]*versionName[ \t]*=[ \t]*")([^"\r\n]+)"[ \t]*(?=\r?$)'
$versionCodePattern = [regex]'(?m)^([ \t]*versionCode[ \t]*=[ \t]*)([1-9][0-9]*)[ \t]*(?=\r?$)'

function Read-AppVersion {
    param([string]$Config, [switch]$AllowLegacy)

    $names = $versionNamePattern.Matches($Config)
    $codes = $versionCodePattern.Matches($Config)
    if ($names.Count -ne 1 -or $codes.Count -ne 1) { throw '无法唯一识别 versionName 和 versionCode' }

    $name = $names[0].Groups[2].Value
    $code = [int]$codes[0].Groups[2].Value
    $date = $null
    $revision = 0
    if ($name -match '^([0-9]{4}\.[0-9]{2}\.[0-9]{2})(?:\.([1-9][0-9]*))?$') {
        $date = [datetime]::ParseExact($Matches[1], 'yyyy.MM.dd', [cultureinfo]::InvariantCulture)
        $revision = [int]$Matches[2]
    } elseif (-not ($AllowLegacy -and $name -eq '1.0.2' -and $code -eq 2)) {
        throw "版本号不合法 $name，应为 YYYY.MM.DD 或 YYYY.MM.DD.N"
    }
    [pscustomobject]@{ Name = $name; Code = $code; Date = $date; Revision = $revision }
}

function Get-NextAppVersion {
    param(
        [Parameter(Mandatory)]$Previous,
        [datetime]$Date = [DateTimeOffset]::UtcNow.ToOffset([TimeSpan]::FromHours(8)).Date
    )

    if ($null -ne $Previous.Date -and $Date.Date -lt $Previous.Date) {
        throw "发布日期早于已有版本 $($Previous.Name)，请检查系统时间"
    }
    $name = $Date.ToString('yyyy.MM.dd', [cultureinfo]::InvariantCulture)
    if ($Date.Date -eq $Previous.Date) {
        $name += '.' + ($Previous.Revision + 1)
    }
    [pscustomobject]@{ Name = $name; Code = [int]($Previous.Code + 1) }
}
