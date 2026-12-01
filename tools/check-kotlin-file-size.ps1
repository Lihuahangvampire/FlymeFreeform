# @author bomo 单文件行数门禁。
#
# 目标（见 docs/refactor-integration-plan.md 第 6 节）：源文件 ≤ 700 行。
# 这里不改代码，只把口径固化成可执行检查，防止重构期间大文件继续变胖。
#
# 用法：
#   pwsh -File tools/check-kotlin-file-size.ps1
#   pwsh -File tools/check-kotlin-file-size.ps1 -Warn 700 -Fail 1500
param(
    [int]$Warn = 700,
    [int]$Fail = 1500
)

$root = Join-Path $PSScriptRoot '..\app\src\main\kotlin'
if (-not (Test-Path $root)) {
    Write-Error "找不到源码目录：$root"
    exit 2
}

$rows = Get-ChildItem -Path $root -Recurse -Filter *.kt | ForEach-Object {
    [pscustomobject]@{
        Lines = (Get-Content $_.FullName).Count
        Name  = $_.FullName.Substring((Resolve-Path $root).Path.Length + 1)
    }
} | Sort-Object Lines -Descending

$total = ($rows | Measure-Object -Property Lines -Sum).Sum
Write-Output "Kotlin 源文件：$($rows.Count) 个，共 $total 行"
Write-Output ''

$overWarn = $rows | Where-Object { $_.Lines -gt $Warn }
if (-not $overWarn) {
    Write-Output "没有超过 $Warn 行的文件。"
} else {
    Write-Output "超过 $Warn 行（拆分候选）："
    $overWarn | ForEach-Object { Write-Output ("  {0,6}  {1}" -f $_.Lines, $_.Name) }
}

if ($Fail -gt 0) {
    $overFail = $rows | Where-Object { $_.Lines -gt $Fail }
    if ($overFail) {
        Write-Output ''
        Write-Output "FAIL：以下文件超过硬上限 $Fail 行"
        $overFail | ForEach-Object { Write-Output ("  {0,6}  {1}" -f $_.Lines, $_.Name) }
        exit 1
    }
}

exit 0
