$ErrorActionPreference = 'Stop'

$packagesRoot = Split-Path -Parent $PSScriptRoot
$workspaceRoot = Split-Path -Parent $packagesRoot
$projectNames = @(
    'pack-it-flawlessly-packages-main',
    'pack-it-flawlessly-history-main',
    'pack-it-flawlessly-documents-main',
    'pack-it-flawlessly-administrator-main',
    'pack-it-flawlessly-front-main'
)
$outputPath = Join-Path $packagesRoot 'target\packit-aws-source.zip'
$outputDirectory = Split-Path -Parent $outputPath
New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
if (Test-Path -LiteralPath $outputPath) { Remove-Item -LiteralPath $outputPath -Force }

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::Open($outputPath, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($projectName in $projectNames) {
        $projectPath = Join-Path $workspaceRoot $projectName
        if (-not (Test-Path -LiteralPath $projectPath -PathType Container)) {
            throw "No se encontró la carpeta requerida: $projectPath"
        }

        Get-ChildItem -LiteralPath $projectPath -File -Recurse | Where-Object {
            $relative = $_.FullName.Substring($projectPath.Length).TrimStart('\', '/')
            $parts = $relative -split '[\\/]'
            $excludedDirectory = $parts | Where-Object { $_ -in @('target', 'node_modules', 'dist', '.angular', '.git', '.idea', '.vscode', '__pycache__') }
            $excludedSecret = $_.Name -in @('.env', '.env.aws', '.env.local')
            -not $excludedDirectory -and -not $excludedSecret
        } | ForEach-Object {
            $relative = $_.FullName.Substring($projectPath.Length).TrimStart('\', '/').Replace('\', '/')
            $entryName = "$projectName/$relative"
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                $archive, $_.FullName, $entryName, [System.IO.Compression.CompressionLevel]::Optimal
            ) | Out-Null
        }
    }
}
finally {
    $archive.Dispose()
}

Write-Output "Paquete creado: $outputPath"
