param([string]$dir)
$script = Join-Path $PSScriptRoot 'mapcompare.ps1'
$names = Get-ChildItem $dir -Filter '*-labels.txt' | ForEach-Object { $_.Name -replace '-labels\.txt$', '' }
foreach ($name in $names) {
    $bpp = 1.0
    $axis = ''
    if ($name -like 'fjord*-relief' -or $name -like 'fjord*-biomes') { $bpp = 2.0 }
    if ($name -like '*-section') { $bpp = 0.5; $axis = '-64,256,32' }
    & $script -a (Join-Path $dir "$name-vanilla.png") -b (Join-Path $dir "$name-terrains.png") -dst (Join-Path $dir "compare-$name.png") `
        -labels (Join-Path $dir "$name-labels.txt") -caption 2 -legend (Join-Path $dir "$name-legend.txt") -blocksPerPixel $bpp -yAxis $axis
    Write-Output "compare-$name.png"
}
