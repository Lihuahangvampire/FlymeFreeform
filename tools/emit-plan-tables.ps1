# 从 PLAN_0_3_1.json 生成「表 2 / 表 4」附录（逐节点，不许只给结论）
# 用法：pwsh -NoProfile -File tools\emit-plan-tables.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$plan = Get-Content -LiteralPath (Join-Path $root 'PLAN_0_3_1.json') -Raw -Encoding UTF8 | ConvertFrom-Json
$nodes = $plan.nodes

# 同一 id 在方案里重复出现（w-l1 ×10、w-g8 ×4）—— 合并为一行，并记去重数
$dups = $nodes | Group-Object id | Where-Object Count -gt 1
$uniq = $nodes | Group-Object id | ForEach-Object { $_.Group[0] } | Sort-Object { $nodes.IndexOf($_) }

$groups = $uniq | Where-Object { $_.type -eq '分组' }
$atoms = $uniq | Where-Object { $_.type -ne '分组' }
$missing = $atoms | Where-Object { $_.status -eq '缺失' }
$present = $atoms | Where-Object { $_.status -ne '缺失' }

$sb = [System.Text.StringBuilder]::new()
[void]$sb.AppendLine('# PLAN_0.3.1 附表（逐节点证据）')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('> 由 `tools/emit-plan-tables.ps1` 从 `PLAN_0_3_1.json` 生成，不手写、不摘要。')
[void]$sb.AppendLine('> 证据列 = 在本仓 `app/src/main` 全树检索该节点参数键 / 词表得到的**首个命中**位置；')
[void]$sb.AppendLine('> 「缺失」= 未命中，按本报告 §2 的口径即「需人工确认是否真缺」，不等于功能一定没有。')
[void]$sb.AppendLine('')
[void]$sb.AppendLine("节点总数 $($nodes.Count)；去重后 $($uniq.Count)（分组头 $($groups.Count) / 原子项 $($atoms.Count)）；重复 id $($dups.Count) 组。")
[void]$sb.AppendLine('')

function Tbl($rows, $title) {
    [void]$sb.AppendLine("## $title（$($rows.Count) 项）")
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('| id | 页 | 标题 | 参数 | 批次 | 冻结 | 证据 |')
    [void]$sb.AppendLine('| --- | --- | --- | --- | --- | --- | --- |')
    foreach ($r in $rows) {
        $p = ($r.params -join ', ')
        if ($p.Length -gt 60) { $p = $p.Substring(0, 60) + '…' }
        $t = ($r.title -replace '\|', '/')
        $e = if ($r.evidence) { $r.evidence } else { '—' }
        $f = if ($r.frozen) { '是' } else { '—' }
        [void]$sb.AppendLine("| $($r.id) | $($r.page) | $t | $p | $($r.batch) | $f | $e |")
    }
    [void]$sb.AppendLine('')
}

Tbl $missing '表 2 · 缺失表（方案已列、检索未命中）'
Tbl $present '表 4 · 优化表候选（已命中，需逐项核「已实现 / 落后上游」）'

[void]$sb.AppendLine('## 重复 id')
[void]$sb.AppendLine('')
foreach ($d in $dups) {
    $pages = ($d.Group | ForEach-Object { $_.page } | Sort-Object -Unique) -join '/'
    $titles = ($d.Group | ForEach-Object { $_.title } | Sort-Object -Unique) -join ' | '
    [void]$sb.AppendLine("- ``$($d.Name)`` × $($d.Count)（页 $pages）：$titles")
}

$out = Join-Path $root 'PLAN_0_3_1_TABLES.md'
[System.IO.File]::WriteAllText($out, $sb.ToString(), [System.Text.UTF8Encoding]::new($false))
"written: $out"
"missing=$($missing.Count) present=$($present.Count) dups=$($dups.Count)"
