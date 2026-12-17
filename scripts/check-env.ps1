# Prints which of the required tools are present. Does not change anything.
foreach ($c in 'java','javac','ant','sqlplus') { $x = Get-Command $c -ErrorAction SilentlyContinue; "{0,-8} {1}" -f $c, $(if ($x) { $x.Source } else { 'MISSING' }) }
foreach ($e in 'PINS_DB_URL','PINS_DB_USER','PINS_DB_PASSWORD','PINS_DEMO_PASSWORD','JAVA_HOME','MW_HOME') { "{0,-20} {1}" -f $e, $(if (Get-Item "env:$e" -ErrorAction SilentlyContinue) { 'set' } else { 'not set' }) }
