@echo off
rem JFile desktop shortcut creator (ASCII only to avoid CMD codepage issues).
rem Finds the newest JFile-*.jar next to this script (or in target\),
rem extracts the embedded icon from the JAR, and creates a Desktop shortcut
rem that launches JFile silently with javaw (no console window).
setlocal
set "JFILE_DIR=%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $dir=$env:JFILE_DIR.TrimEnd('\'); $jars=@(Get-ChildItem -Path $dir,(Join-Path $dir 'target') -Filter 'JFile-*.jar' -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -notlike '*.original*' } | Sort-Object LastWriteTime -Descending); if ($jars.Count -eq 0) { Write-Host '[JFile] No JFile-*.jar found next to create-shortcut.bat.'; exit 1 }; $jar=$jars[0].FullName; $javaw=$null; if ($env:JAVA_HOME) { $c=Join-Path $env:JAVA_HOME 'bin\javaw.exe'; if (Test-Path $c) { $javaw=$c } }; if (-not $javaw) { $cmd=Get-Command javaw.exe -ErrorAction SilentlyContinue; if ($cmd) { $javaw=$cmd.Source } }; if (-not $javaw) { Write-Host '[JFile] javaw.exe not found. Install Java 17 and set JAVA_HOME or PATH.'; exit 1 }; $icon=Join-Path $dir 'jfile.ico'; try { Add-Type -AssemblyName System.IO.Compression.FileSystem; $zip=[System.IO.Compression.ZipFile]::OpenRead($jar); try { $entry=$zip.GetEntry('BOOT-INF/classes/icon/jfile.ico.b64'); if (-not $entry) { $entry=$zip.GetEntry('icon/jfile.ico.b64') }; if ($entry) { $reader=New-Object System.IO.StreamReader($entry.Open()); $b64=$reader.ReadToEnd() -replace '\s',''; $reader.Close(); $bytes=[Convert]::FromBase64String($b64); $sha=[System.Security.Cryptography.SHA256]::Create(); $hash=([BitConverter]::ToString($sha.ComputeHash($bytes)) -replace '-','').Substring(0,8).ToLower(); $icon=Join-Path $dir ('jfile-' + $hash + '.ico'); [System.IO.File]::WriteAllBytes($icon,$bytes) } } finally { $zip.Dispose() } } catch { Write-Host '[JFile] Icon extraction skipped.' }; $desktop=[Environment]::GetFolderPath('Desktop'); $shell=New-Object -ComObject WScript.Shell; $link=$shell.CreateShortcut((Join-Path $desktop 'JFile.lnk')); $link.TargetPath=$javaw; $link.Arguments='-jar ' + [char]34 + $jar + [char]34; $link.WorkingDirectory=$dir; if (Test-Path $icon) { $link.IconLocation=$icon }; $link.Description='JFile'; $link.Save(); Write-Host ('[JFile] Desktop shortcut created for ' + $jar)"
if errorlevel 1 (
  echo [JFile] Failed to create the desktop shortcut. See the message above.
  pause
  exit /b 1
)
pause
endlocal
