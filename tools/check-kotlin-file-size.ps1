# @author bomo 单文件行数门禁。
#
# 目标（见 docs/refactor-integration-plan.md 第 6 节）：源文件 ≤ 700 行，硬上限 1500 行。
#
# 已拆完的目录以 700 行为目标；剩下的大文件不靠「先拆再验」硬上，而是登记在
# tools/kotlin-file-size-baseline.txt 里作为基线：
#   - 基线内的文件只允许「变瘦」，长胖或新增超标文件都会失败；
#   - 拆完一个就从基线删一行。
# 这样门禁仍然有效（挡住新增的胖文件），又不会为了一个数字去动核心绘制代码。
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

$baselinePath = Join-Path $PSScriptRoot 'kotlin-file-size-baseline.txt'
$baseline = @{}
if (Test-Path $baselinePath) {
    foreach ($line in Get-Content $baselinePath) {
        $text = $line.Trim()
        if ($text -eq '' -or $text.StartsWith('#')) { continue }
        $parts = $text -split '\s+', 2
        if ($parts.Count -eq 2) { $baseline[$parts[1].Trim()] = [int]$parts[0] }
    }
}

$rows = Get-ChildItem -Path $root -Recurse -Filter *.kt | ForEach-Object {
    [pscustomobject]@{
        Lines = (Get-Content $_.FullName).Count
        Name  = $_.FullName.Substring((Resolve-Path $root).Path.Length + 1) -replace '\\', '/'
    }
} | Sort-Object Lines -Descending

$total = ($rows | Measure-Object -Property Lines -Sum).Sum
Write-Output "Kotlin 源文件：$($rows.Count) 个，共 $total 行"
Write-Output ''

$overWarn = $rows | Where-Object { $_.Lines -gt $Warn }
if (-not $overWarn) {
    Write-Output "没有超过 $Warn 行的文件。"
} else {
    Write-Output "超过 $Warn 行（拆分候选，* 表示已在基线内）："
    $overWarn | ForEach-Object {
        $mark = if ($baseline.ContainsKey($_.Name)) { '*' } else { ' ' }
        Write-Output ("  {0,6}{1} {2}" -f $_.Lines, $mark, $_.Name)
    }
}

# 基线本身允许比当前更肥（拆到一半时不会误报），但不允许比基线更肥。
$grown = @()
foreach ($name in $baseline.Keys) {
    $row = $rows | Where-Object { $_.Name -eq $name } | Select-Object -First 1
    if (-not $row) { continue }
    if ($row.Lines -gt $baseline[$name]) { $grown += $row }
}

$newOverFail = $rows | Where-Object { $_.Lines -gt $Fail -and -not $baseline.ContainsKey($_.Name) }

$failed = $false
if ($grown) {
    Write-Output ''
    Write-Output 'FAIL：以下基线文件比登记时更长（拆分只能变小，不能变大）'
    $grown | ForEach-Object { Write-Output ("  {0,6}  基线 {1}  {2}" -f $_.Lines, $baseline[$_.Name], $_.Name) }
    $failed = $true
}
if ($newOverFail) {
    Write-Output ''
    Write-Output "FAIL：以下文件超过硬上限 $Fail 行且不在基线内"
    $newOverFail | ForEach-Object { Write-Output ("  {0,6}  {1}" -f $_.Lines, $_.Name) }
    $failed = $true
}

if ($failed) { exit 1 }
exit 0
