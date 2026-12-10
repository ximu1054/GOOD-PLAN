# T5 断言强度与改动面审查证据脚本（只读，不改任何源文件）
$ErrorActionPreference = 'Stop'
Set-Location d:\kuajingdianshang\Q-step1
$testRoot = 'backend\src\test\java'
# 本次会话第一次写入时间（NoVendorKeysSpringBootTest.java 创建时刻）作为门槛
$cut = Get-Date '2026-12-10 10:20:00'

Write-Output '===== [1] 被本次变更写过的测试文件（mtime >= 门槛）====='
Get-ChildItem $testRoot -Recurse -Filter *.java | Where-Object { $_.LastWriteTime -ge $cut } |
    Sort-Object LastWriteTime | ForEach-Object { '{0}  {1}' -f $_.LastWriteTime.ToString('HH:mm:ss'), $_.FullName.Substring((Resolve-Path $testRoot).Path.Length + 1) }

Write-Output ''
Write-Output '===== [2] 未写过的测试文件数（mtime < 门槛，即本变更零字节改动）====='
$untouched = @(Get-ChildItem $testRoot -Recurse -Filter *.java | Where-Object { $_.LastWriteTime -lt $cut })
Write-Output "untouched count = $($untouched.Count)"

Write-Output ''
Write-Output '===== [3] 三个必须保持原样的类：注解原文 + mtime ====='
foreach ($f in 'backend\src\test\java\com\kuajing\backend\assistant\PlanIntentOfferRagApiTest.java',
               'backend\src\test\java\com\kuajing\backend\assistant\PlanRagDegradationApiTest.java',
               'backend\src\test\java\com\kuajing\backend\weather\WeatherApiTest.java') {
    $item = Get-Item $f
    Write-Output "--- $($item.Name)  lastWrite=$($item.LastWriteTime)  (早于门槛: $($item.LastWriteTime -lt $cut))"
    Select-String -Path $f -Pattern '@SpringBootTest|DASHSCOPE_API_KEY|BOCHA_API_KEY|AMAP_API_KEY|api-key' |
        ForEach-Object { '    {0}: {1}' -f $_.LineNumber, $_.Line.Trim() }
}

Write-Output ''
Write-Output '===== [4] 屏蔽/跳过手段全仓扫描（应零命中）====='
$hits = Get-ChildItem $testRoot -Recurse -Filter *.java |
    Select-String -Pattern '@Disabled|@Ignore|@Tag\("exclude"\)|Assumptions\.|disabled\s*='
if ($hits) { $hits | ForEach-Object { "$($_.Filename):$($_.LineNumber): $($_.Line.Trim())" } } else { Write-Output 'NO MATCH: 0 处' }

Write-Output ''
Write-Output '===== [5] 六个改动文件的断言密度（现值）====='
foreach ($f in 'backend\src\test\java\com\kuajing\backend\ApiDocsTest.java',
               'backend\src\test\java\com\kuajing\backend\assistant\AssistantApiTest.java',
               'backend\src\test\java\com\kuajing\backend\assistant\PlanDraftApiTest.java',
               'backend\src\test\java\com\kuajing\backend\assistant\PlanProposalApiTest.java',
               'backend\src\test\java\com\kuajing\backend\assistant\PlanIntentOfferApiTest.java',
               'backend\src\test\java\com\kuajing\backend\assistant\rag\RagConfigTest.java') {
    $txt = Get-Content $f -Raw
    $nA = ([regex]::Matches($txt, 'assertThat\s*\(')).Count
    $nT = ([regex]::Matches($txt, '(?m)^\s*@Test\s*$')).Count
    '{0,-28} assertThat={1,-4} @Test={2}' -f (Split-Path $f -Leaf), $nA, $nT
}

Write-Output ''
Write-Output '===== [6] git diff（唯一被跟踪的改动测试文件 ApiDocsTest）====='
git diff -- backend/src/test/java/com/kuajing/backend/ApiDocsTest.java
