$ErrorActionPreference = 'Stop'
$previousPwd = $env:MYSQL_PWD
Set-Location (Resolve-Path (Join-Path $PSScriptRoot '../..'))
mvn.cmd -B -f backend/pom.xml test
if ($LASTEXITCODE) { throw 'Backend tests failed' }

# Use the classpath that Surefire just resolved for this checkout.
$report = Get-ChildItem backend/target/surefire-reports/TEST-*.xml | Select-Object -First 1
$xml = [xml](Get-Content -LiteralPath $report.FullName -Raw -Encoding utf8)
$cp = $xml.testsuite.properties.property | Where-Object name -eq 'java.class.path'
if (!$cp.value) { throw 'No Surefire classpath' }
$argsFile = 'backend/target/bench.args'
$utf8 = [System.Text.UTF8Encoding]::new($false)
[IO.File]::WriteAllLines((Join-Path $PWD $argsFile), @('-cp', ('"' + $cp.value.Replace('\','/') + '"')), $utf8)

# Initialize a fresh data directory on each run. Never reuse an existing database.
$target = (Resolve-Path backend/target).Path.Replace('\','/')
$dir = "$target/bench-$([guid]::NewGuid().ToString('N'))"
$server = (Get-Command mysqld.exe).Source
& $server --no-defaults --initialize-insecure "--datadir=$dir" --console
if ($LASTEXITCODE) { throw 'MySQL initialization failed' }
$pw = [guid]::NewGuid().ToString('N')
$init = "$dir/bench-init.sql"
[IO.File]::WriteAllLines($init, @(
    "ALTER USER 'root'@'localhost' IDENTIFIED BY '$pw';",
    'CREATE DATABASE reservation_bench CHARACTER SET utf8mb4;'
), $utf8)
$env:MYSQL_PWD = $pw
try {
    $serverArgs = @('--no-defaults','--bind-address=127.0.0.1','--port=34729','--mysqlx=OFF',
                    "--datadir=`"$dir`"","--init-file=`"$init`"","--log-error=`"$dir/server.log`"")
    $instance = Start-Process -FilePath $server -ArgumentList $serverArgs -WindowStyle Hidden -PassThru
    try {
        for ($i = 0; $i -lt 60; $i++) {
            Start-Sleep -Milliseconds 500
            if ($instance.HasExited) { throw "MySQL failed to start. Check $dir/server.log" }
            mysqladmin.exe --no-defaults --host=127.0.0.1 --port=34729 --user=root --silent ping
            if (!$LASTEXITCODE) { break }
        }
        if ($LASTEXITCODE) { throw 'MySQL startup timed out' }
        java "@$argsFile" backend/bench/ReservationBench.java queue
        if ($LASTEXITCODE) { throw 'Reservation benchmark failed' }
    } finally {
        if (!$instance.HasExited) {
            mysqladmin.exe --no-defaults --host=127.0.0.1 --port=34729 --user=root shutdown
            $instance.WaitForExit(30000) | Out-Null
        }
    }
} finally {
    $env:MYSQL_PWD = $previousPwd
    Remove-Item -LiteralPath $init
}
