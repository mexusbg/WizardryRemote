$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $projectRoot
try {
    New-Item -ItemType Directory -Force build\shake-regression | Out-Null
    & "$env:JAVA_HOME\bin\javac.exe" -d build\shake-regression app\src\app\wizardryremote\ShakeGesture.java tests\ShakeGestureTest.java
    if ($LASTEXITCODE -ne 0) { throw 'Shake test compilation failed' }
    & "$env:JAVA_HOME\bin\java.exe" -cp build\shake-regression app.wizardryremote.ShakeGestureTest
    if ($LASTEXITCODE -ne 0) { throw 'Shake regression tests failed' }
}
finally { Pop-Location }
