$ErrorActionPreference = "Stop"

$JdkBin = "C:\Program Files\Java\jdk-25.0.3\bin"
$Javac = if (Test-Path "$JdkBin\javac.exe") { "$JdkBin\javac.exe" } else { "javac" }
$Java  = if (Test-Path "$JdkBin\java.exe")  { "$JdkBin\java.exe" }  else { "java" }

New-Item -ItemType Directory -Force -Path "out\main", "out\test" | Out-Null

Get-ChildItem -Path "src" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName } | Set-Content -Encoding ASCII "out\sources_main.txt"
& $Javac --release 21 -Xlint:all -Werror -d "out\main" "@out\sources_main.txt"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Get-ChildItem -Path "tests" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName } | Set-Content -Encoding ASCII "out\sources_test.txt"
& $Javac --release 21 -Xlint:all -Werror -cp "out\main" -d "out\test" "@out\sources_test.txt"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& $Java -cp "out\main;out\test" com.yubi.bondpricing.AllTests
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& $Java -cp "out\main" com.yubi.bondpricing.cli.Main --mode=all --portfolio=data/sample_bonds.csv --curve=data/sample_curve.csv --bonds=100000 --out=report
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
