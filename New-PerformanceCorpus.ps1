# Windows PowerShell 5.1. Generates silent test data in a new directory.
param(
    [Parameter(Mandatory = $true)][string]$Destination,
    [ValidateSet(0, 500, 1000, 5000, 10000)][int]$TrackCount = 500,
    [ValidateSet('None', 'Shared', 'Unique')][string]$Artwork = 'None'
)

$ErrorActionPreference = 'Stop'
$root = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Destination)
if (Test-Path -LiteralPath $root) { throw "Choose a new directory: $root" }
if ($Artwork -ne 'None') { Add-Type -AssemblyName System.Drawing }

function New-SilentWave([int]$Seconds) {
    $stream = [IO.MemoryStream]::new()
    $writer = [IO.BinaryWriter]::new($stream)
    try {
        $size = 44100 * 2 * $Seconds
        $writer.Write([Text.Encoding]::ASCII.GetBytes('RIFF'))
        $writer.Write([int](36 + $size))
        $writer.Write([Text.Encoding]::ASCII.GetBytes('WAVEfmt '))
        $writer.Write([int]16)
        $writer.Write([int16]1)
        $writer.Write([int16]1)
        $writer.Write([int]44100)
        $writer.Write([int]88200)
        $writer.Write([int16]2)
        $writer.Write([int16]16)
        $writer.Write([Text.Encoding]::ASCII.GetBytes('data'))
        $writer.Write([int]$size)
        $writer.Write([byte[]]::new($size))
        return ,$stream.ToArray()
    } finally { $writer.Dispose() }
}

function Write-Cover([string]$Path, [int]$ColorIndex) {
    $image = [Drawing.Bitmap]::new(768, 768)
    try {
        $graphics = [Drawing.Graphics]::FromImage($image)
        try {
            $graphics.Clear([Drawing.Color]::FromArgb(0xff, ($ColorIndex -shr 8), ($ColorIndex -band 0xff), 127))
        } finally { $graphics.Dispose() }
        $image.Save($Path, [Drawing.Imaging.ImageFormat]::Png)
    } finally { $image.Dispose() }
}

[IO.Directory]::CreateDirectory($root) | Out-Null
$stamp = [DateTime]::new(2025, 1, 1, 0, 0, 0, [DateTimeKind]::Utc)
$wave = New-SilentWave 1
$cueWave = New-SilentWave 4
$utf8 = [Text.UTF8Encoding]::new($false)
$prefixes = @('Track', [string][char]0x00C9, [string][char]0x042F, [string][char]0x6771)
for ($index = 0; $index -lt $TrackCount; $index++) {
    $album = [int][Math]::Floor($index / 20)
    $folder = Join-Path $root ('Group-{0:D3}\Album-{1:D4}' -f [int][Math]::Floor($album / 10), $album)
    if ($Artwork -eq 'Unique') { $folder = Join-Path $folder ('Cover-{0:D5}' -f $index) }
    [IO.Directory]::CreateDirectory($folder) | Out-Null

    $name = '{0} {1:D5}' -f $prefixes[$index % $prefixes.Count], $index
    $path = Join-Path $folder ($name + '.wav')
    # One substitute CUE source adds two split tracks and replaces two plain files.
    if ($index -eq ($TrackCount - 2)) {
        $path = Join-Path $folder 'Split.wav'
        [IO.File]::WriteAllBytes($path, $cueWave)
        $cue = @(
            'PERFORMER "Fixture Artist"', 'TITLE "Fixture CUE Album"',
            'FILE "Split.wav" WAVE', '  TRACK 01 AUDIO',
            '    TITLE "Split One"', '    INDEX 01 00:00:00',
            '  TRACK 02 AUDIO', '    TITLE "Split Two"', '    INDEX 01 00:02:00'
        )
        [IO.File]::WriteAllLines((Join-Path $folder 'Split.cue'), [string[]]$cue, $utf8)
    } elseif ($index -eq ($TrackCount - 1)) {
        continue
    } else {
        [IO.File]::WriteAllBytes($path, $wave)
    }
    [IO.File]::SetLastWriteTimeUtc($path, $stamp)

    if ($Artwork -eq 'Unique') {
        Write-Cover (Join-Path $folder 'cover.png') $index
    } elseif ($Artwork -eq 'Shared' -and $index % 20 -eq 0) {
        Write-Cover (Join-Path $folder 'cover.png') 0
    }
}
Get-ChildItem -LiteralPath $root -File -Recurse | ForEach-Object {
    [IO.File]::SetLastWriteTimeUtc($_.FullName, $stamp)
    [pscustomobject]@{
        Path = $_.FullName.Substring($root.Length + 1).Replace('\', '/')
        Bytes = $_.Length
        LastWriteUtc = $stamp.ToString('o')
        SHA256 = (Get-FileHash -LiteralPath $_.FullName).Hash
    }
} | Sort-Object -Property Path
