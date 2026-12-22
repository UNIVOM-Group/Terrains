param(
    [string]$a, [string]$b, [string]$dst,
    [string]$labels, [int]$caption, [string]$legend,
    [double]$blocksPerPixel = 0,
    [string]$yAxis = ''
)
Add-Type -AssemblyName System.Drawing
$lines = Get-Content -Encoding UTF8 $labels
$entries = @(Get-Content -Encoding UTF8 $legend | Where-Object { $_.Trim().Length -gt 0 })
$ia = [System.Drawing.Image]::FromFile($a); $ib = [System.Drawing.Image]::FromFile($b)
$panel = $ia.Width
$panelH = $ia.Height
$u = $panel / 1024.0
function Px([double]$v) { return [int][Math]::Round($v * $u) }

$margin = Px 28; $titleH = Px 62; $gap = Px 28; $captionH = Px 100
$rowH = Px 31; $colW = Px 300
$axisW = 0
if ($yAxis) { $axisW = Px 62; $gap = $gap + $axisW }
$px = [System.Drawing.GraphicsUnit]::Pixel
$family = 'Segoe UI'
$titleFont = New-Object System.Drawing.Font $family, (Px 30), ([System.Drawing.FontStyle]::Bold), $px
$captionFont = New-Object System.Drawing.Font $family, (Px 21), ([System.Drawing.FontStyle]::Regular), $px
$headFont = New-Object System.Drawing.Font $family, (Px 21), ([System.Drawing.FontStyle]::Bold), $px
$itemFont = New-Object System.Drawing.Font $family, (Px 19), ([System.Drawing.FontStyle]::Regular), $px
$noteFont = New-Object System.Drawing.Font $family, (Px 17), ([System.Drawing.FontStyle]::Regular), $px

$measure = [System.Drawing.Graphics]::FromImage((New-Object System.Drawing.Bitmap 1, 1))
$weights = @()
foreach ($entry in $entries) {
    if ($entry.StartsWith('>')) {
        $size = $measure.MeasureString($entry.Substring(1), $noteFont, ($colW - (Px 8)))
        $weights += [Math]::Max(1, [Math]::Ceiling(($size.Height + (Px 4)) / $rowH))
    } else {
        $weights += 1
    }
}
$total = ($weights | Measure-Object -Sum).Sum
$panelRows = [Math]::Floor(($panelH + $captionH) / $rowH)
$columns = if ($total -le $panelRows) { 1 } else { 2 }
$perColumn = [Math]::Ceiling($total / $columns)
$legendW = $columns * $colW
$width = $margin + $axisW + $panel + $gap + $panel + $gap + $legendW + $margin
$height = $margin + $titleH + [Math]::Max($panelH + $captionH, ($perColumn + 1) * $rowH) + $margin

$out = New-Object System.Drawing.Bitmap $width, $height
$g = [System.Drawing.Graphics]::FromImage($out)
$g.Clear([System.Drawing.Color]::Black)
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAlias
$g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
$white = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 255, 255))
$light = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(222, 222, 222))
$dim = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(175, 175, 175))
$frame = New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(115, 115, 115)), ([Math]::Max(1, (Px 1)))
$swatchPen = New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(140, 140, 140)), ([Math]::Max(1, (Px 1)))
$barPen = New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(235, 235, 235)), ([Math]::Max(2, (Px 3)))

$top = $margin + $titleH
$images = @($ia, $ib)
for ($i = 0; $i -lt 2; $i++) {
    $im = $images[$i]
    $x = $margin + $axisW + $i * ($panel + $gap)
    $src = New-Object System.Drawing.Rectangle 0, 0, $im.Width, $im.Height
    $dstRect = New-Object System.Drawing.Rectangle $x, $top, $panel, $panelH
    $g.DrawImage($im, $dstRect, $src, $px)
    $g.DrawRectangle($frame, $x - 1, $top - 1, $panel + 1, $panelH + 1)
    $g.DrawString($lines[$i], $titleFont, $white, [single]$x, [single]($margin + (Px 12)))
}

if ($yAxis) {
    $axisParts = $yAxis.Split(',')
    $minY = [double]$axisParts[0]; $maxY = [double]$axisParts[1]; $stepY = [double]$axisParts[2]
    $tickPen = New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(200, 200, 200)), ([Math]::Max(1, (Px 2)))
    for ($i = 0; $i -lt 2; $i++) {
        $x = $margin + $axisW + $i * ($panel + $gap)
        $v = [Math]::Ceiling($minY / $stepY) * $stepY
        while ($v -le $maxY) {
            $yPix = $top + ($maxY - $v) * $panelH / ($maxY - $minY)
            $g.DrawLine($tickPen, [single]($x - (Px 9)), [single]$yPix, [single]($x - 2), [single]$yPix)
            $tick = 'y ' + $v
            $tickSize = $g.MeasureString($tick, $noteFont)
            $g.DrawString($tick, $noteFont, $light, [single]($x - (Px 11) - $tickSize.Width), [single]($yPix - $tickSize.Height / 2))
            $v += $stepY
        }
    }
}

$captionY = $top + $panelH + (Px 14)
$captionRight = $margin + $axisW + 2 * $panel + $gap
if ($blocksPerPixel -gt 0) {
    $want = $panel * $blocksPerPixel / 5.0
    $magnitude = [Math]::Pow(10, [Math]::Floor([Math]::Log10($want)))
    $blocks = $magnitude
    foreach ($f in @(1, 2, 5, 10)) { if ($f * $magnitude -le $want) { $blocks = $f * $magnitude } }
    $barLength = [int]($blocks / $blocksPerPixel)
    $label = ('{0:N0} blocks' -f $blocks)
    $labelSize = $g.MeasureString($label, $captionFont)
    $barX1 = $captionRight
    $barX0 = $barX1 - $barLength
    $barY = $captionY + (Px 40)
    $g.DrawLine($barPen, $barX0, $barY, $barX1, $barY)
    $g.DrawLine($barPen, $barX0, $barY - (Px 9), $barX0, $barY + (Px 9))
    $g.DrawLine($barPen, $barX1, $barY - (Px 9), $barX1, $barY + (Px 9))
    $g.DrawString($label, $captionFont, $light, [single]($barX1 - $labelSize.Width), [single]($captionY + (Px 2)))
    $captionRight = $barX0 - (Px 40)
}
$captionRect = New-Object System.Drawing.RectangleF ([single]$margin), ([single]$captionY), ([single]($captionRight - $margin)), ([single]($captionH - (Px 14)))
$g.DrawString($lines[$caption], $captionFont, $light, $captionRect)

$lx = $margin + $axisW + 2 * ($panel + $gap)
$row = 0; $column = 0
for ($k = 0; $k -lt $entries.Count; $k++) {
    $entry = $entries[$k]; $weight = $weights[$k]
    if ($row + $weight -gt $perColumn -and $column -lt $columns - 1) { $column++; $row = 0 }
    $cx = $lx + $column * $colW
    $cy = $top + $row * $rowH
    if ($entry.StartsWith('#')) {
        $g.DrawString($entry.Substring(1), $headFont, $white, [single]$cx, [single]($cy + (Px 2)))
    } elseif ($entry.StartsWith('>')) {
        $noteRect = New-Object System.Drawing.RectangleF ([single]($cx + (Px 2))), ([single]($cy + (Px 3))), ([single]($colW - (Px 8))), ([single]($weight * $rowH))
        $g.DrawString($entry.Substring(1), $noteFont, $dim, $noteRect)
    } else {
        $parts = $entry.Split('|')
        $rgb = [Convert]::ToInt32($parts[0], 16)
        $color = [System.Drawing.Color]::FromArgb(255, ($rgb -shr 16) -band 255, ($rgb -shr 8) -band 255, $rgb -band 255)
        $brush = New-Object System.Drawing.SolidBrush $color
        $g.FillRectangle($brush, $cx + (Px 2), $cy + (Px 6), (Px 30), (Px 19))
        $g.DrawRectangle($swatchPen, $cx + (Px 2), $cy + (Px 6), (Px 30), (Px 19))
        $g.DrawString($parts[1], $itemFont, $light, [single]($cx + (Px 42)), [single]($cy + (Px 3)))
        $brush.Dispose()
    }
    $row += $weight
}

if ($dst.ToLower().EndsWith('.jpg')) {
    $codec = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq 'image/jpeg' }
    $params = New-Object System.Drawing.Imaging.EncoderParameters 1
    $params.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter ([System.Drawing.Imaging.Encoder]::Quality), ([long]92)
    $out.Save($dst, $codec, $params)
} else {
    $out.Save($dst, [System.Drawing.Imaging.ImageFormat]::Png)
}
$g.Dispose(); $out.Dispose(); $ia.Dispose(); $ib.Dispose(); $measure.Dispose()
