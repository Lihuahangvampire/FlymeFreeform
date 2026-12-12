# 从 0.3.0 方案 HTML 抽取 149 个节点，逐项在 app/src/main 里找实现证据，
# 生成 PLAN_0_3_1.json 与 PLAN_0_3_1.md。
# 用法：pwsh -NoProfile -File tools\build-plan-0_3_1.ps1
param(
    [string]$PlanHtml = 'C:\Users\lihh\Downloads\flymefreeform_0_3_0.html',
    [string]$SrcRoot = 'app\src\main'
)

$ErrorCode = 0
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location $repo

$html = Get-Content -LiteralPath $PlanHtml -Raw
$matches = [regex]::Matches($html, 'N\("([^"]+)","([^"]*)","([^"]*)","([^"]*)","([^"]*)","([^"]*)"')

# 分组 id -> (页 id)：按 id 前缀归页，分组节点自身当组头
$pageOfPrefix = @{
    'p' = 'p-menu'; 'm' = 'p-menu'; 'w' = 'p-win'; 'n' = 'p-notif'; 's' = 'p-sys'; 'g' = 'p-gen'
}

# 手动补充的检索词：有些节点在源码里没有同名配置键（是行为而不是参数）
$extraTokens = @{
    'm-t2' = @('corner_trigger_range_dp', 'triggerRange')
    'm-t6' = @('gesture_navigation', 'NavigationMode')
    'm-l6' = @('165', 'frameRate')
    'm-h1' = @('hover', 'HoverTimeout')
    'm-h2' = @('HoverDismiss')
    'm-h3' = @('inertia', 'damping')
    'm-r1' = @('OUTER_PINNED_APPS', 'pinned')
    'm-r2' = @('MAX_INNER_APPS', 'pinnedInner')
    'm-r4' = @('clone', 'badge')
    'm-r5' = @('PayPanel', 'pay')
    'm-prof' = @('profile', 'quadrant')
    'm-more' = @('MorePanel')
    'm-p1' = @('PayPanelPage')
    's-idx' = @('AlphabetIndex')
}

function Get-Tokens($node) {
    $tokens = New-Object System.Collections.Generic.List[string]
    foreach ($m in [regex]::Matches($node.params, '[a-z][a-z0-9_]{4,}')) { $tokens.Add($m.Value) }
    if ($extraTokens.ContainsKey($node.id)) { foreach ($t in $extraTokens[$node.id]) { $tokens.Add($t) } }
    return @($tokens | Select-Object -Unique)
}

$files = Get-ChildItem -Path $SrcRoot -Recurse -Include *.kt,*.java -File
$index = @{}
foreach ($f in $files) { $index[$f.FullName] = Get-Content -LiteralPath $f.FullName -Raw }

$nodes = New-Object System.Collections.Generic.List[object]
foreach ($m in $matches) {
    $node = [pscustomobject]@{
        id = $m.Groups[1].Value
        title = $m.Groups[2].Value
        source = $m.Groups[3].Value
        type = $m.Groups[4].Value
        params = $m.Groups[5].Value
        note = $m.Groups[6].Value
    }
    $prefix = ($node.id -split '-')[0]
    $page = if ($pageOfPrefix.ContainsKey($prefix)) { $pageOfPrefix[$prefix] } else { 'p-menu' }
    $frozen = $prefix -eq 'm'
    $evidence = New-Object System.Collections.Generic.List[string]
    $status = '缺失'
    if ($node.type -eq '分组' -or $node.type -eq '底栏页') {
        $status = '分组头'
    } else {
        foreach ($token in (Get-Tokens $node)) {
            $hit = $null
            foreach ($key in $index.Keys) {
                $pos = $index[$key].IndexOf($token)
                if ($pos -ge 0) { $hit = @($key, $pos); break }
            }
            if ($hit) {
                $line = ($index[$hit[0]].Substring(0, $hit[1]) -split "`n").Count
                $rel = $hit[0].Substring($repo.Length + 1) -replace '\\', '/'
                $evidence.Add("${rel}:${line}")
                $status = '已有实现（待核）'
                break
            }
        }
    }
    $batch = switch ($prefix) {
        'g' { 'P2' }
        'm' { 'P1' }
        'w' { 'P3-A' }
        'n' { 'P3-B' }
        's' { 'P3-C' }
        default { 'P0' }
    }
    $nodes.Add([pscustomobject]@{
        id = $node.id
        page = $page
        group = if ($node.type -eq '分组' -or $node.type -eq '底栏页') { $null } else { $node.id }
        title = $node.title
        source = @($node.source)
        type = $node.type
        params = $node.params
        note = $node.note
        status = $status
        frozen = $frozen
        batch = $batch
        evidence = $evidence.ToArray()
        upstreamCommits = @()
    })
}

# 把子节点挂到所属分组（按 HTML 里的顺序：最近看到的组头）
$currentGroup = @{}
$ordered = New-Object System.Collections.Generic.List[object]
foreach ($n in $nodes) {
    if ($n.type -eq '分组' -or $n.type -eq '底栏页') { $currentGroup[$n.page] = $n.id }
    $n.group = if ($n.type -eq '分组' -or $n.type -eq '底栏页') { $null } else { $currentGroup[$n.page] }
    $ordered.Add($n)
}

$plan = [pscustomobject]@{
    version = '0.3.1'
    generatedFrom = 'flymefreeform_0_3_0.html (149 nodes)'
    nodeCount = $ordered.Count
    frozenScope = 'm-*（呼出菜单整域）'
    nodes = $ordered.ToArray()
}
$json = $plan | ConvertTo-Json -Depth 8
$out = 'PLAN_0_3_1.json'
[System.IO.File]::WriteAllText((Join-Path $repo $out), $json, (New-Object System.Text.UTF8Encoding($false)))

$md = New-Object System.Collections.Generic.List[string]
$md.Add('# PLAN_0.3.1（由 0.3.0 方案 149 节点重建）')
$md.Add('')
$md.Add('状态口径：`已有实现（待核）` = 在源码里命中该节点的参数键或同名符号；`缺失` = 一个字都搜不到；`分组头` = 分组/底栏页，不单独判实现。')
$md.Add('冻结区：`m-*`（呼出菜单整域）只做回归，不并入上游更新。')
$md.Add('')
foreach ($page in ($ordered | ForEach-Object { $_.page } | Select-Object -Unique)) {
    $md.Add("## $page")
    foreach ($n in ($ordered | Where-Object { $_.page -eq $page })) {
        if ($n.type -eq '分组' -or $n.type -eq '底栏页') {
            $md.Add("### [$($n.id)] $($n.title)（$($n.type)）")
        } else {
            $ev = if ($n.evidence.Count -gt 0) { $n.evidence[0] } else { '空' }
            $md.Add("- $($n.id) $($n.title) · $($n.type) · 状态=$($n.status) · 批次=$($n.batch) · 冻结=$($n.frozen) · 证据=$ev")
        }
    }
}
[System.IO.File]::WriteAllLines((Join-Path $repo 'PLAN_0_3_1.md'), $md, (New-Object System.Text.UTF8Encoding($false)))

$counts = $ordered | Group-Object status | Select-Object Name, Count
$counts | Format-Table -AutoSize | Out-String | Write-Output
"nodes=$($ordered.Count) json=$out md=PLAN_0_3_1.md"
exit $ErrorCode
