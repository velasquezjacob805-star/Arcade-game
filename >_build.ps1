$ErrorActionPreference = "Stop"

$OutDir = "out"
$JarName = "StarVanguardGame.jar"
$MainClass = "com.starvanguard.Main"

Write-Host "Cleaning $OutDir..."
if (Test-Path $OutDir) {
    Remove-Item -Recurse -Force $OutDir
}
New-Item -ItemType Directory -Path $OutDir | Out-Null

$Sources = Get-ChildItem -Path "src" -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
if (-not $Sources) {
    throw "No Java source files found under src/"
}

Write-Host "Compiling Java sources..."
& javac -d $OutDir $Sources
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

if (Test-Path "resources") {
    Write-Host "Copying resources..."
    Copy-Item -Path "resources\*" -Destination $OutDir -Recurse -Force
}

Write-Host "Packaging $JarName..."
& jar cfe $JarName $MainClass -C $OutDir .
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

Write-Host "Build complete! Run with: java -jar $JarName"
